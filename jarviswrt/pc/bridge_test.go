package main

import (
	"encoding/json"
	"io"
	"net/http"
	"net/http/httptest"
	"strings"
	"testing"
	"time"
)

func TestBridge(t *testing.T) {
	if err := startBridge(18799); err != nil {
		t.Fatal(err)
	}
	defer shutdownBridge()
	time.Sleep(200 * time.Millisecond)
	resp, err := http.Get("http://127.0.0.1:18799/ping")
	if err != nil {
		t.Fatal(err)
	}
	body, _ := io.ReadAll(resp.Body)
	resp.Body.Close()
	if !strings.Contains(string(body), `"version":"4.0"`) {
		t.Fatalf("ping: %s", body)
	}
	resp, err = http.Get("http://127.0.0.1:18799/")
	if err != nil {
		t.Fatal(err)
	}
	body, _ = io.ReadAll(resp.Body)
	resp.Body.Close()
	if !strings.Contains(string(body), "VERSI 4.0") || !strings.Contains(string(body), "j.note") {
		t.Fatal("index tidak memuat v4.0/catatan kunci otomatis")
	}
	// File Manager ala TinyFM: auto-load, tabel lengkap, parent, rename
	for _, want := range []string{"parent directory", "Perms", "Owner", "Modified",
		"file_rename", "fileLoaded", "wifiOnBtn", "wifiOffBtn", "paintWifi", "paintWifiState", "refreshWifiAuto", "wifi-status", "page==='layanan'", "d.wifi", "fm-crumb", "fsearch", "fdrop", "openLuciBtn", "openTerminalBtn", "paintLuciTerminal", "Yakin reboot STB sekarang?", "choice-off"} {
		if !strings.Contains(string(body), want) {
			t.Fatalf("index tidak memuat File Manager %q", want)
		}
	}
	// probe host tidak sah -> tidak terjangkau, bukan error
	resp, err = http.Post("http://127.0.0.1:18799/probe", "application/json",
		strings.NewReader(`{"hosts":["192.168.1.1;rm","127.0.0.1"]}`))
	if err != nil {
		t.Fatal(err)
	}
	var pr struct {
		OK      bool `json:"ok"`
		Results []struct {
			Host      string `json:"host"`
			Reachable bool   `json:"reachable"`
		} `json:"results"`
	}
	_ = json.NewDecoder(resp.Body).Decode(&pr)
	resp.Body.Close()
	if !pr.OK || len(pr.Results) != 2 || pr.Results[0].Reachable {
		t.Fatalf("probe: %+v", pr)
	}
	// perintah di luar whitelist ditolak
	resp, err = http.Post("http://127.0.0.1:18799/api", "application/json",
		strings.NewReader(`{"host":"192.168.1.1","user":"root","remote":"rm -rf /"}`))
	if err != nil {
		t.Fatal(err)
	}
	body, _ = io.ReadAll(resp.Body)
	resp.Body.Close()
	if !strings.Contains(string(body), "tidak diizinkan") {
		t.Fatalf("whitelist: %s", body)
	}
}

func TestKnownHostsTerpisah(t *testing.T) {
	lokal := knownHostsFile("lokal")
	jauh := knownHostsFile("jauh")
	if lokal == jauh {
		t.Fatal("simpanan kunci Lokal/Jauh harus terpisah")
	}
	args := strings.Join(sshArgs(apiReq{Mode: "jauh"}), " ")
	if !strings.Contains(args, "known_hosts-jauh") || !strings.Contains(args, "GlobalKnownHostsFile=none") {
		t.Fatal("sshArgs jauh tidak memakai simpanan sendiri: " + args)
	}
}

func TestTinyFmDetectNas(t *testing.T) {
	// STB tiruan: tinyfm hanya ada di admin/Nas/tinyfm.
	srv := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		if r.URL.Path == "/cgi-bin/luci/admin/Nas/tinyfm" {
			w.Header().Set("Location", "/cgi-bin/luci/")
			w.WriteHeader(302)
			return
		}
		w.WriteHeader(404)
	}))
	defer srv.Close()
	host := strings.TrimPrefix(srv.URL, "http://")
	found, tried := detectTinyFm(host, "")
	if found != "admin/Nas/tinyfm" {
		t.Fatalf("found=%q tried=%v", found, tried)
	}
	if len(tried) < 2 || tried[0] != "admin/system/tinyfm" {
		t.Fatalf("urutan coba salah: %v", tried)
	}
	// Path hasil pindai agen dicoba paling dulu, tanpa duplikat.
	c := tinyFmCandidates("/cgi-bin/luci/admin/Nas/tinyfm")
	if c[0] != "admin/Nas/tinyfm" {
		t.Fatalf("kandidat agen harus pertama: %v", c)
	}
	seen := map[string]bool{}
	for _, s := range c {
		if seen[s] {
			t.Fatalf("duplikat kandidat: %v", c)
		}
		seen[s] = true
	}
}

func TestTerminalPrecheck(t *testing.T) {
	req := apiReq{Host: "192.168.1.1", User: "root", Mode: "lokal"}
	// Kasus pengguna v3.7: ssh ... "exit" keluar 1 tanpa pesan,
	// dashboard jalan. Terminal TIDAK boleh dibatalkan mentah.
	open, code, msg := terminalPrecheckDecision("", "", errExit1{}, req)
	if !open || code != "" || !strings.Contains(msg, "shell/profile") {
		t.Fatalf("exit1 kosong harus tetap buka terminal: open=%v code=%q msg=%q", open, code, msg)
	}
	// Penanda membuktikan login jalan walau exit code gagal.
	open, _, _ = terminalPrecheckDecision(terminalMarker, "", errExit1{}, req)
	if !open {
		t.Fatal("penanda login harus membuka terminal")
	}
	// Sebab tertentu fatal diterjemahkan jelas, bukan exit status.
	for txt, want := range map[string]string{
		"Permission denied, please try again.":                         "password SSH salah",
		"ssh: connect to host 192.168.1.1 port 22: Connection refused": "menolak koneksi",
		"ssh: connect to host 100.1.2.3 port 22: Connection timed out": "tidak terjangkau",
		"REMOTE HOST IDENTIFICATION HAS CHANGED!":                      "Kunci keamanan STB",
		"CreateProcessW ssh_askpass failed":                            "Helper password SSH",
	} {
		open, _, msg = terminalPrecheckDecision("", txt, errExit1{}, req)
		if open || !strings.Contains(msg, want) || strings.Contains(msg, "exit status") {
			t.Fatalf("%q -> open=%v msg=%q, mau %q", txt, open, msg, want)
		}
	}
	// PTY/shell ditolak: helper fallback /bin/ash, jadi tetap buka.
	open, _, msg = terminalPrecheckDecision("", "PTY allocation request failed", errExit1{}, req)
	if !open || !strings.Contains(msg, "/bin/ash") {
		t.Fatalf("PTY harus fallback: open=%v msg=%q", open, msg)
	}
}

type errExit1 struct{}

func (errExit1) Error() string { return "exit status 1" }

func TestWifiStatusOtomatis(t *testing.T) {
	present, enabled, running, ok := parseWifiStatus("noise\n{\"present\":true,\"enabled\":true,\"running\":true}\n")
	if !ok || !present || !enabled || !running {
		t.Fatalf("wifi hidup harus terbaca: %v %v %v %v", present, enabled, running, ok)
	}
	present, enabled, running, ok = parseWifiStatus("{\"present\":true,\"enabled\":false,\"running\":false}")
	if !ok || !present || enabled || running {
		t.Fatalf("wifi mati harus terbaca: %v %v %v %v", present, enabled, running, ok)
	}
	if !strings.Contains(wifiStatusCommand, "uci -q show wireless") || !strings.Contains(wifiStatusCommand, "phy80211") {
		t.Fatal("perintah status wifi harus membaca UCI + interface wireless")
	}
}

func TestSvcCommand(t *testing.T) {
	for _, k := range []string{"openclash", "tomato", "nikki", "adguard"} {
		for _, a := range []string{"enable", "disable", "restart"} {
			c, ok := svcCommand(k, a)
			if !ok || !strings.Contains(c, "setuci") || !strings.Contains(c, "running") {
				t.Fatalf("svcCommand %s %s tidak lengkap", k, a)
			}
		}
	}
	if _, ok := svcCommand("nikki; rm -rf /", "enable"); ok {
		t.Fatal("kunci layanan bebas harus ditolak")
	}
	if _, ok := svcCommand("nikki", "start; reboot"); ok {
		t.Fatal("aksi bebas harus ditolak")
	}
	c, _ := svcCommand("nikki", "enable")
	if !strings.Contains(c, "setuci 1") || !strings.Contains(c, "/etc/init.d/$init start") {
		t.Fatal("enable Nikki harus setuci 1 lalu start")
	}
}

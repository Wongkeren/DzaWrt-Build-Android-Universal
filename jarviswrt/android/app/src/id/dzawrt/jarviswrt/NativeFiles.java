package id.dzawrt.jarviswrt;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** File Manager native mode termfile (v2.4): parsing + perencanaan
 *  chunk perintah file_* agen whitelist lewat SSH, tanpa WebView
 *  TinyFM (TinyFM menempel di LuCI yang dimatikan di mode ini).
 *  Kontrak agen:
 *  - file_list {path} -> {path,parent,entries:[{name,type,size,
 *    mtime}],truncated}
 *  - file_download {path,offset} -> {size,next_offset,eof,data_b64}
 *    chunk 48KB
 *  - file_upload {path,data(b64),confirm:"truncate"|"append"}
 *  - file_mkdir {path}
 *  - file_delete {path,confirm:"yes"|"yes-recursive"}
 *  Murni Java, teruji sandbox melawan agen tiruan. */
public final class NativeFiles {
    /** Ukuran chunk unduh/unggah sesuai kontrak agen: 48KB. */
    public static final int CHUNK_BYTES = 48 * 1024;
    public static final String START_PATH = "/root";

    private NativeFiles() {}

    public static final class Entry {
        public String name = "";
        public String type = "";   // dir | file | symlink | lainnya
        public long size = -1;
        public long mtime = -1;    // epoch detik bila agen melaporkan

        public boolean isDir() {
            String t = type == null ? "" : type.trim().toLowerCase(Locale.ROOT);
            return t.equals("dir") || t.equals("directory") || t.equals("folder");
        }
        public boolean isFile() {
            String t = type == null ? "" : type.trim().toLowerCase(Locale.ROOT);
            return t.equals("file") || t.equals("regular") || t.isEmpty();
        }
        public boolean isSymlink() {
            String t = type == null ? "" : type.trim().toLowerCase(Locale.ROOT);
            return t.equals("symlink") || t.equals("link");
        }
        /** Subjudul baris: ukuran + tanggal, hanya yang diketahui. */
        public String subText() {
            StringBuilder b = new StringBuilder();
            if (isDir()) b.append("Folder");
            else if (isSymlink()) b.append("Tautan (symlink)");
            else if (size >= 0) b.append(formatSize(size));
            else b.append("Berkas");
            String when = formatMtime(mtime);
            if (!when.isEmpty()) b.append(" • ").append(when);
            return b.toString();
        }
    }

    public static final class Listing {
        public String path = START_PATH;
        public String parent;
        public List<Entry> entries = new ArrayList<>();
        public boolean truncated = false;
    }

    @SuppressWarnings("unchecked")
    public static Listing parseListing(Map<String, Object> data, String requestedPath) {
        Listing l = new Listing();
        String p = Protocol.str(data, "path");
        l.path = p == null || p.isEmpty()
                ? normalizePath(requestedPath) : normalizePath(p);
        String parent = Protocol.str(data, "parent");
        l.parent = parent == null || parent.isEmpty()
                ? parentPath(l.path) : normalizePath(parent);
        if ("/".equals(l.path)) l.parent = null;
        l.truncated = Boolean.TRUE.equals(Protocol.bool(data, "truncated"));
        Object entries = data == null ? null : data.get("entries");
        if (entries instanceof List) {
            for (Object o : (List<Object>) entries) {
                if (!(o instanceof Map)) continue;
                Map<String, Object> m = (Map<String, Object>) o;
                Entry e = new Entry();
                String name = Protocol.str(m, "name");
                e.name = name == null ? "" : name;
                if (e.name.isEmpty() || ".".equals(e.name) || "..".equals(e.name))
                    continue;
                String type = Protocol.str(m, "type");
                e.type = type == null ? "" : type;
                e.size = Protocol.lng(m, "size", -1);
                e.mtime = Protocol.lng(m, "mtime", -1);
                l.entries.add(e);
            }
        }
        // Folder dulu, lalu berkas, masing-masing urut nama.
        Collections.sort(l.entries, new Comparator<Entry>() {
            @Override public int compare(Entry a, Entry b) {
                if (a.isDir() != b.isDir()) return a.isDir() ? -1 : 1;
                return a.name.compareToIgnoreCase(b.name);
            }
        });
        return l;
    }

    /** Satu chunk file_download yang sudah didekode + divalidasi. */
    public static final class Chunk {
        public long size = -1;       // ukuran total berkas
        public long nextOffset = -1;
        public boolean eof = false;
        public byte[] data = new byte[0];
    }

    /** Parse chunk unduhan. Melempar IllegalArgumentException bila
     *  respons agen tidak masuk akal (base64 rusak, offset tidak
     *  maju padahal belum eof, next_offset tidak cocok dengan data)
     *  agar unduhan berhenti jujur, tidak berputar selamanya. */
    public static Chunk parseChunk(Map<String, Object> data, long requestedOffset) {
        Chunk c = new Chunk();
        c.size = Protocol.lng(data, "size", -1);
        c.nextOffset = Protocol.lng(data, "next_offset", -1);
        c.eof = Boolean.TRUE.equals(Protocol.bool(data, "eof"));
        String b64 = Protocol.str(data, "data_b64");
        if (b64 == null) b64 = "";
        try {
            c.data = b64.isEmpty() ? new byte[0]
                    : Base64.getDecoder().decode(b64);
        } catch (IllegalArgumentException bad) {
            throw new IllegalArgumentException(
                    "data unduhan dari STB rusak (base64 tidak terbaca)");
        }
        if (c.nextOffset < 0) c.nextOffset = requestedOffset + c.data.length;
        if (c.nextOffset != requestedOffset + c.data.length)
            throw new IllegalArgumentException(
                    "offset unduhan dari STB tidak cocok (diminta "
                    + requestedOffset + ", data " + c.data.length
                    + " byte, next_offset " + c.nextOffset + ")");
        if (!c.eof && c.data.length == 0)
            throw new IllegalArgumentException(
                    "STB mengirim chunk kosong padahal berkas belum selesai");
        if (c.size >= 0 && c.nextOffset > c.size)
            throw new IllegalArgumentException(
                    "ukuran unduhan dari STB tidak konsisten");
        if (c.eof && c.size >= 0 && c.nextOffset != c.size)
            throw new IllegalArgumentException(
                    "unduhan dinyatakan selesai tapi ukurannya kurang "
                    + "(" + c.nextOffset + " dari " + c.size + " byte)");
        return c;
    }

    // --- perencanaan unggah chunk ---
    /** Jumlah chunk unggah; berkas kosong tetap satu chunk
     *  truncate agar berkas kosong benar-benar tercipta di STB. */
    public static int uploadChunkCount(long totalBytes) {
        if (totalBytes <= 0) return 1;
        return (int) ((totalBytes + CHUNK_BYTES - 1) / CHUNK_BYTES);
    }

    public static long uploadOffset(int chunkIndex) {
        return (long) chunkIndex * CHUNK_BYTES;
    }

    public static int uploadLength(long totalBytes, int chunkIndex) {
        long remaining = totalBytes - uploadOffset(chunkIndex);
        if (remaining <= 0) return 0;
        return (int) Math.min(CHUNK_BYTES, remaining);
    }

    /** Chunk pertama menimpa (truncate), sisanya menambah (append). */
    public static String uploadConfirm(int chunkIndex) {
        return chunkIndex <= 0 ? "truncate" : "append";
    }

    public static String encodeChunk(byte[] data, int length) {
        if (data == null || length <= 0) return "";
        if (length == data.length)
            return Base64.getEncoder().encodeToString(data);
        byte[] part = new byte[length];
        System.arraycopy(data, 0, part, 0, length);
        return Base64.getEncoder().encodeToString(part);
    }

    // --- path ---
    /** Normalkan path absolut STB: selalu mulai "/", tanpa "//"
     *  dan tanpa "/" di akhir kecuali root sendiri. */
    public static String normalizePath(String path) {
        if (path == null || path.trim().isEmpty()) return START_PATH;
        String p = path.trim();
        if (!p.startsWith("/")) p = "/" + p;
        while (p.contains("//")) p = p.replace("//", "/");
        while (p.length() > 1 && p.endsWith("/"))
            p = p.substring(0, p.length() - 1);
        return p;
    }

    public static String joinPath(String dir, String name) {
        String d = normalizePath(dir);
        String n = name == null ? "" : name.trim();
        while (n.startsWith("/")) n = n.substring(1);
        if (n.isEmpty()) return d;
        return "/".equals(d) ? "/" + n : d + "/" + n;
    }

    /** Folder induk; null di root (tidak bisa naik lagi). */
    public static String parentPath(String path) {
        String p = normalizePath(path);
        if ("/".equals(p)) return null;
        int slash = p.lastIndexOf('/');
        return slash <= 0 ? "/" : p.substring(0, slash);
    }

    public static String fileName(String path) {
        String p = normalizePath(path);
        int slash = p.lastIndexOf('/');
        return slash < 0 ? p : p.substring(slash + 1);
    }

    /** Nama berkas/folder baru yang aman: satu nama saja, tanpa
     *  pemisah path, bukan "." / "..", tidak kosong. Mengembalikan
     *  pesan gagal, atau null bila nama boleh dipakai. */
    public static String validateName(String name) {
        if (name == null || name.trim().isEmpty())
            return "Nama masih kosong.";
        String n = name.trim();
        if (n.contains("/") || n.contains("\\") || n.contains("\0"))
            return "Nama tidak boleh mengandung / atau \\. "
                    + "Isi satu nama saja, tanpa path.";
        if (".".equals(n) || "..".equals(n))
            return "Nama \"" + n + "\" tidak boleh dipakai.";
        return null;
    }

    /** Nama tampilan dari pemilih berkas Android -> nama aman di
     *  STB (ambil bagian terakhir sesudah pemisah path). */
    public static String safeUploadName(String displayName) {
        if (displayName == null) return null;
        String n = displayName.trim().replace('\\', '/');
        int slash = n.lastIndexOf('/');
        if (slash >= 0) n = n.substring(slash + 1);
        n = n.trim();
        return validateName(n) == null ? n : null;
    }

    public static String formatSize(long bytes) {
        if (bytes < 0) return "-";
        if (bytes < 1024) return bytes + " B";
        if (bytes < 1024 * 1024)
            return String.format(Locale.ROOT, "%.1f KB", bytes / 1024.0);
        if (bytes < 1024L * 1024 * 1024)
            return String.format(Locale.ROOT, "%.1f MB", bytes / 1048576.0);
        return String.format(Locale.ROOT, "%.2f GB", bytes / 1073741824.0);
    }

    public static String formatMtime(long epochSeconds) {
        if (epochSeconds <= 0) return "";
        try {
            return new SimpleDateFormat("d MMM yyyy HH:mm",
                    new Locale("id", "ID")).format(new Date(epochSeconds * 1000L));
        } catch (RuntimeException e) {
            return "";
        }
    }

    /** Persen progres 0-100; -1 bila total tidak diketahui. */
    public static int percent(long done, long total) {
        if (total <= 0) return done > 0 ? -1 : 0;
        long pct = done * 100 / total;
        if (pct < 0) return 0;
        return pct > 100 ? 100 : (int) pct;
    }
}

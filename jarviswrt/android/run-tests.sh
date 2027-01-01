#!/usr/bin/env bash
# Uji sandbox JarvisWrt v3.7: protokol vs agen tiruan (transport
# SSH exec in-process, karena Java TCP diblokir guard sandbox),
# remote_off, token, webui port 80, migrasi port, pesan error,
# VT terminal, tombol bantuan, PIN, host key otomatis, v2.4: parsing access_mode, perintah
# mode_webui/mode_termfile, error mode, chunking file_list/
# + v2.5: migrasi alamat Lokal/Jauh, validasi per mode, deteksi,
# download/upload/mkdir/delete melawan agen tiruan.
set -euo pipefail
cd "$(dirname "$0")"
export JAVA_HOME="${JAVA_HOME:-$HOME/workspace/jarvis-apk/toolchain/jdk}"
T=/tmp/jwrt-test-run
rm -rf "$T"; mkdir -p "$T/classes"
PURE="MiniJson Protocol ConnectionMode AddressCheck CommandParse Format AgentClient SshExecTransport VtScreen KeyBytes PinHash PinFlow HostKeyCheck WebUiUrls Services CertDecision BackNav FaceLogic TerminalFont AutoLogin KeySaveLogic KeySyncLogic RouteStatusLogic TerminalLogic SetupCardLogic AccessMode NativeFiles VoiceCommands VoiceChoice TsLogic"
SRC=""
for f in $PURE; do SRC="$SRC app/src/id/dzawrt/jarviswrt/$f.java"; done
"$JAVA_HOME/bin/javac" -encoding UTF-8 -cp "app/lib-jars/jsch-2.28.9.jar" -d "$T/classes" $SRC tests/StubLogic.java tests/TestMain.java
"$JAVA_HOME/bin/java" -cp "$T/classes:app/lib-jars/jsch-2.28.9.jar" TestMain


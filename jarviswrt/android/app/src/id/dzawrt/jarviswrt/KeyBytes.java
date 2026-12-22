package id.dzawrt.jarviswrt;

import java.nio.charset.StandardCharsets;

/** Byte yang dikirim tombol bantuan terminal. Murni, teruji.
 *  Panah atas/bawah = riwayat perintah shell OpenWrt (seperti Termius). */
public final class KeyBytes {
    private KeyBytes() {}

    public static final byte[] ESC = {0x1b};
    public static final byte[] TAB = {0x09};
    public static final byte[] ENTER = {'\r'};
    public static final byte[] BACKSPACE = {0x7f};
    public static final byte[] UP = {0x1b, '[', 'A'};
    public static final byte[] DOWN = {0x1b, '[', 'B'};
    public static final byte[] RIGHT = {0x1b, '[', 'C'};
    public static final byte[] LEFT = {0x1b, '[', 'D'};
    public static final byte[] HOME = {0x1b, '[', 'H'};
    public static final byte[] END = {0x1b, '[', 'F'};
    public static final byte[] PGUP = {0x1b, '[', '5', '~'};
    public static final byte[] PGDN = {0x1b, '[', '6', '~'};

    /** Ctrl + huruf/simbol -> byte kontrol. Ctrl+C = 0x03, Ctrl+D = 0x04, dst. */
    public static byte[] ctrl(char c) {
        char u = Character.toUpperCase(c);
        if (u >= '@' && u <= '_') return new byte[]{(byte) (u & 0x1f)};
        if (c == ' ') return new byte[]{0};
        return new byte[0];
    }

    public static byte[] text(String s) {
        return s == null ? new byte[0] : s.getBytes(StandardCharsets.UTF_8);
    }
}

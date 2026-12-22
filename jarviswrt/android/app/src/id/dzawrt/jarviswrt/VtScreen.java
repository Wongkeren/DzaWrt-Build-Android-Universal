package id.dzawrt.jarviswrt;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

/** Emulator terminal VT sederhana, murni Java (teruji di sandbox).
 *  Dukung: teks, CR/LF/BS/TAB, CSI gerak kursor, hapus, sisip/hapus baris
 *  & karakter, scroll region, layar alternatif (?1049, untuk vi/top),
 *  warna ANSI dasar + 256 + RGB (SGR), scrollback.
 *  Batas jujur: karakter lebar (CJK/emoji) dihitung 1 sel, mouse tidak
 *  didukung, respons query terminal (DSR/DA) tidak dikirim balik. */
public final class VtScreen {
    public static final int MAX_SCROLLBACK = 2000;

    public static final class Cell {
        public char ch = ' ';
        public int fg = -1;   // -1 bawaan, 0-255 palet, >=0x1000000 RGB
        public int bg = -1;
        public boolean bold;
        Cell copy() { Cell c = new Cell(); c.ch = ch; c.fg = fg; c.bg = bg; c.bold = bold; return c; }
        void blank(int bgColor) { ch = ' '; fg = -1; bg = bgColor; bold = false; }
    }

    private int cols, rows;
    private Cell[][] grid;
    private Cell[][] altGrid;
    private final Deque<Cell[]> scrollback = new ArrayDeque<>();
    private int cx, cy;
    private int savedX, savedY;
    private int curFg = -1, curBg = -1;
    private boolean bold;
    private boolean wrapPending;
    private boolean cursorVisible = true;
    private int scrollTop, scrollBottom;
    private boolean insertMode;

    private enum State { NORMAL, ESC, CSI, OSC, CHARSET }
    private State state = State.NORMAL;
    private final StringBuilder csi = new StringBuilder();
    private boolean oscEsc;

    public VtScreen(int cols, int rows) {
        this.cols = Math.max(10, cols);
        this.rows = Math.max(2, rows);
        grid = blankGrid(this.cols, this.rows);
        scrollBottom = this.rows - 1;
    }

    private static Cell[][] blankGrid(int cols, int rows) {
        Cell[][] g = new Cell[rows][cols];
        for (int y = 0; y < rows; y++) for (int x = 0; x < cols; x++) g[y][x] = new Cell();
        return g;
    }

    public synchronized int cols() { return cols; }
    public synchronized int rows() { return rows; }
    public synchronized int cursorX() { return cx; }
    public synchronized int cursorY() { return cy; }
    public synchronized boolean cursorVisible() { return cursorVisible; }
    public synchronized int scrollbackSize() { return scrollback.size(); }

    public synchronized void resize(int newCols, int newRows) {
        newCols = Math.max(10, newCols); newRows = Math.max(2, newRows);
        if (newCols == cols && newRows == rows) return;
        grid = resized(grid, newCols, newRows);
        if (altGrid != null) altGrid = resized(altGrid, newCols, newRows);
        cols = newCols; rows = newRows;
        cx = Math.min(cx, cols - 1); cy = Math.min(cy, rows - 1);
        scrollTop = 0; scrollBottom = rows - 1;
        wrapPending = false;
    }

    private Cell[][] resized(Cell[][] old, int nc, int nr) {
        Cell[][] g = blankGrid(nc, nr);
        for (int y = 0; y < Math.min(nr, old.length); y++)
            for (int x = 0; x < Math.min(nc, old[y].length); x++)
                g[y][x] = old[y][x].copy();
        return g;
    }

    public synchronized void feed(String text) {
        for (int i = 0; i < text.length(); i++) feedChar(text.charAt(i));
    }

    private void feedChar(char c) {
        switch (state) {
            case ESC:
                state = State.NORMAL;
                if (c == '[') { csi.setLength(0); state = State.CSI; }
                else if (c == ']') { state = State.OSC; oscEsc = false; }
                else if (c == '(' || c == ')' || c == '*' || c == '+') state = State.CHARSET;
                else if (c == 'M') reverseIndex();
                else if (c == 'D') index();
                else if (c == 'E') { cx = 0; index(); }
                else if (c == '7') { savedX = cx; savedY = cy; }
                else if (c == '8') { cx = clamp(savedX, cols); cy = clamp(savedY, rows); }
                else if (c == 'c') reset();
                // = > dan lain-lain: abaikan
                return;
            case CHARSET:
                state = State.NORMAL;
                return;
            case OSC:
                if (oscEsc) { state = State.NORMAL; oscEsc = false; }
                else if (c == '\u0007') state = State.NORMAL;
                else if (c == '\u001b') oscEsc = true;
                return;
            case CSI:
                if (c >= 0x40 && c <= 0x7e) {
                    handleCsi(csi.toString(), c);
                    state = State.NORMAL;
                } else {
                    csi.append(c);
                    if (csi.length() > 64) state = State.NORMAL; // jaga-jaga
                }
                return;
            default:
                break;
        }
        // NORMAL
        switch (c) {
            case '\u001b': state = State.ESC; return;
            case '\r': cx = 0; wrapPending = false; return;
            case '\n': case '\u000b': case '\f': index(); wrapPending = false; return;
            case '\b': cx = Math.max(0, cx - 1); wrapPending = false; return;
            case '\t': cx = Math.min(cols - 1, (cx / 8 + 1) * 8); wrapPending = false; return;
            case '\u0007': return;
            default:
                if (c < 0x20) return;
                putChar(c);
        }
    }

    private void putChar(char c) {
        if (wrapPending) { cx = 0; index(); wrapPending = false; }
        if (insertMode) insertChars(1);
        Cell cell = grid[cy][cx];
        cell.ch = c; cell.fg = curFg; cell.bg = curBg; cell.bold = bold;
        if (cx == cols - 1) wrapPending = true;
        else cx++;
    }

    private void index() {
        if (cy == scrollBottom) scrollUp(scrollTop, scrollBottom, 1, true);
        else if (cy < rows - 1) cy++;
    }

    private void reverseIndex() {
        if (cy == scrollTop) scrollDown(scrollTop, scrollBottom, 1);
        else if (cy > 0) cy--;
    }

    private void scrollUp(int top, int bottom, int n, boolean toScrollback) {
        for (int k = 0; k < n; k++) {
            if (toScrollback && top == 0 && altGrid == null) {
                Cell[] line = new Cell[cols];
                for (int x = 0; x < cols; x++) line[x] = grid[top][x].copy();
                scrollback.addLast(line);
                while (scrollback.size() > MAX_SCROLLBACK) scrollback.pollFirst();
            }
            for (int y = top; y < bottom; y++) grid[y] = grid[y + 1];
            grid[bottom] = blankRow();
        }
    }

    private void scrollDown(int top, int bottom, int n) {
        for (int k = 0; k < n; k++) {
            for (int y = bottom; y > top; y--) grid[y] = grid[y - 1];
            grid[top] = blankRow();
        }
    }

    private Cell[] blankRow() {
        Cell[] r = new Cell[cols];
        for (int x = 0; x < cols; x++) { r[x] = new Cell(); r[x].bg = curBg; }
        return r;
    }

    private void insertChars(int n) {
        for (int x = cols - 1; x >= cx + n; x--) grid[cy][x] = grid[cy][x - n].copy();
        for (int x = cx; x < Math.min(cols, cx + n); x++) grid[cy][x].blank(curBg);
    }

    private void reset() {
        grid = blankGrid(cols, rows);
        altGrid = null;
        cx = cy = 0; curFg = curBg = -1; bold = false;
        scrollTop = 0; scrollBottom = rows - 1;
        cursorVisible = true; wrapPending = false; insertMode = false;
    }

    private static int clamp(int v, int size) { return Math.max(0, Math.min(size - 1, v)); }

    private void handleCsi(String params, char fin) {
        boolean priv = params.startsWith("?");
        String p = priv ? params.substring(1) : params;
        List<Integer> args = new ArrayList<>();
        if (!p.isEmpty()) {
            for (String part : p.split(";", -1)) {
                try { args.add(part.isEmpty() ? 0 : Integer.parseInt(part)); }
                catch (NumberFormatException e) { args.add(0); }
            }
        }
        java.util.function.IntFunction<Integer> arg = idx ->
                idx < args.size() && args.get(idx) > 0 ? args.get(idx) : 1;
        wrapPending = false;
        switch (fin) {
            case 'A': cy = Math.max(0, cy - arg.apply(0)); break;
            case 'B': case 'e': cy = Math.min(rows - 1, cy + arg.apply(0)); break;
            case 'C': case 'a': cx = Math.min(cols - 1, cx + arg.apply(0)); break;
            case 'D': cx = Math.max(0, cx - arg.apply(0)); break;
            case 'E': cy = Math.min(rows - 1, cy + arg.apply(0)); cx = 0; break;
            case 'F': cy = Math.max(0, cy - arg.apply(0)); cx = 0; break;
            case 'G': case '`': cx = clamp(arg.apply(0) - 1, cols); break;
            case 'd': cy = clamp(arg.apply(0) - 1, rows); break;
            case 'H': case 'f':
                cy = clamp(arg.apply(0) - 1, rows);
                cx = clamp((args.size() > 1 && args.get(1) > 0 ? args.get(1) : 1) - 1, cols);
                break;
            case 'J': {
                int mode = args.isEmpty() ? 0 : args.get(0);
                if (mode == 0) { eraseRange(cy, cx, cols); for (int y = cy + 1; y < rows; y++) grid[y] = blankRow(); }
                else if (mode == 1) { for (int y = 0; y < cy; y++) grid[y] = blankRow(); eraseRange(cy, 0, cx + 1); }
                else { grid = blankGrid(cols, rows); if (mode == 3) scrollback.clear(); }
                break;
            }
            case 'K': {
                int mode = args.isEmpty() ? 0 : args.get(0);
                if (mode == 0) eraseRange(cy, cx, cols);
                else if (mode == 1) eraseRange(cy, 0, cx + 1);
                else eraseRange(cy, 0, cols);
                break;
            }
            case 'L': if (cy >= scrollTop && cy <= scrollBottom) scrollDown(cy, scrollBottom, Math.min(arg.apply(0), scrollBottom - cy + 1)); break;
            case 'M': if (cy >= scrollTop && cy <= scrollBottom) scrollUp(cy, scrollBottom, Math.min(arg.apply(0), scrollBottom - cy + 1), false); break;
            case 'P': {
                int n = Math.min(arg.apply(0), cols - cx);
                for (int x = cx; x < cols - n; x++) grid[cy][x] = grid[cy][x + n].copy();
                eraseRange(cy, cols - n, cols);
                break;
            }
            case '@': insertChars(Math.min(arg.apply(0), cols - cx)); break;
            case 'X': eraseRange(cy, cx, Math.min(cols, cx + arg.apply(0))); break;
            case 'S': scrollUp(scrollTop, scrollBottom, Math.min(arg.apply(0), rows), true); break;
            case 'T': scrollDown(scrollTop, scrollBottom, Math.min(arg.apply(0), rows)); break;
            case 'r': {
                int top = arg.apply(0) - 1;
                int bottom = (args.size() > 1 && args.get(1) > 0 ? args.get(1) : rows) - 1;
                if (top < bottom) { scrollTop = clamp(top, rows); scrollBottom = clamp(bottom, rows); }
                cx = 0; cy = 0;
                break;
            }
            case 'm': sgr(args); break;
            case 's': savedX = cx; savedY = cy; break;
            case 'u': cx = clamp(savedX, cols); cy = clamp(savedY, rows); break;
            case 'h': setMode(priv, args, true); break;
            case 'l': setMode(priv, args, false); break;
            default: break; // n, c, q, dll: abaikan dengan jujur
        }
    }

    private void eraseRange(int y, int x0, int x1) {
        for (int x = Math.max(0, x0); x < Math.min(cols, x1); x++) grid[y][x].blank(curBg);
    }

    private void setMode(boolean priv, List<Integer> args, boolean on) {
        for (int a : args) {
            if (priv && (a == 1049 || a == 47 || a == 1047)) {
                if (on && altGrid == null) {
                    altGrid = grid;
                    grid = blankGrid(cols, rows);
                    savedX = cx; savedY = cy;
                    cx = 0; cy = 0;
                } else if (!on && altGrid != null) {
                    grid = altGrid;
                    altGrid = null;
                    cx = clamp(savedX, cols); cy = clamp(savedY, rows);
                }
            } else if (priv && a == 25) {
                cursorVisible = on;
            } else if (!priv && a == 4) {
                insertMode = on;
            }
        }
    }

    private void sgr(List<Integer> args) {
        if (args.isEmpty()) args.add(0);
        for (int i = 0; i < args.size(); i++) {
            int a = args.get(i);
            if (a == 0) { curFg = -1; curBg = -1; bold = false; }
            else if (a == 1) bold = true;
            else if (a == 22) bold = false;
            else if (a >= 30 && a <= 37) curFg = a - 30;
            else if (a == 39) curFg = -1;
            else if (a >= 40 && a <= 47) curBg = a - 40;
            else if (a == 49) curBg = -1;
            else if (a >= 90 && a <= 97) curFg = a - 90 + 8;
            else if (a >= 100 && a <= 107) curBg = a - 100 + 8;
            else if ((a == 38 || a == 48) && i + 1 < args.size()) {
                boolean fg = a == 38;
                if (args.get(i + 1) == 5 && i + 2 < args.size()) {
                    if (fg) curFg = args.get(i + 2) & 0xff; else curBg = args.get(i + 2) & 0xff;
                    i += 2;
                } else if (args.get(i + 1) == 2 && i + 4 < args.size()) {
                    int rgb = 0x1000000 | ((args.get(i + 2) & 0xff) << 16)
                            | ((args.get(i + 3) & 0xff) << 8) | (args.get(i + 4) & 0xff);
                    if (fg) curFg = rgb; else curBg = rgb;
                    i += 4;
                }
            }
        }
    }

    /** Salinan baris untuk digambar/diuji: scrollback + layar, atau layar saja. */
    public synchronized List<Cell[]> snapshot(boolean withScrollback) {
        List<Cell[]> out = new ArrayList<>();
        if (withScrollback) for (Cell[] line : scrollback) out.add(copyRow(line));
        for (Cell[] line : grid) out.add(copyRow(line));
        return out;
    }

    private Cell[] copyRow(Cell[] row) {
        Cell[] r = new Cell[row.length];
        for (int x = 0; x < row.length; x++) r[x] = row[x].copy();
        return r;
    }

    /** Teks layar saat ini (untuk uji). */
    public synchronized String screenText() {
        StringBuilder b = new StringBuilder();
        for (Cell[] line : grid) {
            StringBuilder row = new StringBuilder();
            for (Cell c : line) row.append(c.ch);
            b.append(row.toString().replaceAll("\\s+$", "")).append('\n');
        }
        return b.toString().replaceAll("\\s+$", "");
    }
}

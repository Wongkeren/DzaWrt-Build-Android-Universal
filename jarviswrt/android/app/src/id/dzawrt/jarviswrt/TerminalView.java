package id.dzawrt.jarviswrt;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.text.InputType;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.inputmethod.BaseInputConnection;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;
import android.view.inputmethod.InputMethodManager;

import java.util.List;

/** Layar terminal: gelap, monospace, scrollback disentuh geser,
 *  ketuk untuk keyboard. Menggambar VtScreen. */
public class TerminalView extends View {
    public interface Listener {
        void onBytes(byte[] bytes);
        void onResize(int cols, int rows);
    }

    /** Tekan lama = mulai pilih teks (ala Termius): Activity menampilkan
     *  bar COPY / PASTE / SELECT ALL. */
    public interface SelectionListener { void onSelectionMode(boolean active); }

    private static final int[] PALETTE16 = {
            0xFF000000, 0xFFCD3131, 0xFF0DBC79, 0xFFE5E510,
            0xFF2472C8, 0xFFBC3FBC, 0xFF11A8CD, 0xFFE5E5E5,
            0xFF666666, 0xFFF14C4C, 0xFF23D18B, 0xFFF5F543,
            0xFF3B8EEA, 0xFFD670D6, 0xFF29B8DB, 0xFFFFFFFF
    };
    private static final int DEFAULT_FG = 0xFF8CF5A8;
    private static final int DEFAULT_BG = 0xFF04120A;

    private final VtScreen screen = new VtScreen(80, 24);
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private float fontSp = TerminalFont.DEFAULT_SP; // 9sp, lalu Prefs
    private float charW = 10f, lineH = 20f, baseline = 16f;
    private int cols = 80, rows = 24;
    private int scrollOffset = 0; // baris dari bawah; 0 = paling bawah
    private Listener listener;
    private SelectionListener selListener;
    private boolean ctrlArmed = false;
    private float padPx;
    // Pilihan teks: indeks baris absolut (scrollback+layar) & kolom.
    private boolean selecting = false;
    private int selStartLine = -1, selStartCol, selEndLine = -1, selEndCol;
    // Jangkar blok kata hasil tekan lama: geser hanya memperluas
    // keluar dari blok ini, tidak menyusutkannya.
    private int anchorLine = -1, anchorStartCol, anchorEndCol;
    private boolean cursorOn = true;

    public TerminalView(Context ctx) {
        super(ctx);
        setFocusable(true);
        setFocusableInTouchMode(true);
        paint.setTypeface(Typeface.MONOSPACE);
        setBackgroundColor(DEFAULT_BG);
        padPx = 4f * getResources().getDisplayMetrics().density;
        applyFont();
        // Perkiraan awal dari lebar layar agar PTY tidak mulai 80 kolom
        // di HP sempit (prompt kacau) sebelum layout pertama.
        int screenW = getResources().getDisplayMetrics().widthPixels;
        if (charW > 0) {
            cols = Math.max(20, (int) ((screenW - 2 * padPx) / charW));
            screen.resize(cols, rows);
        }
    }

    public VtScreen screen() { return screen; }
    public void setListener(Listener l) { listener = l; }
    public void setSelectionListener(SelectionListener l) { selListener = l; }
    public float fontSp() { return fontSp; }
    public boolean ctrlArmed() { return ctrlArmed; }
    public void setCtrlArmed(boolean v) { ctrlArmed = v; }

    public void setFontSp(float sp) {
        fontSp = TerminalFont.clamp(sp);
        applyFont();
        relayout();
        invalidate();
    }

    private void applyFont() {
        float px = fontSp * getResources().getDisplayMetrics().scaledDensity;
        paint.setTextSize(px);
        charW = paint.measureText("M");
        Paint.FontMetrics fm = paint.getFontMetrics();
        lineH = fm.descent - fm.ascent + 2f;
        baseline = -fm.ascent + 1f;
    }

    private void relayout() {
        int w = getWidth(), h = getHeight();
        if (w <= 0 || h <= 0 || charW <= 0) return;
        int nc = Math.max(10, (int) ((w - 2 * padPx) / charW));
        int nr = Math.max(4, (int) ((h - padPx) / lineH));
        if (nc != cols || nr != rows) {
            cols = nc; rows = nr;
            screen.resize(cols, rows);
            if (listener != null) listener.onResize(cols, rows);
        }
    }

    @Override
    protected void onSizeChanged(int w, int h, int ow, int oh) {
        super.onSizeChanged(w, h, ow, oh);
        relayout();
    }

    public int cols() { return cols; }
    public int rows() { return rows; }

    public void feedText(String text) {
        screen.feed(text);
        if (scrollOffset == 0) postInvalidate();
        else postInvalidate();
    }

    public void scrollToBottom() {
        scrollOffset = 0;
        invalidate();
    }

    private int colorOf(int code, boolean isBg) {
        if (code < 0) return isBg ? DEFAULT_BG : DEFAULT_FG;
        if (code >= 0x1000000) return 0xFF000000 | (code & 0xFFFFFF);
        if (code < 16) return PALETTE16[code];
        if (code < 232) {
            int v = code - 16;
            int r = v / 36, g = (v % 36) / 6, b = v % 6;
            return Color.rgb(r == 0 ? 0 : 55 + r * 40,
                    g == 0 ? 0 : 55 + g * 40,
                    b == 0 ? 0 : 55 + b * 40);
        }
        int gray = 8 + (code - 232) * 10;
        return Color.rgb(gray, gray, gray);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        canvas.drawColor(DEFAULT_BG);
        List<VtScreen.Cell[]> lines = screen.snapshot(true);
        int total = lines.size();
        int maxOffset = Math.max(0, total - rows);
        if (scrollOffset > maxOffset) scrollOffset = maxOffset;
        int start = Math.max(0, total - rows - scrollOffset);
        int cursorRow = screen.scrollbackSize() + screen.cursorY();
        for (int r = 0; r < rows && start + r < total; r++) {
            VtScreen.Cell[] line = lines.get(start + r);
            float y = padPx / 2 + r * lineH;
            for (int x = 0; x < line.length && x < cols; x++) {
                VtScreen.Cell cell = line[x];
                boolean isCursor = cursorOn && scrollOffset == 0 && screen.cursorVisible()
                        && start + r == cursorRow && x == screen.cursorX();
                int bg = isCursor ? DEFAULT_FG : colorOf(cell.bg, true);
                if (selecting && inSelection(start + r, x)) bg = 0xFF166534;
                if (bg != DEFAULT_BG) {
                    paint.setColor(bg);
                    canvas.drawRect(padPx + x * charW, y, padPx + (x + 1) * charW, y + lineH, paint);
                }
                if (cell.ch != ' ') {
                    int fg = isCursor ? DEFAULT_BG : colorOf(cell.fg, false);
                    if (cell.bold && cell.fg >= 0 && cell.fg < 8) fg = PALETTE16[cell.fg + 8];
                    paint.setColor(fg);
                    paint.setFakeBoldText(cell.bold);
                    canvas.drawText(String.valueOf(cell.ch), padPx + x * charW, y + baseline, paint);
                    paint.setFakeBoldText(false);
                }
            }
        }
        if (scrollOffset > 0) {
            paint.setColor(0xCC1E293B);
            String note = "riwayat " + scrollOffset + " baris — geser turun untuk kembali";
            float w = Math.min(getWidth(), paint.measureText(note) + 24);
            canvas.drawRect(getWidth() - w, 0, getWidth(), lineH + 8, paint);
            paint.setColor(Color.WHITE);
            canvas.drawText(note, getWidth() - w + 12, baseline + 2, paint);
        }
    }

    // ---------- pilihan teks (tekan lama, ala Termius) ----------
    private int[] selNorm() { // {lineA,colA,lineB,colB} urut
        if (selStartLine < selEndLine
                || (selStartLine == selEndLine && selStartCol <= selEndCol))
            return new int[]{selStartLine, selStartCol, selEndLine, selEndCol};
        return new int[]{selEndLine, selEndCol, selStartLine, selStartCol};
    }

    private boolean inSelection(int line, int col) {
        if (selStartLine < 0) return false;
        int[] n = selNorm();
        if (line < n[0] || line > n[2]) return false;
        if (line == n[0] && col < n[1]) return false;
        if (line == n[2] && col > n[3]) return false;
        return true;
    }

    public boolean isSelecting() { return selecting; }

    public void selectAll() {
        List<VtScreen.Cell[]> lines = screen.snapshot(true);
        if (lines.isEmpty()) return;
        selecting = true;
        anchorLine = -1;
        selStartLine = 0; selStartCol = 0;
        selEndLine = lines.size() - 1;
        selEndCol = Math.max(0, cols - 1);
        scrollOffset = Math.max(0, lines.size() - rows);
        if (selListener != null) selListener.onSelectionMode(true);
        invalidate();
    }

    public void clearSelection() {
        selecting = false;
        anchorLine = -1;
        selStartLine = selEndLine = -1;
        if (selListener != null) selListener.onSelectionMode(false);
        invalidate();
    }

    /** Teks terpilih, spasi ekor tiap baris dibuang. */
    public String selectedText() {
        if (!selecting || selStartLine < 0) return "";
        List<VtScreen.Cell[]> lines = screen.snapshot(true);
        int[] n = selNorm();
        StringBuilder out = new StringBuilder();
        for (int line = n[0]; line <= n[2] && line < lines.size(); line++) {
            VtScreen.Cell[] row = lines.get(line);
            int c0 = line == n[0] ? n[1] : 0;
            int c1 = line == n[2] ? n[3] : row.length - 1;
            StringBuilder sb = new StringBuilder();
            for (int x = c0; x <= c1 && x < row.length; x++) sb.append(row[x].ch);
            out.append(sb.toString().replaceAll("\\s+$", ""));
            if (line < n[2]) out.append('\n');
        }
        return out.toString();
    }

    private int[] cellAt(float px, float py) {
        List<VtScreen.Cell[]> lines = screen.snapshot(true);
        int total = lines.size();
        int start = Math.max(0, total - rows - scrollOffset);
        int r = (int) ((py - padPx / 2) / lineH);
        r = Math.max(0, Math.min(rows - 1, r));
        int c = (int) ((px - padPx) / charW);
        c = Math.max(0, Math.min(cols - 1, c));
        return new int[]{Math.min(total - 1, start + r), c};
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        postDelayed(blink, 550);
    }

    @Override
    protected void onDetachedFromWindow() {
        removeCallbacks(blink);
        super.onDetachedFromWindow();
    }

    private final Runnable blink = new Runnable() {
        @Override public void run() {
            cursorOn = !cursorOn;
            invalidate();
            postDelayed(this, 550);
        }
    };

    // ---------- sentuh: geser = scrollback, ketuk = keyboard,
    // tekan lama = pilih teks lalu geser untuk memperluas ----------

    private float downX, downY, lastY;
    private boolean dragged;
    private final Runnable longPress = () -> {
        int[] cell = cellAt(downX, downY);
        // Langsung satu blok: kata tanpa spasi yang ditekan
        // terpilih utuh, bukan satu huruf saja.
        List<VtScreen.Cell[]> lines = screen.snapshot(true);
        StringBuilder sb = new StringBuilder();
        if (cell[0] >= 0 && cell[0] < lines.size())
            for (VtScreen.Cell c : lines.get(cell[0])) sb.append(c.ch);
        int[] word = TerminalLogic.wordRange(sb.toString(), cell[1]);
        selecting = true;
        anchorLine = selStartLine = selEndLine = cell[0];
        anchorStartCol = selStartCol = word[0];
        anchorEndCol = selEndCol = word[1];
        performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS);
        if (selListener != null) selListener.onSelectionMode(true);
        invalidate();
    };

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downX = e.getX();
                downY = lastY = e.getY();
                dragged = false;
                postDelayed(longPress, 450);
                return true;
            case MotionEvent.ACTION_MOVE: {
                if (selecting) {
                    int[] cell = cellAt(e.getX(), e.getY());
                    if (anchorLine >= 0
                            && (cell[0] < anchorLine
                            || (cell[0] == anchorLine && cell[1] < anchorStartCol))) {
                        selStartLine = cell[0]; selStartCol = cell[1];
                        selEndLine = anchorLine; selEndCol = anchorEndCol;
                    } else if (anchorLine >= 0
                            && (cell[0] > anchorLine
                            || (cell[0] == anchorLine && cell[1] > anchorEndCol))) {
                        selStartLine = anchorLine; selStartCol = anchorStartCol;
                        selEndLine = cell[0]; selEndCol = cell[1];
                    } else if (anchorLine >= 0) {
                        selStartLine = selEndLine = anchorLine;
                        selStartCol = anchorStartCol; selEndCol = anchorEndCol;
                    } else {
                        selEndLine = cell[0];
                        selEndCol = cell[1];
                    }
                    // Tepi atas/bawah: ikut gulir agar bisa pilih jauh.
                    if (e.getY() < lineH) scrollOffset++;
                    else if (e.getY() > getHeight() - lineH)
                        scrollOffset = Math.max(0, scrollOffset - 1);
                    invalidate();
                    return true;
                }
                float dy = e.getY() - lastY;
                if (Math.abs(e.getY() - downY) > 12 || Math.abs(e.getX() - downX) > 12) {
                    dragged = true;
                    removeCallbacks(longPress);
                }
                if (dragged) {
                    int linesDelta = (int) (dy / lineH);
                    if (linesDelta != 0) {
                        scrollOffset = Math.max(0, scrollOffset + linesDelta);
                        lastY = e.getY();
                        invalidate();
                    }
                }
                return true;
            }
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                removeCallbacks(longPress);
                if (!dragged && !selecting
                        && e.getActionMasked() == MotionEvent.ACTION_UP) {
                    requestFocus();
                    InputMethodManager imm = (InputMethodManager)
                            getContext().getSystemService(Context.INPUT_METHOD_SERVICE);
                    if (imm != null) imm.showSoftInput(this, InputMethodManager.SHOW_IMPLICIT);
                }
                return true;
            default:
                return super.onTouchEvent(e);
        }
    }

    // ---------- keyboard lunak ----------
    @Override
    public boolean onCheckIsTextEditor() { return true; }

    @Override
    public InputConnection onCreateInputConnection(EditorInfo outAttrs) {
        outAttrs.inputType = InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
                | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD;
        outAttrs.imeOptions = EditorInfo.IME_FLAG_NO_EXTRACT_UI
                | EditorInfo.IME_FLAG_NO_FULLSCREEN;
        return new BaseInputConnection(this, false) {
            @Override
            public boolean commitText(CharSequence text, int newCursorPosition) {
                if (text != null && text.length() > 0) sendText(text.toString());
                return true;
            }

            @Override
            public boolean deleteSurroundingText(int beforeLength, int afterLength) {
                for (int i = 0; i < beforeLength; i++) send(KeyBytes.BACKSPACE);
                return true;
            }

            @Override
            public boolean sendKeyEvent(KeyEvent event) {
                if (event.getAction() == KeyEvent.ACTION_DOWN) handleKey(event);
                return true;
            }
        };
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (handleKey(event)) return true;
        return super.onKeyDown(keyCode, event);
    }

    private boolean handleKey(KeyEvent event) {
        switch (event.getKeyCode()) {
            case KeyEvent.KEYCODE_ENTER: case KeyEvent.KEYCODE_NUMPAD_ENTER:
                send(KeyBytes.ENTER); return true;
            case KeyEvent.KEYCODE_DEL: send(KeyBytes.BACKSPACE); return true;
            case KeyEvent.KEYCODE_TAB: send(KeyBytes.TAB); return true;
            case KeyEvent.KEYCODE_ESCAPE: send(KeyBytes.ESC); return true;
            case KeyEvent.KEYCODE_DPAD_UP: send(KeyBytes.UP); return true;
            case KeyEvent.KEYCODE_DPAD_DOWN: send(KeyBytes.DOWN); return true;
            case KeyEvent.KEYCODE_DPAD_LEFT: send(KeyBytes.LEFT); return true;
            case KeyEvent.KEYCODE_DPAD_RIGHT: send(KeyBytes.RIGHT); return true;
            default:
                int unicode = event.getUnicodeChar(event.getMetaState());
                if (unicode > 0) {
                    sendText(String.valueOf((char) unicode));
                    return true;
                }
                return false;
        }
    }

    public void sendText(String text) {
        if (ctrlArmed && text.length() == 1) {
            byte[] b = KeyBytes.ctrl(text.charAt(0));
            ctrlArmed = false;
            if (b.length > 0) { send(b); return; }
        }
        send(KeyBytes.text(text));
    }

    public void send(byte[] bytes) {
        scrollOffset = 0;
        if (selecting) clearSelection();
        if (listener != null && bytes.length > 0) listener.onBytes(bytes);
        invalidate();
    }
}

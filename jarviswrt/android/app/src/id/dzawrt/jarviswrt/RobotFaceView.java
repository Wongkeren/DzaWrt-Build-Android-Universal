package id.dzawrt.jarviswrt;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.os.Handler;
import android.os.Looper;
import android.view.View;

/** Robot JarvisWrt full body beranimasi joget (v3.8), gambar vektor
 *  sendiri di Canvas: kepala helm, badan armor + inti menyala, tangan
 *  dan kaki bersegmen. Idle/mendengarkan joget, berpikir goyang pelan,
 *  bicara bergoyang mengikuti suara, sukses lompat tangan ke atas,
 *  gagal lesu. Ringan: ~30fps hanya saat terlihat & aktif, berhenti
 *  saat tab tidak aktif / layar ditinggalkan. Seluruh robot tetap
 *  tombol perintah suara. */
public class RobotFaceView extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private final Path path = new Path();
    private final Handler handler = new Handler(Looper.getMainLooper());

    private int state = FaceLogic.IDLE;
    private float micLevel = 0f;
    private float speechLevel = 0f;
    private boolean active = true;
    private boolean running = false;
    private long flashUntilMs = 0;

    private final Runnable frame = new Runnable() {
        @Override public void run() {
            if (!shouldAnimate()) { running = false; return; }
            long now = System.currentTimeMillis();
            if (FaceLogic.isFlash(state) && now > flashUntilMs) {
                state = FaceLogic.IDLE;
            }
            micLevel *= 0.82f;
            speechLevel *= 0.85f;
            invalidate();
            handler.postDelayed(this, 33);
        }
    };

    public RobotFaceView(Context c) {
        super(c);
        setContentDescription("Robot JarvisWrt joget, tombol perintah suara");
        setClickable(true);
        setFocusable(true);
    }

    public void setState(int s) {
        state = s;
        if (FaceLogic.isFlash(s)) {
            flashUntilMs = System.currentTimeMillis() + 1800;
        }
        invalidate();
        startIfNeeded();
    }

    public int getState() { return state; }

    public void setMicLevel(float level) {
        micLevel = Math.max(micLevel, FaceLogic.clamp01(level));
    }

    public void setSpeechLevel(float level) {
        speechLevel = Math.max(speechLevel, FaceLogic.clamp01(level));
    }

    public void setActive(boolean on) {
        active = on;
        if (on) startIfNeeded();
        else stopLoop();
    }

    private boolean shouldAnimate() {
        return active && isAttachedToWindow()
                && getVisibility() == VISIBLE
                && getWindowVisibility() == VISIBLE;
    }

    private void startIfNeeded() {
        if (!running && shouldAnimate()) {
            running = true;
            handler.post(frame);
        }
    }

    private void stopLoop() {
        running = false;
        handler.removeCallbacks(frame);
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        startIfNeeded();
    }

    @Override protected void onDetachedFromWindow() {
        stopLoop();
        super.onDetachedFromWindow();
    }

    @Override protected void onVisibilityChanged(View changed, int visibility) {
        super.onVisibilityChanged(changed, visibility);
        if (visibility == VISIBLE) startIfNeeded(); else stopLoop();
    }

    @Override protected void onWindowVisibilityChanged(int visibility) {
        super.onWindowVisibilityChanged(visibility);
        if (visibility == VISIBLE) startIfNeeded(); else stopLoop();
    }

    // ---- helper gambar (koordinat virtual 200x240, diskala ke view) ----
    private float u;      // satuan skala
    private float ox, oy; // titik asal virtual (0,0)

    private float X(float vx) { return ox + vx * u; }
    private float Y(float vy) { return oy + vy * u; }

    private void fill(int color) {
        paint.setShader(null);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(color);
    }

    private void circle(float vx, float vy, float r, int color) {
        fill(color);
        canvasRef.drawCircle(X(vx), Y(vy), r * u, paint);
    }

    private void rrect(float l, float t, float r, float b, float rad, int color) {
        fill(color);
        rect.set(X(l), Y(t), X(r), Y(b));
        canvasRef.drawRoundRect(rect, rad * u, rad * u, paint);
    }

    /** Ruas anggota badan: garis tebal ujung bulat. */
    private void limb(float x1, float y1, float x2, float y2, float wdt, int color) {
        paint.setShader(null);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeWidth(wdt * u);
        paint.setColor(color);
        canvasRef.drawLine(X(x1), Y(y1), X(x2), Y(y2), paint);
        paint.setStyle(Paint.Style.FILL);
    }

    private Canvas canvasRef;

    /** Bintang kilau 4 titik. */
    private void sparkle(float vx, float vy, float r, int color, float alpha) {
        fill(color);
        paint.setAlpha((int) (255 * alpha));
        path.reset();
        path.moveTo(X(vx), Y(vy - r));
        path.quadTo(X(vx), Y(vy), X(vx + r), Y(vy));
        path.quadTo(X(vx), Y(vy), X(vx), Y(vy + r));
        path.quadTo(X(vx), Y(vy), X(vx - r), Y(vy));
        path.quadTo(X(vx), Y(vy), X(vx), Y(vy - r));
        canvasRef.drawPath(path, paint);
        paint.setAlpha(255);
    }

    /** Not musik kecil melayang (lingkaran + tangkai + bendera). */
    private void musicNote(float vx, float vy, float s, int color, float alpha) {
        fill(color);
        paint.setAlpha((int) (255 * alpha));
        rect.set(X(vx - 4 * s), Y(vy - 3 * s), X(vx + 4 * s), Y(vy + 3 * s));
        canvasRef.drawOval(rect, paint);
        rect.set(X(vx + 2.6f * s), Y(vy - 15 * s), X(vx + 4.2f * s), Y(vy));
        canvasRef.drawRect(rect, paint);
        path.reset();
        path.moveTo(X(vx + 2.6f * s), Y(vy - 15 * s));
        path.quadTo(X(vx + 11 * s), Y(vy - 13 * s), X(vx + 10 * s), Y(vy - 6 * s));
        path.quadTo(X(vx + 7 * s), Y(vy - 10 * s), X(vx + 2.6f * s), Y(vy - 9 * s));
        path.close();
        canvasRef.drawPath(path, paint);
        paint.setAlpha(255);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        canvasRef = canvas;
        long now = System.currentTimeMillis();
        float w = getWidth(), h = getHeight();
        u = Math.min(w / 200f, h / 240f);
        ox = (w - 200f * u) / 2f;
        oy = (h - 240f * u) / 2f;

        int ring = FaceLogic.ringColor(state);
        float level = state == FaceLogic.LISTEN ? micLevel : speechLevel;
        float bob = FaceLogic.danceBob(state, now, level);       // 0..1 naik
        float sway = FaceLogic.danceSway(state, now);            // -1..1
        float bounceY = -bob * 9f;
        float swayX = sway * 5f;

        // ---- latar: halo cincin + kilau + not musik ----
        float pulse = state == FaceLogic.LISTEN
                ? 1f + 0.03f * (float) Math.sin(now / 160.0) + micLevel * 0.04f
                : 1f;
        paint.setShader(null);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(3.2f * u);
        paint.setColor(ring);
        paint.setAlpha(state == FaceLogic.IDLE ? 130 : 220);
        rect.set(X(100 - 86 * pulse), Y(118 - 104 * pulse),
                X(100 + 86 * pulse), Y(118 + 104 * pulse));
        canvas.drawOval(rect, paint);
        paint.setAlpha(70);
        paint.setStrokeWidth(1.6f * u);
        rect.set(X(100 - 76 * pulse), Y(118 - 94 * pulse),
                X(100 + 76 * pulse), Y(118 + 94 * pulse));
        canvas.drawOval(rect, paint);
        paint.setAlpha(255);
        paint.setStyle(Paint.Style.FILL);

        if (state == FaceLogic.THINK) {
            fill(ring);
            for (int i = 0; i < 3; i++) {
                double a = now / 420.0 + i * (Math.PI * 2 / 3);
                canvas.drawCircle(X(100 + (float) Math.cos(a) * 86),
                        Y(118 + (float) Math.sin(a) * 104), 5.5f * u, paint);
            }
        }
        boolean dancing = state != FaceLogic.FAIL && state != FaceLogic.THINK;
        if (dancing) {
            float t = (now % 2400) / 2400f;
            musicNote(26, 96 - t * 46, 0.9f, 0xFF38BDF8, 1f - t);
            float t2 = ((now + 1200) % 2400) / 2400f;
            musicNote(168, 110 - t2 * 52, 0.75f, 0xFFF472B6, 1f - t2);
            sparkle(34, 150 + (float) Math.sin(now / 300.0) * 5, 6, 0xFFFDE68A, 0.9f);
            sparkle(168, 62 + (float) Math.cos(now / 340.0) * 5, 5, 0xFFA5B4FC, 0.9f);
        }
        if (state == FaceLogic.SUCCESS) {
            sparkle(46, 44, 8, 0xFF86EFAC, 1f);
            sparkle(156, 38, 7, 0xFFFDE68A, 1f);
            sparkle(100, 22, 6, 0xFFF472B6, 1f);
        }

        // ---- bayangan lantai (mengecil saat melompat) ----
        fill(0xFF020617);
        paint.setAlpha((int) (150 - bob * 60));
        float shW = 58 - bob * 14;
        rect.set(X(100 - shW), Y(224), X(100 + shW), Y(236));
        canvas.drawOval(rect, paint);
        paint.setAlpha(255);

        canvas.save();
        canvas.translate(swayX * u, bounceY * u);
        canvas.rotate(sway * 3.2f, X(100), Y(215));

        // ---- kaki (di belakang badan) ----
        for (int side = -1; side <= 1; side += 2) {
            float step = FaceLogic.legStep(state, now, side);
            float hipX = 100 + side * 20, hipY = 172;
            float footX = 100 + side * (26 + step * 7);
            float footY = 220 - step * 15;
            float kneeX = (hipX + footX) / 2 + side * 5;
            float kneeY = (hipY + footY) / 2 + 3 - step * 5;
            limb(hipX, hipY, kneeX, kneeY, 17, 0xFF1E293B);
            limb(kneeX, kneeY, footX, footY - 6, 14, 0xFF334155);
            circle(kneeX, kneeY, 9.5f, 0xFF475569);
            circle(kneeX, kneeY, 4.5f, ring);
            // sepatu keren + sol menyala
            rrect(footX - 17, footY - 11, footX + 19, footY + 3, 7, 0xFF2563EB);
            rrect(footX - 17, footY, footX + 19, footY + 6, 3, 0xFF22D3EE);
            rrect(footX - 8, footY - 16, footX + 8, footY - 8, 4, 0xFF7C3AED);
        }

        // ---- lengan (di belakang/samping badan) ----
        for (int side = -1; side <= 1; side += 2) {
            float swing = FaceLogic.armSwing(state, now, side);
            float shX = 100 + side * 40, shY = 108;
            float handX, handY;
            if (state == FaceLogic.SUCCESS) {
                handX = 100 + side * 66; handY = 42 - bob * 6;
            } else if (state == FaceLogic.FAIL) {
                handX = 100 + side * 52; handY = 168;
            } else if (state == FaceLogic.THINK && side > 0) {
                handX = 126; handY = 78; // tangan ke dagu mikir
            } else {
                // joget: tangan naik-turun bergantian, kadang melambai
                handX = 100 + side * (62 + Math.max(0, swing) * 10);
                handY = 118 - swing * 44 - level * 8;
            }
            float elX = (shX + handX) / 2 + side * 12;
            float elY = (shY + handY) / 2 + 12;
            limb(shX, shY, elX, elY, 16, 0xFF1E293B);
            limb(elX, elY, handX, handY, 13, 0xFF334155);
            circle(elX, elY, 8.5f, 0xFF475569);
            // bantalan bahu armor
            circle(shX, shY - 2, 15, 0xFF6D28D9);
            paint.setShader(new LinearGradient(X(shX), Y(shY - 17), X(shX), Y(shY + 13),
                    0xFF8B5CF6, 0xFF2563EB, Shader.TileMode.CLAMP));
            paint.setStyle(Paint.Style.FILL);
            canvas.drawCircle(X(shX), Y(shY - 2), 15 * u, paint);
            paint.setShader(null);
            circle(shX, shY - 2, 5.5f, ring);
            // tangan sarung + jari
            circle(handX, handY, 11, 0xFFE2E8F0);
            for (int f = -1; f <= 1; f++) {
                limb(handX + f * 6, handY - 7,
                        handX + f * 8, handY - 16 - (f == 0 ? 3 : 0),
                        5, 0xFFE2E8F0);
            }
            circle(handX, handY + 1, 4.5f, ring);
        }

        // ---- badan armor ----
        paint.setShader(new LinearGradient(X(100), Y(92), X(100), Y(182),
                0xFF7C3AED, 0xFF1D4ED8, Shader.TileMode.CLAMP));
        paint.setStyle(Paint.Style.FILL);
        path.reset();
        path.moveTo(X(64), Y(98));
        path.quadTo(X(100), Y(86), X(136), Y(98));
        path.lineTo(X(130), Y(158));
        path.quadTo(X(100), Y(178), X(70), Y(158));
        path.close();
        canvas.drawPath(path, paint);
        paint.setShader(null);
        // pelat dada terang
        rrect(76, 104, 124, 140, 14, 0xFF312E81);
        paint.setAlpha(90);
        rrect(76, 104, 124, 118, 14, 0xFFFFFFFF);
        paint.setAlpha(255);
        // inti dada menyala mengikuti keadaan + level suara
        float corePulse = 1f + 0.12f * (float) Math.sin(now / 200.0) + level * 0.25f;
        circle(100, 123, 14 * corePulse, ring);
        circle(100, 123, 8.5f * corePulse, 0xFFFFFFFF);
        circle(100, 123, 4.5f, ring);
        // garis armor + sabuk
        limb(80, 148, 120, 148, 4, 0xFF38BDF8);
        rrect(72, 156, 128, 170, 7, 0xFF0F172A);
        rrect(92, 158.5f, 108, 167.5f, 3, 0xFFF59E0B);
        circle(80, 163, 3, 0xFF22D3EE);
        circle(120, 163, 3, 0xFF22D3EE);
        // leher
        rrect(90, 82, 110, 96, 5, 0xFF334155);

        // ---- kepala helm (miring mengikuti joget) ----
        canvas.save();
        canvas.rotate(FaceLogic.headTilt(state, now), X(100), Y(88));
        float hy = state == FaceLogic.FAIL ? 6 : 0;
        // antena + bola menyala
        limb(100, 28 + hy, 100, 16 + hy, 5, 0xFF475569);
        float antGlow = state == FaceLogic.LISTEN || state == FaceLogic.SPEAK
                ? 1f + 0.3f * (float) Math.abs(Math.sin(now / 160.0)) : 1f;
        circle(100, 14 + hy, 8 * antGlow, ring);
        paint.setAlpha(70);
        circle(100, 14 + hy, 13 * antGlow, ring);
        paint.setAlpha(255);
        circle(97, 11 + hy, 3, 0xFFFFFFFF);
        // pod telinga
        rrect(48, 48 + hy, 62, 76 + hy, 7, 0xFF334155);
        rrect(138, 48 + hy, 152, 76 + hy, 7, 0xFF334155);
        circle(55, 62 + hy, 4.5f, 0xFF22D3EE);
        circle(145, 62 + hy, 4.5f, 0xFF22D3EE);
        // helm gradien
        paint.setShader(new LinearGradient(X(100), Y(20 + hy), X(100), Y(92 + hy),
                0xFF8B5CF6, 0xFF1D4ED8, Shader.TileMode.CLAMP));
        paint.setStyle(Paint.Style.FILL);
        rect.set(X(58), Y(22 + hy), X(142), Y(92 + hy));
        canvas.drawRoundRect(rect, 30 * u, 30 * u, paint);
        paint.setShader(null);
        // kilau helm
        paint.setAlpha(80);
        rrect(68, 27 + hy, 104, 40 + hy, 8, 0xFFFFFFFF);
        paint.setAlpha(255);
        // visor wajah gelap
        rrect(66, 36 + hy, 134, 86 + hy, 22, 0xFF0B1226);
        paint.setAlpha(55);
        rrect(72, 40 + hy, 102, 52 + hy, 8, 0xFF7DD3FC);
        paint.setAlpha(255);

        // mata
        float eyeY = 56 + hy;
        float blink = FaceLogic.blink(now);
        float openK = Math.max(0.08f, 1f - blink * 0.92f);
        float lookX = 0, lookY = 0;
        if (state == FaceLogic.THINK) { lookX = 3; lookY = -3; }
        if (state == FaceLogic.IDLE) lookX = (float) Math.sin(now / 2400.0) * 2.5f;
        for (int side = -1; side <= 1; side += 2) {
            float ex = 100 + side * 17;
            if (state == FaceLogic.FAIL) {
                limb(ex - 6, eyeY - 6, ex + 6, eyeY + 6, 4.5f, 0xFFFCA5A5);
                limb(ex - 6, eyeY + 6, ex + 6, eyeY - 6, 4.5f, 0xFFFCA5A5);
            } else if (state == FaceLogic.SUCCESS) {
                // mata senyum ^ ^
                paint.setShader(null);
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeCap(Paint.Cap.ROUND);
                paint.setStrokeWidth(5 * u);
                paint.setColor(0xFF86EFAC);
                path.reset();
                path.moveTo(X(ex - 8), Y(eyeY + 3));
                path.quadTo(X(ex), Y(eyeY - 8), X(ex + 8), Y(eyeY + 3));
                canvas.drawPath(path, paint);
                paint.setStyle(Paint.Style.FILL);
            } else {
                fill(Color.WHITE);
                rect.set(X(ex - 9), Y(eyeY - 11 * openK),
                        X(ex + 9), Y(eyeY + 11 * openK));
                canvas.drawOval(rect, paint);
                if (openK > 0.3f) {
                    circle(ex + lookX, eyeY + lookY, 5.5f, 0xFF0EA5E9);
                    circle(ex + lookX, eyeY + lookY, 3, 0xFF0B1226);
                    circle(ex + lookX - 1.8f, eyeY + lookY - 2, 1.5f, Color.WHITE);
                }
            }
        }
        // pipi
        if (state == FaceLogic.SUCCESS || state == FaceLogic.SPEAK
                || state == FaceLogic.LISTEN) {
            paint.setAlpha(110);
            circle(76, 70 + hy, 6, 0xFFF472B6);
            circle(124, 70 + hy, 6, 0xFFF472B6);
            paint.setAlpha(255);
        }
        // mulut
        float mouthY = 74 + hy;
        float open = FaceLogic.mouthOpen(state, level, now);
        if (state == FaceLogic.SUCCESS) {
            paint.setShader(null);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeWidth(4.5f * u);
            paint.setColor(0xFF86EFAC);
            path.reset();
            path.moveTo(X(88), Y(mouthY - 3));
            path.quadTo(X(100), Y(mouthY + 10), X(112), Y(mouthY - 3));
            canvas.drawPath(path, paint);
            paint.setStyle(Paint.Style.FILL);
        } else if (state == FaceLogic.FAIL) {
            paint.setShader(null);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeWidth(4.5f * u);
            paint.setColor(0xFFFCA5A5);
            path.reset();
            path.moveTo(X(90), Y(mouthY + 5));
            path.quadTo(X(100), Y(mouthY - 4), X(110), Y(mouthY + 5));
            canvas.drawPath(path, paint);
            paint.setStyle(Paint.Style.FILL);
        } else if (state == FaceLogic.THINK) {
            circle(100, mouthY, 4, 0xFFFBBF24);
        } else {
            float openPx = 1.5f + open * 8f;
            float wHalf = 10 + open * 4;
            fill(0xFF020617);
            rect.set(X(100 - wHalf), Y(mouthY - openPx),
                    X(100 + wHalf), Y(mouthY + openPx));
            canvas.drawOval(rect, paint);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(2.4f * u);
            paint.setColor(state == FaceLogic.LISTEN ? 0xFFFCA5A5 : 0xFF7DD3FC);
            canvas.drawOval(rect, paint);
            paint.setStyle(Paint.Style.FILL);
            if (open > 0.35f) {
                fill(0xFFF472B6);
                rect.set(X(100 - wHalf * 0.5f), Y(mouthY + openPx * 0.2f),
                        X(100 + wHalf * 0.5f), Y(mouthY + openPx * 0.9f));
                canvas.drawOval(rect, paint);
            }
        }
        canvas.restore(); // kepala
        canvas.restore(); // badan joget

        if (!isEnabled()) {
            fill(0xFF0B1226);
            paint.setAlpha(120);
            canvas.drawRect(0, 0, w, h, paint);
            paint.setAlpha(255);
        }
    }
}

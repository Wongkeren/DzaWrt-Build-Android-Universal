package id.dzawrt.jarviswrt;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;

/** Ikon vektor digambar sendiri (Canvas) — pasti tampil di semua HP,
 *  tidak bergantung emoji font (keluhan v1.1: ikon MATIKAN STB jadi
 *  kotak kosong di HP pengguna). */
public final class Icons {
    public static final int REMOTE = 0, GLOBE = 1, TERMINAL = 2, GEAR = 3,
            MIC = 4, POWER = 5, RESTART = 6, CHART = 7, PHONE = 8,
            WIFI = 9, WIFI_OFF = 10, REFRESH = 11, CHECK = 12, WARN = 13,
            SHIELD = 14, CAT = 15, SAVE = 16, LOCK = 17, PLUG = 18, EYE = 19,
            TOMATO = 20, OPENCLASH = 21, ADGUARD = 22, FIREWALL = 23,
            RPCD = 24, UHTTPD = 25, FOLDER = 26, ROBOT = 27, SEARCH = 28,
            BACK = 29, UPLOAD = 30, DOWNLOAD = 31, TRASH = 32, PLUS = 33,
            FILE = 34, UP = 35, BOOK = 36;

    private Icons() {}

    public static Drawable drawable(int kind, int color, int sizePx) {
        return new IconDrawable(kind, color, sizePx);
    }

    private static final class IconDrawable extends Drawable {
        private final int kind, color, size;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

        IconDrawable(int kind, int color, int size) {
            this.kind = kind; this.color = color; this.size = size;
            paint.setColor(color);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeJoin(Paint.Join.ROUND);
        }

        @Override public int getIntrinsicWidth() { return size; }
        @Override public int getIntrinsicHeight() { return size; }
        @Override public void setAlpha(int alpha) { paint.setAlpha(alpha); }
        @Override public void setColorFilter(ColorFilter cf) { paint.setColorFilter(cf); }
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }

        @Override
        public void draw(Canvas c) {
            Rect b = getBounds();
            float w = b.width(), h = b.height();
            float u = Math.min(w, h) / 24f; // grid 24x24
            float ox = b.left + (w - 24 * u) / 2f, oy = b.top + (h - 24 * u) / 2f;
            paint.setStrokeWidth(2.1f * u);
            c.save();
            c.translate(ox, oy);
            c.scale(u, u);
            switch (kind) {
                case REMOTE: {
                    roundRect(c, 7, 2.5f, 17, 21.5f, 3);
                    dot(c, 12, 7, 1.6f); dot(c, 12, 12.5f, 2.4f);
                    line(c, 9.5f, 17.5f, 14.5f, 17.5f);
                    break;
                }
                case GLOBE: {
                    c.drawCircle(12, 12, 9, paint);
                    c.drawOval(new RectF(7.5f, 3, 16.5f, 21), paint);
                    line(c, 3.2f, 12, 20.8f, 12);
                    break;
                }
                case TERMINAL: {
                    roundRect(c, 3, 4.5f, 21, 19.5f, 2.5f);
                    path(c, 7, 9, 10.5f, 12, 7, 15);
                    line(c, 12.5f, 15.5f, 17, 15.5f);
                    break;
                }
                case GEAR: {
                    c.drawCircle(12, 12, 3.4f, paint);
                    for (int i = 0; i < 8; i++) {
                        double a = i * Math.PI / 4;
                        line(c, 12 + 6.2f * (float) Math.cos(a), 12 + 6.2f * (float) Math.sin(a),
                                12 + 9.2f * (float) Math.cos(a), 12 + 9.2f * (float) Math.sin(a));
                    }
                    break;
                }
                case MIC: {
                    roundRect(c, 9, 2.5f, 15, 13.5f, 3);
                    Path p = new Path();
                    p.moveTo(5.5f, 11);
                    p.arcTo(new RectF(5.5f, 5, 18.5f, 17.5f), 180, -180, false);
                    c.drawPath(p, paint);
                    line(c, 12, 17.5f, 12, 21.5f);
                    line(c, 8.5f, 21.5f, 15.5f, 21.5f);
                    break;
                }
                case POWER: {
                    Path p = new Path();
                    p.arcTo(new RectF(4.5f, 5, 19.5f, 20), -55, 290, false);
                    c.drawPath(p, paint);
                    line(c, 12, 3, 12, 11);
                    break;
                }
                case RESTART: case REFRESH: {
                    Path p = new Path();
                    p.arcTo(new RectF(4.5f, 4.5f, 19.5f, 19.5f), -40, 290, false);
                    c.drawPath(p, paint);
                    path(c, 19.8f, 3.2f, 19.6f, 8.2f, 14.8f, 7.4f);
                    break;
                }
                case CHART: {
                    line(c, 4, 4, 4, 20); line(c, 4, 20, 20.5f, 20);
                    line(c, 8, 16, 8, 11); line(c, 12.5f, 16, 12.5f, 7);
                    line(c, 17, 16, 17, 13);
                    break;
                }
                case PHONE: {
                    roundRect(c, 7, 2.5f, 17, 21.5f, 2.5f);
                    line(c, 10.5f, 18.8f, 13.5f, 18.8f);
                    break;
                }
                case WIFI: case WIFI_OFF: {
                    Path p1 = new Path(); p1.arcTo(new RectF(2.5f, 4, 21.5f, 23), 215, 110, false);
                    c.drawPath(p1, paint);
                    Path p2 = new Path(); p2.arcTo(new RectF(6, 7.5f, 18, 19.5f), 215, 110, false);
                    c.drawPath(p2, paint);
                    dot(c, 12, 17.8f, 1.7f);
                    if (kind == WIFI_OFF) line(c, 4, 4, 20, 20);
                    break;
                }
                case CHECK: {
                    path(c, 4.5f, 12.5f, 9.5f, 17.5f, 19.5f, 6.5f);
                    break;
                }
                case WARN: {
                    path(c, 12, 3.5f, 21.5f, 20, 2.5f, 20, 12, 3.5f);
                    line(c, 12, 9.5f, 12, 14.5f); dot(c, 12, 17.3f, 1.2f);
                    break;
                }
                case SHIELD: {
                    Path p = new Path();
                    p.moveTo(12, 3);
                    p.lineTo(19, 5.5f); p.lineTo(19, 11);
                    p.quadTo(19, 17.5f, 12, 21);
                    p.quadTo(5, 17.5f, 5, 11);
                    p.lineTo(5, 5.5f); p.close();
                    c.drawPath(p, paint);
                    path(c, 9, 11.5f, 11.2f, 13.8f, 15.2f, 9.2f);
                    break;
                }
                case CAT: {
                    path(c, 5.5f, 10, 4.5f, 4, 9.5f, 6.8f);
                    path(c, 18.5f, 10, 19.5f, 4, 14.5f, 6.8f);
                    c.drawOval(new RectF(4.5f, 6.5f, 19.5f, 20.5f), paint);
                    dot(c, 9, 12.5f, 1.1f); dot(c, 15, 12.5f, 1.1f);
                    break;
                }
                case SAVE: {
                    path(c, 5, 3.5f, 16.5f, 3.5f, 20, 7, 20, 20.5f, 5, 20.5f, 5, 3.5f);
                    roundRect(c, 8, 3.5f, 16, 9, 1);
                    roundRect(c, 8, 14, 16, 20.5f, 1);
                    break;
                }
                case LOCK: {
                    roundRect(c, 5.5f, 10.5f, 18.5f, 21, 2.5f);
                    Path p = new Path();
                    p.arcTo(new RectF(8, 3, 16, 12.5f), 180, 180, false);
                    c.drawPath(p, paint);
                    dot(c, 12, 15.8f, 1.6f);
                    break;
                }
                case PLUG: {
                    line(c, 9, 3, 9, 8); line(c, 15, 3, 15, 8);
                    path(c, 6.5f, 8, 17.5f, 8, 17.5f, 12, 12, 16.5f, 6.5f, 12, 6.5f, 8);
                    line(c, 12, 16.5f, 12, 21.5f);
                    break;
                }
                case EYE: {
                    Path p = new Path();
                    p.moveTo(2.5f, 12);
                    p.quadTo(12, 4, 21.5f, 12);
                    p.quadTo(12, 20, 2.5f, 12);
                    c.drawPath(p, paint);
                    c.drawCircle(12, 12, 3.2f, paint);
                    break;
                }
                case TOMATO: {
                    // Motif tomat digambar: badan merah + daun hijau.
                    Paint body = new Paint(Paint.ANTI_ALIAS_FLAG);
                    body.setStyle(Paint.Style.FILL);
                    body.setColor(0xFFE53935);
                    c.drawCircle(12, 14, 7.6f, body);
                    Paint shine = new Paint(Paint.ANTI_ALIAS_FLAG);
                    shine.setStyle(Paint.Style.FILL);
                    shine.setColor(0x66FFFFFF);
                    c.drawOval(new RectF(7.2f, 9.4f, 11.4f, 13.2f), shine);
                    Paint leaf = new Paint(Paint.ANTI_ALIAS_FLAG);
                    leaf.setStyle(Paint.Style.FILL);
                    leaf.setColor(0xFF43A047);
                    Path lp = new Path();
                    lp.moveTo(12, 7.6f);
                    lp.lineTo(7.4f, 5.2f); lp.lineTo(9.6f, 8.2f);
                    lp.lineTo(6.8f, 8.6f); lp.lineTo(10.4f, 9.4f);
                    lp.lineTo(12, 6.2f);
                    lp.lineTo(13.6f, 9.4f); lp.lineTo(17.2f, 8.6f);
                    lp.lineTo(14.4f, 8.2f); lp.lineTo(16.6f, 5.2f);
                    lp.close();
                    c.drawPath(lp, leaf);
                    Paint stem = new Paint(Paint.ANTI_ALIAS_FLAG);
                    stem.setStyle(Paint.Style.STROKE);
                    stem.setStrokeWidth(1.9f);
                    stem.setStrokeCap(Paint.Cap.ROUND);
                    stem.setColor(0xFF2E7D32);
                    c.drawLine(12, 6.4f, 12.8f, 3.4f, stem);
                    break;
                }
                case OPENCLASH: {
                    // Awan + petir (proxy cepat).
                    Path cloud = new Path();
                    cloud.moveTo(6.5f, 18.5f);
                    cloud.arcTo(new RectF(2.8f, 11, 10.2f, 18.5f), 90, 180, false);
                    cloud.arcTo(new RectF(7, 5.5f, 16, 14.5f), 180, 180, false);
                    cloud.arcTo(new RectF(14.5f, 10.5f, 21.2f, 18.5f), 270, 180, false);
                    cloud.close();
                    c.drawPath(cloud, paint);
                    Paint bolt = new Paint(Paint.ANTI_ALIAS_FLAG);
                    bolt.setStyle(Paint.Style.FILL);
                    bolt.setColor(0xFFF59E0B);
                    Path bp = new Path();
                    bp.moveTo(13.2f, 11.5f); bp.lineTo(10.2f, 16.2f);
                    bp.lineTo(12.3f, 16.2f); bp.lineTo(11.2f, 20.2f);
                    bp.lineTo(15.2f, 15.2f); bp.lineTo(13.1f, 15.2f);
                    bp.close();
                    c.drawPath(bp, bolt);
                    break;
                }
                case ADGUARD: {
                    // Perisai hijau + centang putih.
                    Paint sh = new Paint(Paint.ANTI_ALIAS_FLAG);
                    sh.setStyle(Paint.Style.FILL);
                    sh.setColor(0xFF16A34A);
                    Path p = new Path();
                    p.moveTo(12, 2.8f);
                    p.lineTo(19.5f, 5.4f); p.lineTo(19.5f, 11);
                    p.quadTo(19.5f, 17.8f, 12, 21.2f);
                    p.quadTo(4.5f, 17.8f, 4.5f, 11);
                    p.lineTo(4.5f, 5.4f); p.close();
                    c.drawPath(p, sh);
                    Paint tick = new Paint(Paint.ANTI_ALIAS_FLAG);
                    tick.setStyle(Paint.Style.STROKE);
                    tick.setStrokeWidth(2.4f);
                    tick.setStrokeCap(Paint.Cap.ROUND);
                    tick.setStrokeJoin(Paint.Join.ROUND);
                    tick.setColor(0xFFFFFFFF);
                    Path tp = new Path();
                    tp.moveTo(8.4f, 12.2f); tp.lineTo(11, 14.8f); tp.lineTo(15.8f, 9.4f);
                    c.drawPath(tp, tick);
                    break;
                }
                case FIREWALL: {
                    // Tembok bata.
                    roundRect(c, 3, 5, 21, 19.5f, 1.5f);
                    line(c, 3, 9.8f, 21, 9.8f);
                    line(c, 3, 14.6f, 21, 14.6f);
                    line(c, 8, 5, 8, 9.8f); line(c, 16, 5, 16, 9.8f);
                    line(c, 12, 9.8f, 12, 14.6f);
                    line(c, 8, 14.6f, 8, 19.5f); line(c, 16, 14.6f, 16, 19.5f);
                    break;
                }
                case RPCD: {
                    // Simpul-simpul terhubung (panggilan antar-layanan).
                    line(c, 12, 6.5f, 6, 16.5f);
                    line(c, 12, 6.5f, 18, 16.5f);
                    line(c, 6, 16.5f, 18, 16.5f);
                    c.drawCircle(12, 5.5f, 3, paint);
                    c.drawCircle(5.5f, 17.5f, 3, paint);
                    c.drawCircle(18.5f, 17.5f, 3, paint);
                    break;
                }
                case UHTTPD: {
                    // Tumpukan server web.
                    roundRect(c, 4, 4, 20, 10.5f, 2);
                    roundRect(c, 4, 13.5f, 20, 20, 2);
                    dot(c, 7.5f, 7.2f, 1.2f); dot(c, 7.5f, 16.7f, 1.2f);
                    line(c, 11, 7.2f, 16.5f, 7.2f);
                    line(c, 11, 16.7f, 16.5f, 16.7f);
                    break;
                }
                case FOLDER: {
                    Path p = new Path();
                    p.moveTo(3, 6.5f); p.lineTo(9.5f, 6.5f); p.lineTo(11.5f, 9);
                    p.lineTo(21, 9); p.lineTo(21, 19); p.lineTo(3, 19);
                    p.close();
                    c.drawPath(p, paint);
                    line(c, 3, 12.5f, 21, 12.5f);
                    break;
                }
                case ROBOT: {
                    roundRect(c, 5, 7.5f, 19, 19.5f, 3.5f);
                    line(c, 12, 7.5f, 12, 4); dot(c, 12, 3.4f, 1.3f);
                    dot(c, 9.2f, 12.5f, 1.4f); dot(c, 14.8f, 12.5f, 1.4f);
                    line(c, 9.5f, 16.5f, 14.5f, 16.5f);
                    break;
                }
                case SEARCH: {
                    c.drawCircle(10.5f, 10.5f, 6.5f, paint);
                    line(c, 15.4f, 15.4f, 20.5f, 20.5f);
                    break;
                }
                case BACK: {
                    path(c, 14.5f, 4.5f, 7.5f, 12, 14.5f, 19.5f);
                    break;
                }
                case UPLOAD: {
                    path(c, 7, 10, 12, 4.5f, 17, 10);
                    line(c, 12, 4.5f, 12, 16);
                    path(c, 4.5f, 15, 4.5f, 20, 19.5f, 20, 19.5f, 15);
                    break;
                }
                case DOWNLOAD: {
                    path(c, 7, 9.5f, 12, 15, 17, 9.5f);
                    line(c, 12, 3.5f, 12, 15);
                    path(c, 4.5f, 15, 4.5f, 20.5f, 19.5f, 20.5f, 19.5f, 15);
                    break;
                }
                case TRASH: {
                    line(c, 4, 6.5f, 20, 6.5f);
                    path(c, 9, 6.5f, 9.5f, 3.8f, 14.5f, 3.8f, 15, 6.5f);
                    path(c, 6, 6.5f, 7, 20.5f, 17, 20.5f, 18, 6.5f);
                    line(c, 10, 10.5f, 10.4f, 16.5f);
                    line(c, 14, 10.5f, 13.6f, 16.5f);
                    break;
                }
                case PLUS: {
                    line(c, 12, 5, 12, 19);
                    line(c, 5, 12, 19, 12);
                    break;
                }
                case FILE: {
                    path(c, 6, 3.5f, 14.5f, 3.5f, 18.5f, 7.5f, 18.5f, 20.5f,
                            6, 20.5f, 6, 3.5f);
                    path(c, 14.5f, 3.5f, 14.5f, 7.5f, 18.5f, 7.5f);
                    line(c, 9, 13, 15.5f, 13);
                    line(c, 9, 16.5f, 15.5f, 16.5f);
                    break;
                }
                case UP: {
                    path(c, 5, 14.5f, 12, 7.5f, 19, 14.5f);
                    break;
                }
                case BOOK: {
                    path(c, 5, 4, 10.5f, 3.2f, 12, 5, 12, 20.5f,
                            10.5f, 18.8f, 5, 20, 5, 4);
                    path(c, 19, 4, 13.5f, 3.2f, 12, 5, 12, 20.5f,
                            13.5f, 18.8f, 19, 20, 19, 4);
                    break;
                }
                default:
                    c.drawCircle(12, 12, 8, paint);
            }
            c.restore();
        }

        private void line(Canvas c, float x1, float y1, float x2, float y2) {
            c.drawLine(x1, y1, x2, y2, paint);
        }
        private void dot(Canvas c, float x, float y, float r) {
            Paint fill = new Paint(paint);
            fill.setStyle(Paint.Style.FILL);
            c.drawCircle(x, y, r, fill);
        }
        private void roundRect(Canvas c, float l, float t, float r, float b, float rad) {
            c.drawRoundRect(new RectF(l, t, r, b), rad, rad, paint);
        }
        private void path(Canvas c, float... pts) {
            Path p = new Path();
            p.moveTo(pts[0], pts[1]);
            for (int i = 2; i + 1 < pts.length; i += 2) p.lineTo(pts[i], pts[i + 1]);
            c.drawPath(p, paint);
        }
    }
}

package com.catur.overlay.chess;

/**
 * Geometri panah yang digambar aplikasi di atas papan, dan pembungkus Pix yang "membuka" panah itu:
 * piksel yang tertutup panah semi-transparan dihitung balik ke warna aslinya, sehingga papan tetap
 * terbaca penuh walau panah menimpa kotak asal/tujuan. Piksel di tepi panah dianggap tidak andal (-1).
 */
public final class ArrowOverlay implements Pix {
    /** Warna panah (0xRRGGBB) dan opasitasnya; harus sama dengan yang digambar ArrowView. */
    public static final int COLOR = 0x00C853;
    public static final int ALPHA255 = 190;
    private static final float ALPHA = ALPHA255 / 255f;
    private static final float MARGIN = 2.2f;

    /** Bentuk panah dalam koordinat layar. */
    public static final class Shape {
        public float x1, y1, x2, y2;          // pusat kotak asal dan tujuan
        public float lineW;                   // tebal garis
        public float ringR, ringW;            // cincin di sekitar kotak asal
        public float lx2, ly2;                // ujung garis (sebelum kepala panah)
        public float b1x, b1y, b2x, b2y;      // dua sudut belakang kepala panah (ujung depan = x2,y2)
    }

    public static Shape shape(BoardScanner.Grid g, boolean flipped, int fromSq, int toSq) {
        float cs = g.size / 8f;
        Shape s = new Shape();
        int fa = fromSq & 7, ra = fromSq >> 3, fb = toSq & 7, rb = toSq >> 3;
        s.x1 = g.left + ((flipped ? 7 - fa : fa) + 0.5f) * cs;
        s.y1 = g.top + ((flipped ? ra : 7 - ra) + 0.5f) * cs;
        s.x2 = g.left + ((flipped ? 7 - fb : fb) + 0.5f) * cs;
        s.y2 = g.top + ((flipped ? rb : 7 - rb) + 0.5f) * cs;
        s.lineW = cs * 0.10f;
        s.ringR = cs * 0.42f;
        s.ringW = cs * 0.06f;
        float dx = s.x2 - s.x1, dy = s.y2 - s.y1;
        float len = (float) Math.sqrt(dx * dx + dy * dy);
        if (len < 1f) { dx = 1; dy = 0; len = 1; }
        float ux = dx / len, uy = dy / len;
        float head = s.lineW * 3.2f;
        float half = head * 0.55f;
        s.lx2 = s.x2 - ux * head * 0.6f;
        s.ly2 = s.y2 - uy * head * 0.6f;
        float bx = s.x2 - ux * head, by = s.y2 - uy * head;
        s.b1x = bx - uy * half; s.b1y = by + ux * half;
        s.b2x = bx + uy * half; s.b2y = by - ux * half;
        return s;
    }

    private final Pix base;
    private final Shape s;
    private final float minX, maxX, minY, maxY;

    public ArrowOverlay(Pix base, BoardScanner.Grid g, boolean flipped, int fromSq, int toSq) {
        this.base = base;
        this.s = shape(g, flipped, fromSq, toSq);
        float pad = Math.max(s.ringR + s.ringW, s.lineW * 3.2f) + 4;
        minX = Math.min(s.x1, s.x2) - pad; maxX = Math.max(s.x1, s.x2) + pad;
        minY = Math.min(s.y1, s.y2) - pad; maxY = Math.max(s.y1, s.y2) + pad;
    }

    public int width() { return base.width(); }
    public int height() { return base.height(); }

    private static float segDist(float px, float py, float ax, float ay, float bx, float by) {
        float vx = bx - ax, vy = by - ay;
        float wx = px - ax, wy = py - ay;
        float l2 = vx * vx + vy * vy;
        float t = l2 <= 0 ? 0 : Math.max(0, Math.min(1, (wx * vx + wy * vy) / l2));
        float cx = ax + t * vx, cy = ay + t * vy;
        return (float) Math.hypot(px - cx, py - cy);
    }

    private static float cross(float ax, float ay, float bx, float by, float px, float py) {
        return (bx - ax) * (py - ay) - (by - ay) * (px - ax);
    }

    /** Jarak bertanda ke segitiga kepala panah (negatif di dalam). */
    private float headDist(float px, float py) {
        float d1 = segDist(px, py, s.x2, s.y2, s.b1x, s.b1y);
        float d2 = segDist(px, py, s.b1x, s.b1y, s.b2x, s.b2y);
        float d3 = segDist(px, py, s.b2x, s.b2y, s.x2, s.y2);
        float d = Math.min(d1, Math.min(d2, d3));
        float c1 = cross(s.x2, s.y2, s.b1x, s.b1y, px, py);
        float c2 = cross(s.b1x, s.b1y, s.b2x, s.b2y, px, py);
        float c3 = cross(s.b2x, s.b2y, s.x2, s.y2, px, py);
        boolean inside = (c1 >= 0 && c2 >= 0 && c3 >= 0) || (c1 <= 0 && c2 <= 0 && c3 <= 0);
        return inside ? -d : d;
    }

    public int rgb(int x, int y) {
        int c = base.rgb(x, y);
        if (x < minX || x > maxX || y < minY || y > maxY) return c;
        float px = x + 0.5f, py = y + 0.5f;
        float[] d = new float[3];
        d[0] = (float) Math.abs(Math.hypot(px - s.x1, py - s.y1) - s.ringR) - s.ringW / 2f;
        d[1] = segDist(px, py, s.x1, s.y1, s.lx2, s.ly2) - s.lineW / 2f;
        d[2] = headDist(px, py);
        int inside = 0;
        for (float v : d) {
            if (v < -MARGIN) inside++;
            else if (v < MARGIN) return -1;           // tepi panah: tidak andal
        }
        if (inside == 0) return c;
        if (inside > 1) return -1;                    // dua bentuk bertumpuk
        int r = (int) Math.round(((((c >> 16) & 255) - ALPHA * ((COLOR >> 16) & 255)) / (1 - ALPHA)));
        int g = (int) Math.round(((((c >> 8) & 255) - ALPHA * ((COLOR >> 8) & 255)) / (1 - ALPHA)));
        int b = (int) Math.round((((c & 255) - ALPHA * (COLOR & 255)) / (1 - ALPHA)));
        return (clamp(r) << 16) | (clamp(g) << 8) | clamp(b);
    }

    private static int clamp(int v) { return v < 0 ? 0 : (v > 255 ? 255 : v); }
}

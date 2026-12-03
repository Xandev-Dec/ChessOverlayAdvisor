package com.catur.overlay.chess;

import java.util.Arrays;

/**
 * Menemukan papan catur di tangkapan layar secara otomatis dan membaca isi tiap kotak
 * (kosong / bidak terang / bidak gelap) tanpa kalibrasi manual.
 */
public final class BoardScanner {
    private BoardScanner() {}

    public static final int MASK = 32;                  // resolusi siluet per kotak
    public static final double MIN_SCORE = 6.0;         // skor minimal pola papan catur
    static final int T_DIFF = 36;                       // selisih warna (jumlah |R|+|G|+|B|) dari latar kotak

    public static final class Grid {
        public final float left, top, size;
        public final double score;

        public Grid(float left, float top, float size, double score) {
            this.left = left;
            this.top = top;
            this.size = size;
            this.score = score;
        }

        public float cell() { return size / 8f; }
    }

    public static final class Observation {
        /** Indeks sel = baris*8 + kolom (baris 0 = paling atas di layar). 0 kosong, 1 terang, -1 gelap, 2 tidak diketahui. */
        public final int[] state = new int[64];
        public final boolean[] mask = new boolean[64 * MASK * MASK];
        public final int[] lum = new int[64];
        /** false bila 64 kotak tidak berpola dua warna papan catur (mis. layar beranda, foto). */
        public boolean plausible = true;
        /** Warna kotak terang dan gelap (median), untuk mengenali tema papan. */
        public int bgLight, bgDark;
    }

    private static final class ArrayPix implements Pix {
        final int[] a;
        final int w, h;
        ArrayPix(int[] a, int w, int h) { this.a = a; this.w = w; this.h = h; }
        public int width() { return w; }
        public int height() { return h; }
        public int rgb(int x, int y) { return a[y * w + x]; }
    }

    private static int r(int c) { return (c >> 16) & 255; }
    private static int g(int c) { return (c >> 8) & 255; }
    private static int b(int c) { return c & 255; }
    private static int dist(int a, int c) { return Math.abs(r(a) - r(c)) + Math.abs(g(a) - g(c)) + Math.abs(b(a) - b(c)); }
    private static int lum(int c) { return (299 * r(c) + 587 * g(c) + 114 * b(c)) / 1000; }

    // ------------------------------------------------------------ pola papan

    /** Seberapa kuat area persegi ini berpola papan catur (dua warna bergantian, rapi per warna). */
    public static double checkerScore(Pix p, float left, float top, float size) {
        if (left < -3 || top < -3 || left + size > p.width() + 3 || top + size > p.height() + 3) return 0;
        float cs = size / 8f;
        final float[] ins = {0.16f, 0.84f};
        long[] sum = new long[6];
        int[] n = new int[2];
        int[] rgbs = new int[64 * 4];
        int k = 0;
        for (int r = 0; r < 8; r++) {
            for (int c = 0; c < 8; c++) {
                int cls = (r + c) & 1;
                for (float iy : ins) {
                    for (float ix : ins) {
                        int rgb = p.rgb(clamp((int) (left + (c + ix) * cs), p.width() - 1), clamp((int) (top + (r + iy) * cs), p.height() - 1));
                        rgbs[k++] = rgb;
                        sum[cls * 3] += r(rgb);
                        sum[cls * 3 + 1] += g(rgb);
                        sum[cls * 3 + 2] += b(rgb);
                        n[cls]++;
                    }
                }
            }
        }
        double[] m = new double[6];
        for (int i = 0; i < 6; i++) m[i] = sum[i] / (double) n[i / 3];
        double contrast = Math.abs(m[0] - m[3]) + Math.abs(m[1] - m[4]) + Math.abs(m[2] - m[5]);
        if (contrast < 24) return 0;
        double dev = 0;
        k = 0;
        for (int r = 0; r < 8; r++) {
            for (int c = 0; c < 8; c++) {
                int cls = (r + c) & 1;
                for (int j = 0; j < 4; j++) {
                    int rgb = rgbs[k++];
                    double d = Math.abs(r(rgb) - m[cls * 3]) + Math.abs(g(rgb) - m[cls * 3 + 1]) + Math.abs(b(rgb) - m[cls * 3 + 2]);
                    dev += Math.min(60, d);
                }
            }
        }
        return contrast / (dev / 256.0 + 3.0);
    }

    /** Penyaring cepat: blok 2x2 kotak di dua sudut harus berpola papan catur. */
    private static boolean quickPass(Pix p, int x, int y, int s) {
        float cs = s / 8f;
        for (int blk = 0; blk < 2; blk++) {
            int r0 = blk == 0 ? 0 : 6;
            int c0 = blk == 0 ? 0 : 6;
            int[] v = new int[4];
            int k = 0;
            for (int dr = 0; dr < 2; dr++) {
                for (int dc = 0; dc < 2; dc++) {
                    v[k++] = p.rgb((int) (x + (c0 + dc + 0.16f) * cs), (int) (y + (r0 + dr + 0.16f) * cs));
                }
            }
            int contrast = dist(v[0], v[1]);
            if (contrast < 24) return false;
            if (dist(v[0], v[3]) > contrast / 2 || dist(v[1], v[2]) > contrast / 2) return false;
            if (dist(v[0], v[2]) < contrast / 2) return false;    // kolom/baris sejenis tidak boleh sama
        }
        return true;
    }

    /** Cari papan di seluruh layar. Mengembalikan null bila tidak ada papan. */
    public static Grid find(Pix p) {
        int W = p.width(), H = p.height();
        int f = Math.max(1, Math.round(Math.min(W, H) / 270f));
        int sw = W / f, sh = H / f;
        int[] small = new int[sw * sh];
        for (int y = 0; y < sh; y++) {
            for (int x = 0; x < sw; x++) {
                small[y * sw + x] = p.rgb(Math.min(W - 1, x * f + f / 2), Math.min(H - 1, y * f + f / 2));
            }
        }
        Pix sp = new ArrayPix(small, sw, sh);
        int minDim = Math.min(sw, sh);
        int minS = (int) (minDim * 0.4);
        double best = 0;
        int bx = 0, by = 0, bs = 0;
        for (int s = minS; s <= minDim - 2; s += 3) {
            for (int y = 0; y + s < sh - 1; y += 3) {
                for (int x = 0; x + s < sw - 1; x += 3) {
                    if (!quickPass(sp, x, y, s)) continue;
                    double sc = checkerScore(sp, x, y, s);
                    if (sc > best) { best = sc; bx = x; by = y; bs = s; }
                }
            }
        }
        if (best < MIN_SCORE * 0.5) return null;
        // perhalus di resolusi penuh: pola papan dulu, lalu ketajaman garis antar-kotak
        float l0 = bx * f, t0 = by * f, s0 = bs * f;
        Grid g1 = search(p, l0, t0, s0, 2 * f, 2, 2 * f);
        if (g1.score < MIN_SCORE) return null;
        Grid g2 = refineLines(p, g1);
        g2 = refineLines(p, g2);
        double sc = checkerScore(p, g2.left, g2.top, g2.size);
        return sc >= MIN_SCORE ? new Grid(g2.left, g2.top, g2.size, sc) : null;
    }

    /**
     * Ukur posisi 7 garis pemisah kolom dan 7 garis pemisah baris dari profil tepi, lalu cocokkan
     * garis lurus (posisi kiri/atas dan ukuran kotak) dengan regresi. Presisi sekitar 1 piksel.
     */
    static Grid refineLines(Pix p, Grid g) {
        float cs0 = g.size / 8f;
        double[] fx = fitLines(p, g.left, g.top, g.size, cs0, true);
        double[] fy = fitLines(p, g.left, g.top, g.size, cs0, false);
        if (fx == null || fy == null) return g;
        double cs = (fx[1] + fy[1]) / 2.0;
        return new Grid((float) fx[0], (float) fy[0], (float) (cs * 8.0), g.score);
    }

    /** Mengembalikan {posisi garis ke-0, jarak antar garis} untuk satu sumbu. */
    private static double[] fitLines(Pix p, float left, float top, float size, float cs, boolean vertical) {
        final int samples = 48;
        double sx = 0, sy = 0, sxx = 0, sxy = 0;
        int n = 0;
        int W = p.width() - 2, H = p.height() - 2;
        for (int k = 1; k < 8; k++) {
            float expect = (vertical ? left : top) + k * cs;
            int lo = (int) (expect - 0.3f * cs), hi = (int) (expect + 0.3f * cs);
            double[] prof = new double[hi - lo + 1];
            for (int pos = lo; pos <= hi; pos++) {
                if (pos < 1) continue;
                double sum = 0;
                for (int j = 0; j < samples; j++) {
                    float along = (vertical ? top : left) + (0.02f + 0.96f * (j + 0.5f) / samples) * size;
                    int x = vertical ? pos : (int) along, y = vertical ? (int) along : pos;
                    if (x < 1 || y < 1 || x > W || y > H) continue;
                    int a = vertical ? p.rgb(x - 1, y) : p.rgb(x, y - 1);
                    int c = vertical ? p.rgb(x + 1, y) : p.rgb(x, y + 1);
                    sum += Math.min(150, dist(a, c));
                }
                prof[pos - lo] = sum;
            }
            int pk = 0;
            for (int i = 1; i < prof.length; i++) if (prof[i] > prof[pk]) pk = i;
            double wsum = 0, psum = 0;
            for (int i = Math.max(0, pk - 2); i <= Math.min(prof.length - 1, pk + 2); i++) {
                wsum += prof[i];
                psum += prof[i] * i;
            }
            if (wsum <= 0) return null;
            double boundary = lo + psum / wsum + 0.5;
            sx += k; sy += boundary; sxx += (double) k * k; sxy += k * boundary;
            n++;
        }
        if (n < 5) return null;
        double slope = (n * sxy - sx * sy) / (n * sxx - sx * sx);
        double icpt = (sy - slope * sx) / n;
        return new double[]{icpt, slope};
    }

    private static Grid search(Pix p, float l0, float t0, float s0, int rangeXY, int step, int rangeS) {
        double best = -1;
        float bl = l0, bt = t0, bsz = s0;
        for (int ds = -rangeS; ds <= rangeS; ds += step) {
            for (int dy = -rangeXY; dy <= rangeXY; dy += step) {
                for (int dx = -rangeXY; dx <= rangeXY; dx += step) {
                    double sc = checkerScore(p, l0 + dx, t0 + dy, s0 + ds);
                    if (sc > best) { best = sc; bl = l0 + dx; bt = t0 + dy; bsz = s0 + ds; }
                }
            }
        }
        return new Grid(bl, bt, bsz, best);
    }

    /** Periksa papan yang sudah diketahui masih ada; bila bergeser sedikit, perbaiki. */
    public static Grid recheck(Pix p, Grid g) {
        if (g == null) return null;
        double sc = checkerScore(p, g.left, g.top, g.size);
        if (sc >= MIN_SCORE) return new Grid(g.left, g.top, g.size, sc);
        Grid n = search(p, g.left, g.top, g.size, 6, 2, 6);
        return n.score >= MIN_SCORE ? n : null;
    }

    // --------------------------------------------------------------- isi kotak

    private static int median(int[] v, int n) {
        int[] c = Arrays.copyOf(v, n);
        Arrays.sort(c);
        return c[n / 2];
    }

    private static final float[][] RING = {
            {0.12f, 0.12f}, {0.5f, 0.12f}, {0.88f, 0.12f}, {0.12f, 0.5f},
            {0.88f, 0.5f}, {0.12f, 0.88f}, {0.5f, 0.88f}, {0.88f, 0.88f}};

    /**
     * Baca 64 kotak. Kotak yang ditandai unknown (mis. tertimpa panah kita sendiri) diberi status 2.
     */
    public static Observation read(Pix p, Grid g, boolean[] unknown) {
        Observation o = new Observation();
        float cs = g.size / 8f;
        boolean[] occ = new boolean[64];
        int[] rr = new int[8], gg = new int[8], bb = new int[8];
        int[] lums = new int[100];
        int[] bgc = new int[64];
        boolean[] hasBg = new boolean[64];
        int W = p.width() - 1, H = p.height() - 1;
        for (int row = 0; row < 8; row++) {
            for (int col = 0; col < 8; col++) {
                int cell = row * 8 + col;
                if (unknown != null && unknown[cell]) { o.state[cell] = 2; continue; }
                float x0 = g.left + col * cs, y0 = g.top + row * cs;
                int nr = 0;
                for (int i = 0; i < 8; i++) {
                    int rgb = p.rgb(clamp((int) (x0 + RING[i][0] * cs), W), clamp((int) (y0 + RING[i][1] * cs), H));
                    if (rgb < 0) continue;
                    rr[nr] = r(rgb); gg[nr] = g(rgb); bb[nr] = b(rgb);
                    nr++;
                }
                if (nr < 4) { o.state[cell] = 2; continue; }
                int bg = (median(rr, nr) << 16) | (median(gg, nr) << 8) | median(bb, nr);
                bgc[cell] = bg;
                hasBg[cell] = true;
                int fg = 0, nl = 0, valid = 0;
                // area tengah, menghindari sudut tempat koordinat (huruf/angka) biasa ditulis
                for (int j = 0; j < 10; j++) {
                    for (int i = 0; i < 10; i++) {
                        int rgb = p.rgb(clamp((int) (x0 + (0.2f + 0.58f * (i + 0.5f) / 10f) * cs), W),
                                clamp((int) (y0 + (0.15f + 0.7f * (j + 0.5f) / 10f) * cs), H));
                        if (rgb < 0) continue;
                        valid++;
                        if (dist(rgb, bg) > T_DIFF) { fg++; lums[nl++] = lum(rgb); }
                    }
                }
                if (valid < 45) { o.state[cell] = 2; continue; }      // terlalu banyak piksel tidak andal
                if (fg * 100 < 7 * valid) continue;                    // kosong
                occ[cell] = true;
                int bright = 0;               // proporsi piksel terang di dalam bidak (0..100): bidak putih punya badan terang
                for (int i = 0; i < nl; i++) if (lums[i] >= 150) bright++;
                o.lum[cell] = bright * 100 / nl;
                boolean[] m = new boolean[MASK * MASK];
                for (int j = 0; j < MASK; j++) {
                    for (int i = 0; i < MASK; i++) {
                        int rgb = p.rgb(clamp((int) (x0 + (i + 0.5f) / MASK * cs), W), clamp((int) (y0 + (j + 0.5f) / MASK * cs), H));
                        m[j * MASK + i] = rgb >= 0 && dist(rgb, bg) > T_DIFF;
                    }
                }
                fillHoles(m);
                System.arraycopy(m, 0, o.mask, cell * MASK * MASK, MASK * MASK);
            }
        }
        // pemeriksaan kewajaran: kotak terang seragam, kotak gelap seragam, dan keduanya jelas berbeda
        {
            int[] cr = new int[64], cg = new int[64], cb = new int[64];
            int[] med = new int[2];
            int total = 0;
            boolean enough = true;
            for (int par = 0; par < 2; par++) {
                int n = 0;
                for (int cell = 0; cell < 64; cell++) {
                    if (!hasBg[cell] || ((cell / 8 + cell % 8) & 1) != par) continue;
                    cr[n] = r(bgc[cell]); cg[n] = g(bgc[cell]); cb[n] = b(bgc[cell]);
                    n++;
                }
                if (n < 20) { enough = false; break; }
                med[par] = (median(cr, n) << 16) | (median(cg, n) << 8) | median(cb, n);
            }
            if (enough) {
                boolean a = lum(med[0]) >= lum(med[1]);
                o.bgLight = a ? med[0] : med[1];
                o.bgDark = a ? med[1] : med[0];
            }
            if (!enough) {
                o.plausible = false;
            } else {
                int fit = 0;
                for (int cell = 0; cell < 64; cell++) {
                    if (!hasBg[cell]) continue;
                    total++;
                    if (dist(bgc[cell], med[(cell / 8 + cell % 8) & 1]) <= 90) fit++;
                }
                o.plausible = total >= 48 && fit * 100 >= 78 * total && dist(med[0], med[1]) >= 45;
            }
        }
        // ambang putih/hitam (Otsu) dari proporsi piksel terang pada bidak
        int[] hist = new int[256];
        int cnt = 0, lo = 255, hi = 0;
        for (int c = 0; c < 64; c++) {
            if (!occ[c]) continue;
            hist[o.lum[c]]++;
            cnt++;
            lo = Math.min(lo, o.lum[c]);
            hi = Math.max(hi, o.lum[c]);
        }
        int thr = 20;
        if (cnt >= 2 && hi - lo >= 20) {
            double sumAll = 0;
            for (int i = 0; i < 256; i++) sumAll += i * (double) hist[i];
            double wB = 0, sumB = 0, bestVar = -1;
            for (int t = 0; t < 256; t++) {
                wB += hist[t];
                if (wB == 0) continue;
                double wF = cnt - wB;
                if (wF == 0) break;
                sumB += t * (double) hist[t];
                double mB = sumB / wB, mF = (sumAll - sumB) / wF;
                double v = wB * wF * (mB - mF) * (mB - mF);
                if (v > bestVar) { bestVar = v; thr = t + 1; }
            }
        }
        thr = Math.max(8, Math.min(25, thr));
        for (int c = 0; c < 64; c++) {
            if (o.state[c] == 2) continue;
            o.state[c] = !occ[c] ? 0 : (o.lum[c] >= thr ? 1 : -1);
        }
        return o;
    }

    private static int clamp(int v, int max) { return v < 0 ? 0 : (v > max ? max : v); }

    /** Isi lubang tertutup di siluet (mis. badan bidak putih di kotak terang yang hanya terdeteksi garis tepinya). */
    static void fillHoles(boolean[] m) {
        int n = MASK;
        boolean[] reach = new boolean[n * n];
        int[] stack = new int[n * n];
        int sp = 0;
        for (int i = 0; i < n; i++) {
            int[] edge = {i, (n - 1) * n + i, i * n, i * n + n - 1};
            for (int e : edge) {
                if (!m[e] && !reach[e]) { reach[e] = true; stack[sp++] = e; }
            }
        }
        while (sp > 0) {
            int c = stack[--sp];
            int x = c % n, y = c / n;
            if (x > 0) { int q = c - 1; if (!m[q] && !reach[q]) { reach[q] = true; stack[sp++] = q; } }
            if (x < n - 1) { int q = c + 1; if (!m[q] && !reach[q]) { reach[q] = true; stack[sp++] = q; } }
            if (y > 0) { int q = c - n; if (!m[q] && !reach[q]) { reach[q] = true; stack[sp++] = q; } }
            if (y < n - 1) { int q = c + n; if (!m[q] && !reach[q]) { reach[q] = true; stack[sp++] = q; } }
        }
        for (int i = 0; i < n * n; i++) if (!m[i] && !reach[i]) m[i] = true;
    }
}

package com.catur.overlay.chess;

import java.util.ArrayList;
import java.util.List;

/**
 * Mengenali jenis bidak dari siluetnya (16x16). Contoh siluet dipelajari dari papan asli
 * (mis. saat posisi awal terlihat, atau saat posisi diketahui dari pelacakan langkah), dengan siluet
 * huruf catur bawaan sebagai cadangan.
 */
public final class PieceClassifier {
    private static final int M = BoardScanner.MASK;
    private static final int MAX_PER_KEY = 8;

    private final List<boolean[]>[] learned;
    private final boolean[][] glyphs = new boolean[7][];

    @SuppressWarnings("unchecked")
    public PieceClassifier() {
        learned = new List[12];
        for (int i = 0; i < 12; i++) learned[i] = new ArrayList<>();
    }

    private static int key(int type, int color) { return (type - 1) + (color > 0 ? 0 : 6); }

    public void setGlyph(int type, boolean[] mask) { glyphs[type] = mask.clone(); }

    public boolean hasGlyphs() {
        for (int t = 1; t <= 6; t++) if (glyphs[t] == null) return false;
        return true;
    }

    public boolean hasLearned() {
        for (int i = 0; i < 12; i++) if (learned[i].isEmpty()) return false;
        return true;
    }

    public boolean ready() { return hasLearned() || hasGlyphs(); }

    public int learnedCount() {
        int n = 0;
        for (List<boolean[]> l : learned) n += l.size();
        return n;
    }

    public void clearLearned() { for (List<boolean[]> l : learned) l.clear(); }

    /** Simpan siluet bidak yang jenisnya sudah pasti. */
    public void learn(int type, int color, boolean[] mask) {
        int area = 0;
        for (boolean b : mask) if (b) area++;
        if (area < 10) return;
        List<boolean[]> l = learned[key(type, color)];
        for (boolean[] t : l) if (sim(t, mask) > 0.985) return;
        if (l.size() >= MAX_PER_KEY) l.remove(0);
        l.add(mask.clone());
    }

    /** Kemiripan siluet dengan tiap jenis (indeks 1..6), untuk bidak berwarna color. */
    public double[] scores(boolean[] mask, int color) {
        double[] s = new double[7];
        for (int t = 1; t <= 6; t++) {
            double best = 0;
            for (boolean[] tpl : learned[key(t, color)]) best = Math.max(best, sim(tpl, mask));
            if (glyphs[t] != null) best = Math.max(best, 0.85 * sim(glyphs[t], mask));
            s[t] = best;
        }
        return s;
    }

    private static boolean near(boolean[] m, int x, int y) {
        for (int dy = -1; dy <= 1; dy++) {
            int yy = y + dy;
            if (yy < 0 || yy >= M) continue;
            for (int dx = -1; dx <= 1; dx++) {
                int xx = x + dx;
                if (xx < 0 || xx >= M) continue;
                if (m[yy * M + xx]) return true;
            }
        }
        return false;
    }

    /** Kemiripan siluet yang toleran pergeseran 1 sel (mirip koefisien Dice). */
    static double sim(boolean[] a, boolean[] b) {
        int na = 0, nb = 0, ma = 0, mb = 0;
        for (int y = 0; y < M; y++) {
            for (int x = 0; x < M; x++) {
                int i = y * M + x;
                if (a[i]) { na++; if (near(b, x, y)) ma++; }
                if (b[i]) { nb++; if (near(a, x, y)) mb++; }
            }
        }
        if (na + nb == 0) return 0;
        return (ma + mb) / (double) (na + nb);
    }
}

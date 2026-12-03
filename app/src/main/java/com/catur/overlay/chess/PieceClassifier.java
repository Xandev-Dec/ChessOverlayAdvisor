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

    public boolean ready() { return hasLearned(); }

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
        if (area < 40) return;
        List<boolean[]> l = learned[key(type, color)];
        for (boolean[] t : l) if (sim(t, mask) > 0.93) return;
        if (l.size() >= MAX_PER_KEY) l.remove(0);
        l.add(mask.clone());
    }

    /** Simpan bentuk yang sudah dipelajari sebagai teks: satu baris per contoh "kunci:heks". */
    public String serialize() {
        StringBuilder sb = new StringBuilder();
        for (int k = 0; k < 12; k++) {
            for (boolean[] m : learned[k]) {
                sb.append(k).append(':');
                for (int i = 0; i < m.length; i += 4) {
                    int v = (m[i] ? 8 : 0) | (m[i + 1] ? 4 : 0) | (m[i + 2] ? 2 : 0) | (m[i + 3] ? 1 : 0);
                    sb.append(Character.forDigit(v, 16));
                }
                sb.append('\n');
            }
        }
        return sb.toString();
    }

    public void deserialize(String text) {
        clearLearned();
        for (String line : text.split("\n")) {
            int c = line.indexOf(':');
            if (c < 1) continue;
            try {
                int k = Integer.parseInt(line.substring(0, c));
                String h = line.substring(c + 1).trim();
                if (k < 0 || k >= 12 || h.length() != M * M / 4) continue;
                boolean[] m = new boolean[M * M];
                for (int i = 0; i < h.length(); i++) {
                    int v = Character.digit(h.charAt(i), 16);
                    if (v < 0) { m = null; break; }
                    m[i * 4] = (v & 8) != 0; m[i * 4 + 1] = (v & 4) != 0; m[i * 4 + 2] = (v & 2) != 0; m[i * 4 + 3] = (v & 1) != 0;
                }
                if (m != null) learned[k].add(m);
            } catch (NumberFormatException e) {
                // abaikan baris rusak
            }
        }
    }

    /** Kemiripan siluet dengan tiap jenis (indeks 1..6), untuk bidak berwarna color. */
    public double[] scores(boolean[] mask, int color) {
        double[] s = new double[7];
        for (int t = 1; t <= 6; t++) {
            double best = 0;
            for (boolean[] tpl : learned[key(t, color)]) best = Math.max(best, sim(tpl, mask));
            s[t] = best;
        }
        return s;
    }

    /** Kemiripan siluet: IoU terbaik pada pergeseran hingga 1 piksel (siluet 32x32). */
    static double sim(boolean[] a, boolean[] b) {
        double best = 0;
        for (int dy = -1; dy <= 1; dy++) {
            for (int dx = -1; dx <= 1; dx++) {
                int inter = 0, uni = 0;
                for (int y = 0; y < M; y++) {
                    int yy = y + dy;
                    for (int x = 0; x < M; x++) {
                        int xx = x + dx;
                        boolean va = a[y * M + x];
                        boolean vb = xx >= 0 && xx < M && yy >= 0 && yy < M && b[yy * M + xx];
                        if (va && vb) inter++;
                        if (va || vb) uni++;
                    }
                }
                if (uni > 0) best = Math.max(best, inter / (double) uni);
            }
        }
        return best;
    }
}

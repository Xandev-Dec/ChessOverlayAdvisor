package com.catur.overlay.chess;

import java.util.ArrayList;
import java.util.List;

/**
 * Mengikuti partai dari hasil pembacaan layar: mengenali posisi awal, lalu mencocokkan setiap
 * perubahan papan dengan langkah legal (1 atau 2 langkah sekaligus). Bila partai sudah berjalan,
 * posisi dibaca dari siluet bidak.
 */
public final class Tracker {
    public static final int WAIT = 0, NOCHANGE = 1, STARTED = 2, MOVED = 3, SYNCED = 4, LOST = 5;

    public Game game;
    /** true bila sisi hitam berada di bawah layar. */
    public boolean flipped;
    /** true bila giliran jalan hanya ditebak (partai dibaca di tengah permainan). */
    public boolean sideUncertain;
    /** true bila posisi ditebak dari bentuk bidak (partai dibuka di tengah): jenis bidak belum pasti. */
    public boolean approximate;
    public final PieceClassifier classifier = new PieceClassifier();

    private BoardScanner.Observation prev;
    private int unmatched;
    private int calmCount;

    public void reset() {
        game = null;
        flipped = false;
        sideUncertain = false;
        approximate = false;
        prev = null;
        unmatched = 0;
        calmCount = 0;
    }

    /**
     * Pakai posisi yang sudah dikoreksi pengguna sebagai posisi sebenarnya: jenis bidak pasti,
     * dan bentuk bidak di layar dipelajari untuk pembacaan berikutnya.
     */
    public boolean adopt(String fen, boolean flip) {
        try {
            Position p = Position.fromFen(fen);
            game = new Game(fen);
            flipped = flip;
            sideUncertain = false;
            approximate = false;
            unmatched = 0;
            if (prev != null) learnFrom(prev, p);
            return true;
        } catch (RuntimeException e) {
            return false;
        }
    }

    /** Giliran sisi yang berada di bawah layar (pengguna). */
    public boolean myTurn() {
        return game != null && ((game.current().side == 1) != flipped);
    }

    // ------------------------------------------------------------ pemetaan

    public int cellToSquare(int cell) {
        int r = cell / 8, c = cell % 8;
        int file = flipped ? 7 - c : c;
        int rank = flipped ? r : 7 - r;
        return rank * 8 + file;
    }

    public int squareToCell(int sq) {
        int file = sq & 7, rank = sq >> 3;
        int c = flipped ? 7 - file : file;
        int r = flipped ? rank : 7 - rank;
        return r * 8 + c;
    }

    /** Sel yang tertimpa panah dari kotak 'from' ke kotak 'to' (dianggap tidak diketahui saat membaca). */
    public boolean[] arrowCells(int fromSq, int toSq) {
        boolean[] u = new boolean[64];
        int a = squareToCell(fromSq), b = squareToCell(toSq);
        double x1 = a % 8 + 0.5, y1 = a / 8 + 0.5, x2 = b % 8 + 0.5, y2 = b / 8 + 0.5;
        for (int i = 0; i <= 48; i++) {
            double t = i / 48.0;
            double x = x1 + (x2 - x1) * t, y = y1 + (y2 - y1) * t;
            for (int dy = -1; dy <= 1; dy++) {
                for (int dx = -1; dx <= 1; dx++) {
                    double xx = x + dx * 0.14, yy = y + dy * 0.14;
                    int c = (int) Math.floor(xx), r = (int) Math.floor(yy);
                    if (c >= 0 && c < 8 && r >= 0 && r < 8) u[r * 8 + c] = true;
                }
            }
        }
        return u;
    }

    private int[] bySquare(BoardScanner.Observation o) {
        int[] e = new int[64];
        for (int cell = 0; cell < 64; cell++) e[cellToSquare(cell)] = o.state[cell];
        return e;
    }

    private static int stateOf(int piece) { return piece == 0 ? 0 : (piece > 0 ? 1 : -1); }

    private static int mismatches(Position p, int[] exp) {
        int n = 0;
        for (int sq = 0; sq < 64; sq++) {
            if (exp[sq] == 2) continue;
            if (stateOf(p.b[sq]) != exp[sq]) n++;
        }
        return n;
    }

    private static String pattern(Position p) {
        StringBuilder sb = new StringBuilder(64);
        for (int sq = 0; sq < 64; sq++) sb.append((char) ('1' + stateOf(p.b[sq])));
        return sb.toString();
    }

    private static boolean sameObservation(BoardScanner.Observation a, BoardScanner.Observation b) {
        for (int i = 0; i < 64; i++) {
            if (a.state[i] == 2 || b.state[i] == 2) continue;
            if (a.state[i] != b.state[i]) return false;
        }
        return true;
    }

    // -------------------------------------------------------------- pembaruan

    public int update(BoardScanner.Observation o) {
        if (!o.plausible) { prev = null; return WAIT; }
        boolean stable = prev != null && sameObservation(prev, o);
        prev = o;
        if (!stable) return WAIT;
        if (game == null) {
            int r = tryStart(o);
            if (r != LOST) return r;
            return bootstrapMid(o);
        }
        int[] exp = bySquare(o);
        Position cur = game.current();
        int m0 = mismatches(cur, exp);
        if (m0 <= 1) {
            unmatched = 0;
            if (m0 == 0 && (++calmCount % 6) == 1) learnFrom(o, cur);
            return NOCHANGE;
        }
        List<Integer> seq = findMoves(cur, exp, m0);
        if (seq == null && sideUncertain) {
            Position f = cur.copy();
            f.side = -f.side;
            f.ep = -1;
            int mf = mismatches(f, exp);
            if (mf > 1) {
                seq = findMoves(f, exp, mf);
                if (seq != null) game = new Game(f.toFen());
            }
        }
        if (seq != null) {
            for (int m : seq) game.play(m);
            sideUncertain = false;
            unmatched = 0;
            return MOVED;
        }
        int st = tryStart(o);
        if (st == STARTED) return STARTED;
        unmatched++;
        if (unmatched >= 3) {
            int r = bootstrapMid(o);
            if (r == SYNCED) { unmatched = 0; return SYNCED; }
        }
        return LOST;
    }

    private List<Integer> findMoves(Position cur, int[] exp, int m0) {
        // satu langkah
        int best = 2;
        List<Integer> bestSeq = null;
        boolean ambiguous = false;
        String bestPattern = null;
        for (int m : cur.legal()) {
            Position q = cur.play(m);
            int mm = mismatches(q, exp);
            if (mm > 1 || mm + 2 > m0) continue;
            String pat = pattern(q);
            if (mm < best) {
                best = mm; bestSeq = new ArrayList<>(); bestSeq.add(m); bestPattern = pat; ambiguous = false;
            } else if (mm == best && !pat.equals(bestPattern)) {
                ambiguous = true;
            } else if (mm == best && bestSeq != null && bestSeq.size() == 1 && preferQueen(bestSeq.get(0), m)) {
                bestSeq.set(0, m);
            }
        }
        if (bestSeq != null) return ambiguous ? null : bestSeq;
        // dua langkah (mis. langkah kita dan balasan lawan terjadi sebelum pembacaan stabil)
        best = 2;
        ambiguous = false;
        bestPattern = null;
        for (int m1 : cur.legal()) {
            Position q1 = cur.play(m1);
            for (int m2 : q1.legal()) {
                Position q2 = q1.play(m2);
                int mm = mismatches(q2, exp);
                if (mm > 1 || mm + 2 > m0) continue;
                String pat = pattern(q2);
                if (mm < best) {
                    best = mm; bestSeq = new ArrayList<>(); bestSeq.add(m1); bestSeq.add(m2); bestPattern = pat; ambiguous = false;
                } else if (mm == best && !pat.equals(bestPattern)) {
                    ambiguous = true;
                }
            }
        }
        return (bestSeq != null && !ambiguous) ? bestSeq : null;
    }

    /** Promosi yang tampak sama di layar: utamakan ratu (paling umum). */
    private static boolean preferQueen(int cur, int cand) {
        return Move.from(cur) == Move.from(cand) && Move.to(cur) == Move.to(cand)
                && Move.promo(cand) == Position.Q && Move.promo(cur) != Position.Q;
    }

    // ------------------------------------------------------------- posisi awal

    private int tryStart(BoardScanner.Observation o) {
        int bad = 0;
        int topColor = 0, botColor = 0;
        for (int cell = 0; cell < 64; cell++) {
            int s = o.state[cell];
            if (s == 2) continue;
            int r = cell / 8;
            if (r >= 2 && r <= 5) {
                if (s != 0) bad++;
            } else if (s == 0) {
                bad++;
            } else if (r <= 1) {
                topColor += s;
            } else {
                botColor += s;
            }
        }
        if (bad > 1) return LOST;
        if (botColor == 0 || topColor == 0 || (botColor > 0) == (topColor > 0)) return LOST;
        // semua bidak di dua baris harus sewarna (toleransi 1 salah baca)
        if (Math.abs(botColor) < 14 && !hasUnknown(o)) return LOST;
        boolean whiteBottom = botColor > 0;
        game = new Game();
        flipped = !whiteBottom;
        sideUncertain = false;
        approximate = false;
        unmatched = 0;
        learnFrom(o, game.current());
        return STARTED;
    }

    private static boolean hasUnknown(BoardScanner.Observation o) {
        for (int s : o.state) if (s == 2) return true;
        return false;
    }

    private void learnFrom(BoardScanner.Observation o, Position pos) {
        for (int cell = 0; cell < 64; cell++) {
            if (o.state[cell] == 0 || o.state[cell] == 2) continue;
            int piece = pos.b[cellToSquare(cell)];
            if (piece == 0 || stateOf(piece) != o.state[cell]) continue;
            boolean[] m = new boolean[BoardScanner.MASK * BoardScanner.MASK];
            System.arraycopy(o.mask, cell * m.length, m, 0, m.length);
            classifier.learn(Math.abs(piece), piece > 0 ? 1 : -1, m);
        }
    }

    /** Ciri siluet: {tinggi, luas, lebar atas/lebar maks, asimetri kiri-kanan, lebar maks}. */
    public static double[] shapeFeatures(boolean[] mask, int base) {
        int n = BoardScanner.MASK;
        int top = -1, bot = -1, minC = n, maxC = -1, area = 0;
        double sx = 0;
        int[] w = new int[n];
        for (int r = 0; r < n; r++) {
            int mn = n, mx = -1;
            for (int c = 0; c < n; c++) {
                if (mask[base + r * n + c]) {
                    w[r]++; area++; sx += c;
                    if (c < mn) mn = c;
                    if (c > mx) mx = c;
                }
            }
            if (w[r] > 0) {
                if (top < 0) top = r;
                bot = r;
                minC = Math.min(minC, mn);
                maxC = Math.max(maxC, mx);
            }
        }
        if (top < 0 || area == 0) return new double[] {0, 0, 0, 0, 0};
        int h = bot - top + 1;
        int maxW = 0;
        for (int r = 0; r < n; r++) maxW = Math.max(maxW, w[r]);
        int tr = Math.max(1, h / 4);
        double tw = 0;
        for (int r = top; r < top + tr; r++) tw += w[r];
        tw /= tr;
        double span = maxC - minC + 1;
        double asym = Math.abs(sx / area - (minC + maxC) / 2.0) / span;
        return new double[] {h, area, tw / Math.max(1, maxW), asym, maxW};
    }

    /** Tebakan jenis bidak dari bentuk saja (tanpa templat): hanya titik awal untuk dikoreksi pengguna. */
    private void guessByShape(BoardScanner.Observation o, Tracker probe, int[] type) {
        int len = BoardScanner.MASK * BoardScanner.MASK;
        String backRank = "RNBQKBNR";
        for (int color = -1; color <= 1; color += 2) {
            int n = 0;
            int[] area = new int[64];
            int[] cells = new int[64];
            for (int cell = 0; cell < 64; cell++) {
                if (o.state[cell] != color) continue;
                int a = 0;
                for (int i = 0; i < len; i++) if (o.mask[cell * len + i]) a++;
                area[cell] = a;
                cells[n++] = cell;
            }
            if (n == 0) continue;
            int[] sorted = new int[n];
            for (int i = 0; i < n; i++) sorted[i] = area[cells[i]];
            java.util.Arrays.sort(sorted);
            int median = sorted[n / 2];
            int king = -1;
            for (int i = 0; i < n; i++) if (king < 0 || area[cells[i]] > area[king]) king = cells[i];
            for (int i = 0; i < n; i++) {
                int cell = cells[i];
                int sq = probe.cellToSquare(cell);
                int rank = sq >> 3, file = sq & 7;
                boolean homeRank = (color > 0 && rank == 0) || (color < 0 && rank == 7);
                if (cell == king) type[cell] = 6;
                else if (homeRank) type[cell] = "PNBRQK".indexOf(backRank.charAt(file)) + 1 == 6 ? 5 : "PNBRQK".indexOf(backRank.charAt(file)) + 1;
                else if (rank == 0 || rank == 7) type[cell] = 3;
                else if (area[cell] <= median * 1.2) type[cell] = 1;
                else type[cell] = 3;
            }
        }
    }

    // --------------------------------------------------------- partai berjalan

    private int bootstrapMid(BoardScanner.Observation o) {
        int light = 0, dark = 0, total = 0;
        for (int cell = 0; cell < 64; cell++) {
            int s = o.state[cell];
            if (s == 0 || s == 2) continue;
            total++;
            if (cell / 8 >= 4) { if (s > 0) light++; else dark++; }
        }
        if (total < 2 || total > 32) return LOST;
        int nl = 0, nd = 0;
        for (int cell = 0; cell < 64; cell++) { if (o.state[cell] == 1) nl++; else if (o.state[cell] == -1) nd++; }
        if (nl < 1 || nd < 1 || nl > 16 || nd > 16) return LOST;
        boolean whiteBottom = light >= dark;
        Tracker probe = new Tracker();
        probe.flipped = !whiteBottom;

        int len = BoardScanner.MASK * BoardScanner.MASK;
        int[] type = new int[64];
        guessByShape(o, probe, type);
        if (classifier.learnedCount() >= 6) {
            // bentuk yang pernah dipelajari (dari aplikasi/tema yang sama) menimpa tebakan kasar bila cukup mirip
            double[] kingScore = new double[64];
            for (int cell = 0; cell < 64; cell++) {
                int s = o.state[cell];
                if (s == 0 || s == 2) continue;
                boolean[] m = new boolean[len];
                System.arraycopy(o.mask, cell * len, m, 0, len);
                double[] sc = classifier.scores(m, s);
                int rank = probe.cellToSquare(cell) >> 3;
                int bestT = 0;
                double bs = 0;
                double second = 0;
                for (int t = 1; t <= 6; t++) {
                    if (t == 1 && (rank == 0 || rank == 7)) continue;
                    if (sc[t] > bs) {
                        second = bs;
                        bs = sc[t];
                        bestT = t;
                    } else if (sc[t] > second) {
                        second = sc[t];
                    }
                }
                kingScore[cell] = sc[6];
                // Jangan mengganti jenis bidak berdasarkan kemiripan yang seri/hampir seri.
                // Salah klasifikasi di sini bisa membuat pion tiba-tiba menjadi gajah/kuda.
                if (bestT != 0 && bs >= 0.78 && (bs - second) >= 0.08) type[cell] = bestT;
            }
            for (int color = -1; color <= 1; color += 2) {
                int kings = 0, best = -1;
                for (int cell = 0; cell < 64; cell++) {
                    if (o.state[cell] != color || type[cell] != 6) continue;
                    kings++;
                    if (best < 0 || kingScore[cell] > kingScore[best]) best = cell;
                }
                if (kings > 1) {
                    for (int cell = 0; cell < 64; cell++) {
                        if (o.state[cell] == color && type[cell] == 6 && cell != best) type[cell] = 3;
                    }
                } else if (kings == 0) {
                    int pick = -1;
                    for (int cell = 0; cell < 64; cell++) {
                        if (o.state[cell] != color || type[cell] == 0) continue;
                        if (pick < 0 || kingScore[cell] > kingScore[pick]) pick = cell;
                    }
                    if (pick >= 0) type[pick] = 6;
                }
            }
        }
        int[] board = new int[64];
        for (int cell = 0; cell < 64; cell++) {
            if (type[cell] == 0) continue;
            board[probe.cellToSquare(cell)] = o.state[cell] * type[cell];
        }
        StringBuilder fen = new StringBuilder();
        for (int rank = 7; rank >= 0; rank--) {
            int empty = 0;
            for (int file = 0; file < 8; file++) {
                int v = board[rank * 8 + file];
                if (v == 0) { empty++; continue; }
                if (empty > 0) { fen.append(empty); empty = 0; }
                char ch = "pnbrqk".charAt(Math.abs(v) - 1);
                fen.append(v > 0 ? Character.toUpperCase(ch) : ch);
            }
            if (empty > 0) fen.append(empty);
            if (rank > 0) fen.append('/');
        }
        StringBuilder castle = new StringBuilder();
        if (board[4] == Position.K && board[7] == Position.R) castle.append('K');
        if (board[4] == Position.K && board[0] == Position.R) castle.append('Q');
        if (board[60] == -Position.K && board[63] == -Position.R) castle.append('k');
        if (board[60] == -Position.K && board[56] == -Position.R) castle.append('q');
        if (castle.length() == 0) castle.append('-');
        // Orientasi papan tidak memberi tahu siapa yang sedang mendapat giliran.
        // Mulai dari putih sebagai tebakan netral; sideUncertain membuat update()
        // mencoba sisi sebaliknya ketika perubahan langkah tidak cocok.
        String base = fen + " w " + castle + " - 0 1";
        Position pos;
        try {
            pos = Position.fromFen(base);
        } catch (RuntimeException e) {
            return LOST;
        }
        if (pos.inCheckOf(-pos.side)) {                 // lawan tidak boleh sedang diskak: coba sisi lain
            pos.side = -pos.side;
            if (pos.inCheckOf(-pos.side)) pos.side = -pos.side;   // tetap salah: pengguna yang mengoreksi
        }
        game = new Game(pos.toFen());
        flipped = !whiteBottom;
        sideUncertain = true;
        approximate = true;
        learnFrom(o, game.current());
        return SYNCED;
    }
}

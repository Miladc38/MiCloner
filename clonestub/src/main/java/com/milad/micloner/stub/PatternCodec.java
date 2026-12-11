package com.milad.micloner.stub;

import java.util.ArrayList;
import java.util.List;

/**
 * v1.6.0 pattern lock: the 3 × 3 grid logic shared by the clone's lock screen ({@link PatternLockView}) and Mi
 * Cloner's editor. Pure Java (JVM-tested).
 *
 * Cells are numbered 0..8 row by row. The gap rule is ported from AOSP
 * {@code com.android.internal.widget.LockPatternView#detectAndAddHit} (Apache-2.0): moving straight over an
 * unused cell (two rows and/or two columns away, not a knight move) adds that middle cell first.
 */
public final class PatternCodec {
    private PatternCodec() { }

    public static final int MIN_CELLS = 4;

    /** The cell that lies between {@code last} and {@code next}, or -1 (AOSP gap rule). */
    public static int gapCell(int last, int next) {
        if (last < 0 || next < 0) return -1;
        int lr = last / 3, lc = last % 3, nr = next / 3, nc = next % 3;
        int dRow = nr - lr, dCol = nc - lc;
        int fr = lr, fc = lc;
        if (Math.abs(dRow) == 2 && Math.abs(dCol) != 1) fr = lr + (dRow > 0 ? 1 : -1);
        if (Math.abs(dCol) == 2 && Math.abs(dRow) != 1) fc = lc + (dCol > 0 ? 1 : -1);
        int gap = fr * 3 + fc;
        return gap == last ? -1 : gap;
    }

    /**
     * Adds {@code cell} to {@code pattern} (with the gap cell first when needed). Returns the cells added (empty
     * when the cell was already used).
     */
    public static List<Integer> add(List<Integer> pattern, int cell) {
        List<Integer> added = new ArrayList<Integer>(2);
        if (cell < 0 || cell > 8 || pattern.contains(cell)) return added;
        if (!pattern.isEmpty()) {
            int gap = gapCell(pattern.get(pattern.size() - 1), cell);
            if (gap >= 0 && !pattern.contains(gap)) { pattern.add(gap); added.add(gap); }
        }
        pattern.add(cell);
        added.add(cell);
        return added;
    }

    /** "0347…" */
    public static String encode(List<Integer> pattern) {
        StringBuilder sb = new StringBuilder(pattern.size());
        for (Integer c : pattern) sb.append((char) ('0' + c));
        return sb.toString();
    }

    /** A valid pattern: at least {@link #MIN_CELLS} distinct cells 0..8. */
    public static boolean isValid(String encoded) {
        if (encoded == null || encoded.length() < MIN_CELLS || encoded.length() > 9) return false;
        boolean[] seen = new boolean[9];
        for (int i = 0; i < encoded.length(); i++) {
            int c = encoded.charAt(i) - '0';
            if (c < 0 || c > 8 || seen[c]) return false;
            seen[c] = true;
        }
        return true;
    }

    /** The string that is hashed / verified (domain-separated from PINs and the calculator code). */
    public static String secret(String encoded) { return "pattern:" + encoded; }

    public static boolean verify(List<Integer> pattern, String storedHash) {
        String e = encode(pattern);
        return isValid(e) && PinCheck.verify(secret(e), storedHash);
    }
}

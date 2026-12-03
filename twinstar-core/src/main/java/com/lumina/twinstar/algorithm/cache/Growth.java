package com.lumina.twinstar.algorithm.cache;

import java.util.List;
import java.util.Random;

/**
 * Does a loop grow: is there a mix of its recipes after which no member is down and the members together are up?
 * One method for a loop of two items and of hundreds: a simplex in floating point over
 * <pre>largest Σ (N x)  with  −N x ≤ 0,  Σ x ≤ 1,  x ≥ 0</pre>
 * where N says what one run of each recipe adds of each member. Running nothing is always allowed, so there is
 * nothing to find first: the answer is yes as soon as the sum rises above nothing.
 */
final class Growth {
    /** a gain below this is rounding */
    private static final double GAIN = 1e-9;
    /** the members' zero limits are shifted apart by about this much, or the pivots could circle */
    private static final double APART = 1e-13;
    private static final double TINY = 1e-11;

    private Growth() {
    }

    /** {@code recipes}: for each its net amount per member, as (member, amount) pairs in the two arrays. */
    record Column(int[] member, double[] amount) {
    }

    static boolean grows(int members, List<Column> recipes, long deadline) {
        int n = recipes.size();
        if (n == 0)
            return false;
        int rows = members + 1;                 // one per member, and the one that bounds the mix
        int width = n + rows;                   // recipes, then one slack per row
        double[][] t = new double[rows][width];
        double[] limit = new double[rows];
        double[] gain = new double[width];
        Random shift = new Random(1);
        for (int j = 0; j < n; j++) {
            Column c = recipes.get(j);
            double size = 0;
            for (double a : c.amount())
                size = Math.max(size, Math.abs(a));
            if (size == 0)
                continue;
            for (int s = 0; s < c.member().length; s++) {
                double a = c.amount()[s] / size;    // a recipe counted in its own unit: only the mix changes
                t[c.member()[s]][j] -= a;
                gain[j] += a;
            }
            t[members][j] = 1;
        }
        for (int i = 0; i < rows; i++) {
            t[i][n + i] = 1;
            limit[i] = i < members ? APART * (1 + shift.nextDouble()) : 1;
        }
        double total = 0;
        int[] used = new int[width];
        for (int pivot = 0; pivot < 20 * width && (pivot % 64 != 0 || System.nanoTime() < deadline); pivot++) {
            int in = -1;
            double best = GAIN;
            for (int j = 0; j < width; j++)
                if (gain[j] > best) {
                    best = gain[j];
                    in = j;
                }
            if (in < 0)
                return false;
            int out = -1;
            double ratio = Double.POSITIVE_INFINITY;
            for (int i = 0; i < rows; i++) {
                double a = t[i][in];
                if (a <= TINY)
                    continue;
                double r = limit[i] / a;
                if (r < ratio || r == ratio && a > t[out][in]) {
                    ratio = r;
                    out = i;
                }
            }
            if (out < 0)
                return true;            // the sum rises without end
            double a = t[out][in];
            double[] row = t[out];
            int count = 0;
            for (int j = 0; j < width; j++)
                if (row[j] != 0) {
                    row[j] /= a;
                    used[count++] = j;
                }
            limit[out] /= a;
            for (int i = 0; i < rows; i++) {
                double f = t[i][in];
                if (i == out || f == 0)
                    continue;
                for (int c = 0; c < count; c++) {
                    int j = used[c];
                    t[i][j] -= f * row[j];
                    if (Math.abs(t[i][j]) < TINY)
                        t[i][j] = 0;
                }
                limit[i] = Math.max(0, limit[i] - f * limit[out]);
            }
            double f = gain[in];
            total += f * limit[out];
            if (total > GAIN)
                return true;
            for (int c = 0; c < count; c++)
                gain[used[c]] -= f * row[used[c]];
            gain[in] = 0;
        }
        return false;
    }
}

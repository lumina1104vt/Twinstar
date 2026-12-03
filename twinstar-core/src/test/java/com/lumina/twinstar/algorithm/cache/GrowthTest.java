package com.lumina.twinstar.algorithm.cache;

import com.lumina.twinstar.algorithm.model.Rational;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** {@link Growth} against the same question solved in exact fractions. */
@Timeout(300)
class GrowthTest {

    @Test
    void agreesWithExactFractions() {
        for (int coproducts : new int[]{0, 40, 100})
            for (int[] size : new int[][]{{2, 6, 2000}, {10, 20, 60}}) {
                Random r = new Random(17);
                for (int round = 0; round < size[2]; round++) {
                    int k = size[0] + r.nextInt(size[1] - size[0] + 1);
                    int n = k + r.nextInt(k);
                    long[][] net = new long[n][k];
                    for (int j = 0; j < n; j++) {
                        int self = j < k ? j : r.nextInt(k);
                        net[j][j < k ? (j + k - 1) % k : r.nextInt(k)] -= 1 + r.nextInt(3);
                        if (r.nextInt(100) < 30)
                            net[j][r.nextInt(k)] -= 1 + r.nextInt(2);
                        net[j][self] += 1 + r.nextInt(3);
                        if (r.nextInt(100) < coproducts)
                            net[j][r.nextInt(k)] += 1 + r.nextInt(2);
                    }
                    assertEquals(exact(net, k), simplex(net, k), () -> Arrays.deepToString(net));
                }
            }
    }

    /** a gain of one in a million still counts; breaking even does not */
    @Test
    void aSmallGainIsAGain() {
        assertEquals(true, simplex(new long[][]{{-999_999, 1_000_000}, {1, -1}}, 2));
        assertEquals(false, simplex(new long[][]{{-1_000_000, 1_000_000}, {1, -1}}, 2));
    }

    private static boolean simplex(long[][] net, int k) {
        List<Growth.Column> columns = new ArrayList<>();
        for (long[] recipe : net) {
            int[] member = new int[k];
            double[] amount = new double[k];
            for (int i = 0; i < k; i++) {
                member[i] = i;
                amount[i] = recipe[i];
            }
            columns.add(new Growth.Column(member, amount));
        }
        return Growth.grows(k, columns, Long.MAX_VALUE);
    }

    private static boolean exact(long[][] net, int k) {
        Rational[][] a = new Rational[k + 1][net.length];
        Rational[] b = new Rational[k + 1];
        for (Rational[] row : a)
            Arrays.fill(row, Rational.ZERO);
        for (int j = 0; j < net.length; j++)
            for (int i = 0; i < k; i++) {
                a[i][j] = Rational.of(BigInteger.valueOf(net[j][i]), BigInteger.ONE);
                a[k][j] = a[k][j].add(a[i][j]);
            }
        Arrays.fill(b, Rational.ZERO);
        b[k] = Rational.ONE;
        return ExactSimplex.feasible(a, b);
    }
}

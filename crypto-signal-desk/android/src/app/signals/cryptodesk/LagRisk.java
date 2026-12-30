package app.signals.cryptodesk;

import java.time.Instant;
import java.util.*;

/** One published daily call: where the engine expects each liquid coin to place, why, and how earlier calls turned out. */
final class LagRisk {
    static final class Coin {
        String symbol;
        int fifth;
        double lag;
        /** Each input's share of the expected place, in points. */
        double[] part;
        final List<String> down = new ArrayList<>(), up = new ArrayList<>();
    }

    long from, to;
    double base;
    final List<String> labels = new ArrayList<>();
    final List<Coin> coins = new ArrayList<>();
    double testedLagged, testedT, liveLagged = Double.NaN, liveT = Double.NaN, brier = Double.NaN, firstLagged = Double.NaN;
    int testedDays, liveDays;

    /** A call describes one 24-hour window and says nothing after it closes. */
    boolean current(long nowMs) { return nowMs < to; }

    /** 50 is the middle coin, 100 the best. */
    double place(Coin c) {
        double total = 50 + base;
        for (double p : c.part) total += p;
        return total;
    }

    Coin find(String symbol) {
        for (Coin c : coins) if (c.symbol.equals(symbol)) return c;
        return null;
    }

    /** Inputs in order of influence. */
    Integer[] order(Coin c) {
        Integer[] out = new Integer[c.part.length];
        for (int i = 0; i < out.length; i++) out[i] = i;
        Arrays.sort(out, (a, b) -> Double.compare(Math.abs(c.part[b]), Math.abs(c.part[a])));
        return out;
    }

    static String verdict(Coin c) { return c.fifth == 1 ? "More likely to lag" : c.fifth == 5 ? "Less likely to lag" : "No clear edge"; }

    static long time(String iso) { return Instant.parse(iso.replace("+00:00", "Z")).toEpochMilli(); }
}

package app.signals.cryptodesk;

import java.time.Instant;
import java.util.*;

/** One published daily call: which liquid coins looked more likely to lag, why, and how earlier calls turned out. */
final class LagRisk {
    static final String[] KEYS = {"low_volatility", "volume_surge", "momentum_7d", "momentum_1d", "momentum_30d", "reversal_4h", "taker_buying"};
    private static final String[] NAMES = {"Calm price", "Volume against normal", "7-day return", "24-hour return", "30-day return", "Last 4 hours", "Share of buyer-led trades"};

    static final class Coin {
        String symbol;
        int fifth;
        double lag, price;
        final double[] z = new double[KEYS.length], raw = new double[KEYS.length];
    }

    long from, to;
    final double[] weights = new double[KEYS.length];
    final List<Coin> coins = new ArrayList<>();
    double testedLagged, testedT, liveLagged = Double.NaN, liveT = Double.NaN, brier = Double.NaN;
    int testedDays, liveDays;

    /** A call describes one 24-hour window and says nothing after it closes. */
    boolean current(long nowMs) { return nowMs < to; }

    double part(Coin c, int i) { return weights[i] * c.z[i]; }

    double sum(Coin c) {
        double total = 0;
        for (int i = 0; i < KEYS.length; i++) total += part(c, i);
        return total;
    }

    /** Signals that push the score down (or up), strongest first. */
    List<String> evidence(Coin c, boolean forLagging) {
        List<Integer> order = new ArrayList<>();
        for (int i = 0; i < KEYS.length; i++) if (forLagging ? part(c, i) < -.005 : part(c, i) > .005) order.add(i);
        order.sort((a, b) -> Double.compare(Math.abs(part(c, b)), Math.abs(part(c, a))));
        List<String> out = new ArrayList<>();
        for (int i : order) out.add(describe(c, i));
        return out;
    }

    static String describe(Coin c, int i) {
        String place = String.format(Locale.US, ", above %.0f%% of coins", Math.max(0, Math.min(99, 100 * (i == 0 ? .5 - c.z[i] : i == 5 ? .5 - c.z[i] : .5 + c.z[i]))));
        double x = c.raw[i];
        switch (i) {
            case 0: return String.format(Locale.US, "Volatility %.0f%% a year", -100 * x * Math.sqrt(6 * 365)) + place;
            case 1: return String.format(Locale.US, "Volume %.1f times normal", Math.exp(x)) + place;
            case 5: return String.format(Locale.US, "Moved %+.1f%% in the last 4 hours", 100 * (Math.exp(-x) - 1)) + place;
            case 6: return String.format(Locale.US, "Buyers led %.0f%% of trading", 100 * (x + .5)) + place;
            default: return NAMES[i] + String.format(Locale.US, " %+.1f%%", 100 * (Math.exp(x) - 1)) + place;
        }
    }

    String math(Coin c, int i) {
        return NAMES[i] + String.format(Locale.US, "\n%+.3f × %+.2f", weights[i], c.z[i]);
    }

    static long time(String iso) { return Instant.parse(iso.replace("+00:00", "Z")).toEpochMilli(); }
}

package app.signals.cryptodesk;

import java.util.*;

/** Turns a loss limit into amounts: how much coin exposure fits, what to reduce, and how to spread new money. */
final class Plan {
    /** Plan for at least this fall. BTC fell 77% and the 20 largest coins 90% in our 2020-2024 test data. */
    static final double CRASH = .5;
    /** For coins without a full year of prices. Their worst fall is unknown, so assume a severe one. */
    static final double CRASH_UNKNOWN = .8;
    private static final double MOST_IN_ONE = .25;

    static final class Coin {
        final String name;
        final List<String> warnings = new ArrayList<>();
        double value, fall, reduce, add;
        Coin(String name, double value) { this.name = name; this.value = value; }
    }

    double total, limit, atRisk, reduce, room, add;
    final List<Coin> held = new ArrayList<>(), ideas = new ArrayList<>();
    final Map<String, String> rejected = new LinkedHashMap<>();

    /** `fifth` is the coin's group in today's lag-risk call: 1 is most likely to lag, 0 is unknown. Coins with a null asset have too little history. */
    static Plan make(String[] names, double[] values, double cash, double limitPct, Research.Asset[] assets, int[] fifth, List<List<SignalMath.Bar>> series) {
        Plan out = new Plan();
        double coins = 0;
        for (double v : values) coins += v;
        out.total = coins + cash;
        if (!(out.total > 0) || !(limitPct > 0)) return null;
        out.limit = Math.min(limitPct, 100) / 100 * out.total;
        double[] measured = values.clone();
        for (int i = 0; i < names.length; i++) if (assets[i] == null) measured[i] = 0;
        Research.Portfolio mix = Research.portfolio(measured, 0, series);
        for (int i = 0; i < names.length; i++) {
            if (values[i] <= 0) continue;
            Research.Asset a = assets[i];
            Coin c = new Coin(names[i], values[i]);
            c.fall = fall(a);
            out.atRisk += c.value * c.fall;
            if (a == null) c.warnings.add("Less than a year of current prices, so its worst fall is unknown");
            if (a != null && a.close < a.sma200 && a.r90 < 0) c.warnings.add(String.format(Locale.US, "Downtrend: %.0f%% below its 200-day average, %+.0f%% in 90 days", 100 * (1 - a.close / a.sma200), a.r90));
            if (fifth[i] == 1) c.warnings.add("In today's group most likely to lag other coins");
            if (values[i] > .4 * out.total) c.warnings.add(String.format(Locale.US, "Concentration: %.0f%% of all your money", 100 * values[i] / out.total));
            if (mix != null && mix.riskShare[i] > .25 && mix.riskShare[i] > 1.3 * mix.weight[i])
                c.warnings.add(String.format(Locale.US, "Causes %.0f%% of the measured swings with %.0f%% of the measured coin money", 100 * mix.riskShare[i], 100 * mix.weight[i]));
            out.held.add(c);
        }
        out.held.sort((x, y) -> Double.compare(y.value, x.value));
        if (out.atRisk > out.limit) {
            // The same percentage for every coin. Our tests do not show that size or trend picks the right coin to sell.
            for (Coin c : out.held) {
                c.reduce = c.value * (1 - out.limit / out.atRisk);
                out.reduce += c.reduce;
            }
            return out;
        }
        out.newMoney(names, values, cash, assets, fifth);
        return out;
    }

    /** The coin's own worst fall of the last year, but never less than CRASH. Assumes all coins fall together, as they did in past crashes. */
    private static double fall(Research.Asset a) { return a == null ? CRASH_UNKNOWN : Math.max(CRASH, a.maxDrawdown / 100); }

    /** Equal-risk split over coins that pass every check. No coin may exceed a quarter of all money. */
    private void newMoney(String[] names, double[] values, double cash, Research.Asset[] assets, int[] fifth) {
        double inverse = 0;
        double[] share = new double[names.length];
        for (int i = 0; i < names.length; i++) {
            Research.Asset a = assets[i];
            String why = a == null || !(a.vol30 > 0) ? "less than a year of prices" : a.close < a.sma200 ? "below its 200-day average" : a.r90 < 0 ? "down over 90 days"
                : fifth[i] == 1 ? "likely to lag today" : values[i] >= MOST_IN_ONE * total ? "already a quarter of your money" : null;
            if (why != null) { rejected.put(names[i], why); continue; }
            share[i] = 1 / a.vol30;
            inverse += share[i];
        }
        double worst = 0;
        for (int i = 0; i < names.length; i++) if (share[i] > 0) worst += share[i] / inverse * fall(assets[i]);
        room = inverse > 0 ? Math.min(cash, (limit - atRisk) / worst) : 0;
        for (int i = 0; i < names.length; i++) if (share[i] > 0) {
            Coin c = new Coin(names[i], values[i]);
            c.add = Math.min(room * share[i] / inverse, MOST_IN_ONE * total - values[i]);
            add += c.add;
            ideas.add(c);
        }
        ideas.sort((x, y) -> Double.compare(y.add, x.add));
    }
}

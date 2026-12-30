package app.signals.cryptodesk;

import java.util.*;

/** Supply, trading and on-chain facts turned into reasons for and against. Not tested as predictors. */
final class DeepDive {
    /** NaN where a source has no figure. `limit` is the maximum supply, or the total supply when there is no maximum. */
    double cap, volume, circulating, limit, fromPeak, mvrv = Double.NaN;

    /** Percent of all coins that will ever exist, or exist now, that trade today. */
    double floating() { return limit > 0 && circulating > 0 ? Math.min(100, 100 * circulating / limit) : Double.NaN; }

    /** How much larger the supply becomes if every remaining coin is released. */
    double dilution() { return 100 * (100 / floating() - 1); }

    double turnover() { return cap > 0 ? 100 * volume / cap : Double.NaN; }

    List<String> risks() {
        List<String> out = new ArrayList<>();
        if (dilution() >= 25) out.add(String.format(Locale.US, "Only %.0f%% of the supply is in circulation. Releasing the rest would add %.0f%% more coins, which can push the price down.", floating(), dilution()));
        if (mvrv >= 3) out.add(String.format(Locale.US, "The average coin last moved at about a third of today's price or less (MVRV %.1f), so many holders have large profits to take.", mvrv));
        if (turnover() < 1) out.add(String.format(Locale.US, "Only %.1f%% of its market value trades each day, so large orders can move the price.", turnover()));
        if (fromPeak <= -90) out.add(String.format(Locale.US, "It is %.0f%% below its record high. Many coins never return to their peak.", -fromPeak));
        return out;
    }

    List<String> supports() {
        List<String> out = new ArrayList<>();
        if (dilution() <= 10) out.add(String.format(Locale.US, "%.0f%% of the supply already circulates, so little is left to dilute holders.", floating()));
        if (mvrv < 1) out.add(String.format(Locale.US, "The average coin last moved at a higher price than today's (MVRV %.2f). Holders are at a loss overall, which has marked cheap periods for BTC, but it can last for months.", mvrv));
        if (turnover() >= 3) out.add(String.format(Locale.US, "%.1f%% of its market value trades each day, so it is easy to buy or sell.", turnover()));
        return out;
    }
}

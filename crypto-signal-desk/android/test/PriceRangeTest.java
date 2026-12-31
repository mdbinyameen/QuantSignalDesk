package app.signals.cryptodesk;

import java.util.*;

public final class PriceRangeTest {
    public static void main(String[] args) {
        List<SignalMath.Bar> bars = new ArrayList<>();
        for (int i = 0; i < 60; i++) bars.add(new SignalMath.Bar(i * 86_400L, 100, 102, 98, 100, 1));
        // With equal days every volatility is the same, so the rule has a closed form.
        double s = Math.log(102.0 / 98) / Math.sqrt(4 * Math.log(2));
        double day = 2.0579076403159346 * Math.exp(-0.3234771918821169) * Math.pow(s, 0.26978881146851025 + 0.36095370360550777 + 0.24052202725921892);
        check(Math.abs(PriceRange.move(bars, 60, 1) - day) < 1e-12, "one-day rule");
        check(PriceRange.move(bars, 60, 7) > day, "a week is wider than a day");
        check(PriceRange.check(bars, 1)[0] == 1 && PriceRange.check(bars, 1)[1] == 30 && PriceRange.check(bars, 7)[1] == 24, "quiet days stay inside");
        double before = PriceRange.move(bars, 50, 1);
        bars.set(50, new SignalMath.Bar(50 * 86_400L, 100, 150, 98, 100, 1));
        check(PriceRange.move(bars, 50, 1) == before, "a range must not use the day it covers");
        check(Math.abs(PriceRange.check(bars, 1)[0] - 29.0 / 30) < 1e-12, "the jump falls outside");
        check(Double.isNaN(PriceRange.move(bars, 29, 1)), "needs 30 days");
        List<SignalMath.Bar> calm = new ArrayList<>(), wild = new ArrayList<>();
        // Pick a daily range that puts a 5% rise exactly at the 80th percentile of past moves.
        double size = Math.log(1.05) / ChanceTable.UP_1[80], unit = Math.pow(size / Math.exp(-0.3234771918821169), 1 / (0.26978881146851025 + 0.36095370360550777 + 0.24052202725921892));
        double ratio = Math.exp(unit * Math.sqrt(4 * Math.log(2)));
        for (int i = 0; i < 60; i++) { calm.add(new SignalMath.Bar(i * 86_400L, 100, 100 * ratio, 100, 100, 1)); wild.add(new SignalMath.Bar(i * 86_400L, 100, 150, 60, 100, 1)); }
        check(Math.abs(PriceRange.chance(calm, true) - .2) < 1e-9, "a fifth of past moves went this far");
        check(PriceRange.chance(wild, false) > PriceRange.chance(calm, false) && PriceRange.chance(wild, true) <= 1, "wild coins move 5% more often");
        System.out.println("Price range rule, timing and hit rate and chances passed.");
    }
    private static void check(boolean ok, String what) { if (!ok) throw new AssertionError(what); }
}

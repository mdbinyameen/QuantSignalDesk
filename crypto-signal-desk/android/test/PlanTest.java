package app.signals.cryptodesk;

import java.util.*;

public final class PlanTest {
    private static void check(boolean ok, String name) { if (!ok) throw new AssertionError(name); }
    private static boolean near(double a, double b) { return Math.abs(a - b) < 1e-6 * Math.max(1, Math.abs(b)); }

    private static List<SignalMath.Bar> bars(double drift, double swing, int seed) {
        List<SignalMath.Bar> out = new ArrayList<>();
        Random random = new Random(seed);
        double c = 100;
        for (int i = 0; i < 420; i++) {
            c *= Math.exp(drift + swing * random.nextGaussian());
            out.add(new SignalMath.Bar(i * 86_400L, c, c * 1.01, c * .99, c, 1));
        }
        return out;
    }

    public static void main(String[] args) {
        String[] names = {"UP", "WILD", "DOWN"};
        List<List<SignalMath.Bar>> series = Arrays.asList(bars(.004, .01, 1), bars(.006, .02, 2), bars(-.006, .01, 3));
        Research.Asset[] assets = new Research.Asset[3];
        for (int i = 0; i < 3; i++) assets[i] = Research.asset(series.get(i), series.get(0));
        check(assets[1].close > assets[1].sma200 && assets[1].r90 > 0 && assets[2].close < assets[2].sma200, "test paths");
        int[] none = new int[3];

        // $8,000 of coins that fell about 90% in a year, with a $1,000 limit.
        Plan p = Plan.make(names, new double[]{1000, 0, 7000}, 2000, 10, assets, none, series);
        double after = 0, sum = 0;
        for (Plan.Coin c : p.held) { after += (c.value - c.reduce) * c.fall; sum += c.reduce; }
        check(p.held.get(0).fall > .5 && near(after, 1000) && near(sum, p.reduce) && p.ideas.isEmpty(), "reduced to the limit");
        check(p.held.get(0).name.equals("DOWN") && p.held.get(0).warnings.size() >= 2 && near(p.held.get(0).reduce / 7000, p.held.get(1).reduce / 1000), "every coin cut by the same percentage");
        p = Plan.make(names, new double[]{3000, 1000, 0}, 0, 25, assets, none, series);
        check(near(p.held.get(0).reduce / 3000, p.held.get(1).reduce / 1000) && p.reduce > 0, "same percentage, whatever the size");

        // A coin without a year of prices still counts, at the severe crash case.
        Research.Asset[] young = {assets[0], assets[1], null};
        p = Plan.make(names, new double[]{0, 0, 1000}, 0, 20, young, none, series);
        check(near(p.atRisk, 800) && near(p.reduce, 750) && p.held.get(0).warnings.get(0).startsWith("Less than a year"), "short history is counted");
        p = Plan.make(names, new double[]{1000, 0, 1000}, 0, 100, young, none, series);
        check(near(p.atRisk, 1300) && p.reduce == 0, "measured and unmeasured coins together");

        // Cash only: planned fall 50%, limit 10% of $10,000, so at most $2,000 goes in.
        p = Plan.make(names, new double[3], 10000, 10, assets, none, series);
        check(near(p.room, 2000) && near(p.add, 2000) && p.ideas.size() == 2 && p.reduce == 0, "new money within the limit");
        check(p.ideas.get(0).name.equals("UP") && p.ideas.get(0).add <= 2500 && p.rejected.containsKey("DOWN"), "calmer coin gets more, falling coin rejected");
        p = Plan.make(names, new double[3], 10000, 100, assets, none, series);
        check(near(p.add, 5000), "no coin above a quarter");
        p = Plan.make(names, new double[3], 10000, 20, assets, new int[]{1, 1, 0}, series);
        check(p.ideas.isEmpty() && p.add == 0 && p.rejected.size() == 3, "nothing passes, keep cash");
        check(Plan.make(names, new double[3], 0, 20, assets, none, series) == null && Plan.make(names, new double[]{1, 0, 0}, 0, 0, assets, none, series) == null, "nothing to plan");
        System.out.println("Portfolio plan limits, reductions and new-money split passed.");
    }
}

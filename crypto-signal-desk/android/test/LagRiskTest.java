package app.signals.cryptodesk;

public final class LagRiskTest {
    private static void check(boolean ok, String name) { if (!ok) throw new AssertionError(name); }

    public static void main(String[] args) {
        LagRisk r = new LagRisk();
        double[] w = {.1807, -.1739, -.162, -.1614, -.1309, .1308, -.0603};
        System.arraycopy(w, 0, r.weights, 0, w.length);
        LagRisk.Coin c = new LagRisk.Coin();
        double[] z = {-.45, .4, .49, .3, -.2, 0, .1}, raw = {-.02, Math.log(3), Math.log(1.5), Math.log(1.1), Math.log(.9), -Math.log(1.02), .02};
        System.arraycopy(z, 0, c.z, 0, z.length);
        System.arraycopy(raw, 0, c.raw, 0, raw.length);
        double expected = 0;
        for (int i = 0; i < w.length; i++) expected += w[i] * z[i];
        check(Math.abs(r.sum(c) - expected) < 1e-12, "sum");
        check(r.evidence(c, true).size() == 5 && r.evidence(c, false).size() == 1, "sides " + r.evidence(c, true));
        check(r.evidence(c, true).get(0).equals("Volatility 94% a year, above 95% of coins"), r.evidence(c, true).get(0));
        check(LagRisk.describe(c, 1).equals("Volume 3.0 times normal, above 90% of coins"), LagRisk.describe(c, 1));
        check(LagRisk.describe(c, 5).equals("Moved +2.0% in the last 4 hours, above 50% of coins"), LagRisk.describe(c, 5));
        check(LagRisk.describe(c, 4).equals("30-day return -10.0%, above 30% of coins"), LagRisk.describe(c, 4));
        check(LagRisk.describe(c, 6).startsWith("Buyers led 52% of trading"), "buyers");
        r.to = LagRisk.time("2026-12-30T16:00:00+00:00");
        check(r.current(r.to - 1) && !r.current(r.to), "a finished call is not shown as current");
        System.out.println("Lag-risk evidence, math and expiry passed.");
    }
}

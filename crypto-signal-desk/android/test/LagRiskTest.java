package app.signals.cryptodesk;

import java.util.*;

public final class LagRiskTest {
    private static void check(boolean ok, String name) { if (!ok) throw new AssertionError(name); }

    public static void main(String[] args) {
        LagRisk r = new LagRisk();
        r.base = .5;
        LagRisk.Coin c = new LagRisk.Coin();
        c.symbol = "SOL";
        c.fifth = 1;
        c.part = new double[]{-1.25, .5, -3};
        r.coins.add(c);
        check(Math.abs(r.place(c) - 46.75) < 1e-12, "shares add up to the place");
        check(Arrays.equals(r.order(c), new Integer[]{2, 0, 1}), "largest influence first");
        check(r.find("SOL") == c && r.find("X") == null && LagRisk.verdict(c).equals("More likely to lag"), "find and verdict");
        r.to = LagRisk.time("2026-12-30T16:00:00+00:00");
        check(r.current(r.to - 1) && !r.current(r.to), "a finished call is not shown as current");

        DeepDive d = new DeepDive();        // HYPE on 30 December 2026
        d.cap = 15.2e9; d.volume = 857e6; d.circulating = 234.9e6; d.limit = 1e9; d.fromPeak = -34;
        check(d.risks().size() == 1 && d.risks().get(0).contains("Only 23%") && d.risks().get(0).contains("326% more"), "dilution " + d.risks());
        check(d.supports().size() == 1 && d.supports().get(0).startsWith("5.6%"), "turnover " + d.supports());
        DeepDive none = new DeepDive();
        none.cap = none.volume = none.circulating = none.limit = none.fromPeak = Double.NaN;
        check(none.risks().isEmpty() && none.supports().isEmpty(), "missing figures give no reasons");
        System.out.println("Engine report and deep-dive reasons passed.");
    }
}

package app.signals.cryptodesk;

import java.util.*;

public final class LeverageTest {
    public static void main(String[] args) {
        List<SignalMath.Bar> bars = new ArrayList<>();
        // Every fourth day dips 6% and recovers. Every day closes 1% up from a fixed open.
        for (int i = 0; i < 80; i++) bars.add(new SignalMath.Bar(i * 86_400L, 100, 102, i % 4 == 0 ? 94 : 99, 101, 1));
        Leverage.Result x20 = Leverage.test(bars, 20, 1, true), x10 = Leverage.test(bars, 10, 1, true), fall = Leverage.test(bars, 20, 1, false);
        check(x20.days == 80 && x20.wiped == .25 && x20.lost == .25, "20x long is closed at 4.5% against, even when price recovers");
        check(x10.wiped == 0 && x10.lost == 0, "10x long survives a 6% dip");
        check(fall.wiped == 0 && fall.lost == 1, "short loses when price rises");
        check(Leverage.test(bars, 20, 7, true).wiped == 1 && Leverage.test(bars, 20, 7, true).days == 74, "a week includes a dip");
        check(Math.abs(Leverage.exit(100, 20, true) - 95.5) < 1e-9 && Math.abs(Leverage.exit(100, 5, false) - 119.5) < 1e-9, "exit prices");
        check(Leverage.test(bars.subList(0, 59), 5, 1, true) == null, "too few days");
        System.out.println("Leverage wipe-outs, losses and exit prices passed.");
    }
    private static void check(boolean ok, String what) { if (!ok) throw new AssertionError(what); }
}

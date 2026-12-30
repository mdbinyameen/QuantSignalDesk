package app.signals.cryptodesk;

import java.util.*;

public final class DepthTest {
    private static void check(boolean ok, String name) { if (!ok) throw new AssertionError(name); }
    private static boolean near(double a, double b) { return Math.abs(a - b) < 1e-9 * Math.max(1, Math.abs(b)); }

    /** One level every 0.05% out to `levels`, holding `dollars` each. */
    private static Depth.Book flat(String venue, boolean futures, double mid, int levels, double bid, double ask, double orders) {
        List<double[]> b = new ArrayList<>(), a = new ArrayList<>();
        for (int i = 0; i < levels; i++) {
            double d = .00025 + .0005 * i, pb = mid * (1 - d), pa = mid * (1 + d);
            b.add(0, new double[]{pb, bid / pb, orders});       // worst first, as Kraken Futures sends bids
            a.add(new double[]{pa, ask / pa, orders});
        }
        return Depth.book(venue, futures, b, a);
    }

    public static void main(String[] args) {
        Depth.Book b = flat("Kraken", false, 100, 30, 1000, 500, 2);
        check(near(b.mid, 100) && b.bids[0][0] > b.bids[1][0], "sorted best first");
        check(near(Depth.cell(b, Depth.SIDE), 2000) && near(Depth.cell(b, Depth.SIDE - 1), 1000), "rows next to the price");
        Depth.Book shallow = flat("KuCoin", false, 100, 4, 1000, 1000, Double.NaN);
        check(near(Depth.cell(shallow, Depth.SIDE), 2000) && Double.isNaN(Depth.cell(shallow, Depth.SIDE + 3)), "uncovered rows are unknown, not empty");

        Depth.Near n = Depth.near(Arrays.asList(b, shallow));
        check(n.venues == 1 && near(n.balance(), 1 / 3.0) && n.orders == 20 && near(n.orderDollars, 7500), "near uses full coverage only");

        // $750 buys all of the first level ($500) and half of the second.
        double coins = 500 / 100.025 + 250 / 100.075;
        check(near(b.slip(750, true), 750 / coins / 100 - 1), "buy slippage");
        check(near(b.slip(1000, false), .00025) && Double.isNaN(b.slip(1e6, true)), "sell slippage and small book");

        List<double[]> bids = new ArrayList<>(), asks = new ArrayList<>();
        for (double[] x : b.bids) bids.add(x.clone());
        for (double[] x : b.asks) asks.add(x.clone());
        bids.get(9)[1] *= 10;       // 0.475% below the price: fifth row
        Depth.Book walled = Depth.book("Gate", false, bids, asks);
        List<Depth.Wall> w = Depth.walls(Arrays.asList(b, walled), true);
        check(w.size() == 1 && w.get(0).row == Depth.SIDE + 4 && w.get(0).venues == 2 && near(w.get(0).from(), -.004) && near(w.get(0).to(), -.005), "wall found");
        check(Depth.walls(Arrays.asList(b, walled), false).isEmpty(), "no false sell wall");

        Depth.Book future = flat("Kraken", true, 100.1, 30, 1, 1, Double.NaN), odd = flat("Bitfinex", true, 120, 30, 1, 1, Double.NaN);
        List<Depth.Book> all = Depth.agree(Arrays.asList(b, shallow, future, odd));
        check(all.size() == 3 && near(Depth.premium(all), .001), "outlier dropped, premium on one exchange");
        check(Depth.book("X", false, asks, bids) == null, "crossed book rejected");
        check(Depth.reading(.2, .3).startsWith("Spot and futures agree: more buy") && Depth.reading(.2, -.3).startsWith("Spot and futures differ"), "reading");

        long now = 1_800_000_000_000L, day = 86_400_000L;
        Depth.Options o = Depth.options(Arrays.asList(new double[]{now + day, 100, 1, 5, 300, 100}, new double[]{now + 7 * day, 100, 1, 10, 50, 101},
            new double[]{now + 7 * day, 100, 0, 30, 54, 101}, new double[]{now + 7 * day, 120, 1, 40, 80, 101}), now);
        check(o.calls == 55 && o.puts == 30 && o.callStrike == 120 && o.putStrike == 100 && o.volatility == 52, "options");
        System.out.println("Order-book rows, walls, slippage, balance, premium and options passed.");
    }
}

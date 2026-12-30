package app.signals.cryptodesk;

import java.util.*;

/** Combines order books from several exchanges. Distances are measured from each exchange's own mid price. */
final class Depth {
    static final int SIDE = 10;                 // rows above and below the price
    static final double STEP = .001, NEAR = .0025;
    private static final double WALL = 2.5;

    /** Levels are {price, coins, number of orders or NaN}, best price first. */
    static final class Book {
        final String venue;
        final boolean futures;
        final double[][] bids, asks;
        final double mid;

        private Book(String venue, boolean futures, double[][] bids, double[][] asks) {
            this.venue = venue;
            this.futures = futures;
            this.bids = bids;
            this.asks = asks;
            mid = (bids[0][0] + asks[0][0]) / 2;
        }

        /** How far from the price this feed reaches. Orders past that point are unknown, not zero. */
        double reach(boolean bid) {
            double[][] side = bid ? bids : asks;
            return Math.abs(side[side.length - 1][0] / mid - 1);
        }

        double dollars(boolean bid, double from, double to) { return total(bid, from, to, false); }
        double orders(boolean bid, double to) { return total(bid, 0, to, true); }

        private double total(boolean bid, double from, double to, boolean count) {
            double sum = 0;
            for (double[] x : bid ? bids : asks) {
                double d = Math.abs(x[0] / mid - 1);
                if (d >= to) break;
                if (d >= from) sum += count ? x[2] : x[0] * x[1];
            }
            return sum;
        }

        /** Average price paid (or received) against the mid for a market order, as a fraction. NaN if the visible book is too small. */
        double slip(double dollars, boolean buy) {
            double left = dollars, coins = 0;
            for (double[] x : buy ? asks : bids) {
                double take = Math.min(left, x[0] * x[1]);
                coins += take / x[0];
                left -= take;
                if (left <= dollars * 1e-9) return buy ? dollars / coins / mid - 1 : 1 - dollars / coins / mid;
            }
            return Double.NaN;
        }
    }

    static Book book(String venue, boolean futures, List<double[]> bids, List<double[]> asks) {
        double[][] b = clean(bids, true), a = clean(asks, false);
        return b.length == 0 || a.length == 0 || b[0][0] >= a[0][0] ? null : new Book(venue, futures, b, a);
    }

    private static double[][] clean(List<double[]> side, boolean bid) {
        List<double[]> out = new ArrayList<>();
        for (double[] x : side) if (x[0] > 0 && x[1] > 0 && x[0] < 1e12 && x[1] < 1e18) out.add(x);
        out.sort((x, y) -> bid ? Double.compare(y[0], x[0]) : Double.compare(x[0], y[0]));
        return out.toArray(new double[0][]);
    }

    /** Drops an exchange whose price is far from the others, such as a stale feed. */
    static List<Book> agree(List<Book> books) {
        double middle = median(mids(books));
        List<Book> out = new ArrayList<>();
        for (Book b : books) if (Math.abs(b.mid / middle - 1) <= .02) out.add(b);
        return out;
    }

    static List<Book> only(List<Book> books, boolean futures) {
        List<Book> out = new ArrayList<>();
        for (Book b : books) if (b.futures == futures) out.add(b);
        return out;
    }

    static double mid(List<Book> books) { return median(mids(books)); }

    private static List<Double> mids(List<Book> books) {
        List<Double> out = new ArrayList<>();
        for (Book b : books) out.add(b.mid);
        return out;
    }

    /** Dollars in one row. Row 0 is the highest sell row. NaN where the feed does not reach the row's far edge. */
    static double cell(Book b, int row) {
        boolean bid = row >= SIDE;
        int k = bid ? row - SIDE : SIDE - 1 - row;
        return b.reach(bid) < (k + 1) * STEP ? Double.NaN : b.dollars(bid, k * STEP, (k + 1) * STEP);
    }

    static final class Wall {
        int row, venues;
        double dollars, times;
        double from() { return STEP * (row >= SIDE ? SIDE - row : SIDE - 1 - row); }
        double to() { return from() + (row >= SIDE ? -STEP : STEP); }
    }

    /** Rows holding at least 2.5 times what the same exchanges usually hold per row, largest first. */
    static List<Wall> walls(List<Book> books, boolean bid) {
        double[] sum = new double[2 * SIDE], usual = new double[2 * SIDE];
        int[] venues = new int[2 * SIDE];
        int start = bid ? SIDE : 0;
        for (Book b : books) {
            List<Double> seen = new ArrayList<>();
            for (int r = start; r < start + SIDE; r++) if (!Double.isNaN(cell(b, r))) seen.add(cell(b, r));
            if (seen.size() < 3) continue;
            double normal = median(seen);
            for (int r = start; r < start + SIDE; r++) {
                double x = cell(b, r);
                if (Double.isNaN(x)) continue;
                sum[r] += x;
                usual[r] += normal;
                venues[r]++;
            }
        }
        List<Wall> out = new ArrayList<>();
        for (int r = start; r < start + SIDE; r++) if (usual[r] > 0 && sum[r] >= WALL * usual[r]) {
            Wall w = new Wall();
            w.row = r;
            w.venues = venues[r];
            w.dollars = sum[r];
            w.times = sum[r] / usual[r];
            out.add(w);
        }
        out.sort((x, y) -> Double.compare(y.dollars, x.dollars));
        return out;
    }

    static final class Near {
        double bids, asks, orders, orderDollars;
        int venues, counted;
        /** +1 means only buy orders, -1 only sell orders. */
        double balance() { return venues == 0 ? Double.NaN : (bids - asks) / (bids + asks); }
    }

    /** Orders within 0.25% of the price, using only exchanges whose feed covers that range on both sides. */
    static Near near(List<Book> books) {
        Near out = new Near();
        for (Book b : books) {
            if (b.reach(true) < NEAR || b.reach(false) < NEAR) continue;
            double bid = b.dollars(true, 0, NEAR), ask = b.dollars(false, 0, NEAR), n = b.orders(true, NEAR) + b.orders(false, NEAR);
            if (!(bid + ask > 0)) continue;
            out.bids += bid;
            out.asks += ask;
            out.venues++;
            if (n > 0) {
                out.orders += n;
                out.orderDollars += bid + ask;
                out.counted++;
            }
        }
        return out;
    }

    /** Median futures premium over spot on the same exchange. Bitfinex is left out because its futures use another currency. */
    static double premium(List<Book> books) {
        List<Double> out = new ArrayList<>();
        for (Book f : books) if (f.futures && !f.venue.equals("Bitfinex"))
            for (Book s : books) if (!s.futures && s.venue.equals(f.venue)) out.add(f.mid / s.mid - 1);
        return median(out);
    }

    static String lean(double balance) {
        return Double.isNaN(balance) ? "Unknown" : balance > .1 ? "More buy orders" : balance < -.1 ? "More sell orders" : "Balanced";
    }

    static String reading(double spot, double futures) {
        String a = lean(spot), b = lean(futures);
        if (a.equals("Unknown") || b.equals("Unknown")) return "Not enough data to compare spot with futures.";
        if (a.equals(b)) return a.equals("Balanced") ? "Orders near the price are balanced on both spot and futures." : "Spot and futures agree: " + a.toLowerCase(Locale.US) + " near the price.";
        return "Spot and futures differ. Spot: " + a.toLowerCase(Locale.US) + ". Futures: " + b.toLowerCase(Locale.US) + ".";
    }

    static double median(List<Double> x) {
        if (x.isEmpty()) return Double.NaN;
        List<Double> s = new ArrayList<>(x);
        Collections.sort(s);
        int n = s.size();
        return n % 2 == 1 ? s.get(n / 2) : (s.get(n / 2 - 1) + s.get(n / 2)) / 2;
    }

    /** Summary of listed options. Sizes are in coins. */
    static final class Options {
        double calls, puts, callStrike, putStrike, volatility = Double.NaN, underlying;
        double dayMove() { return volatility / Math.sqrt(365); }
    }

    /** Each row is {expiry ms, strike, 1 for a call or 0 for a put, open interest, implied volatility %, underlying price}. */
    static Options options(List<double[]> rows, long now) {
        Options out = new Options();
        Map<Double, Double> calls = new HashMap<>(), puts = new HashMap<>();
        double expiry = Double.MAX_VALUE;
        for (double[] r : rows) {
            boolean call = r[2] == 1;
            if (call) out.calls += r[3]; else out.puts += r[3];
            (call ? calls : puts).merge(r[1], r[3], Double::sum);
            // Options about to expire have unstable volatility, so use the first expiry at least five days out.
            if (r[0] >= now + 5 * 86_400_000L) expiry = Math.min(expiry, r[0]);
        }
        out.callStrike = largest(calls);
        out.putStrike = largest(puts);
        double best = Double.MAX_VALUE;
        for (double[] r : rows) if (r[0] == expiry) best = Math.min(best, Math.abs(r[1] - r[5]));
        double sum = 0;
        int n = 0;
        for (double[] r : rows) if (r[0] == expiry && Math.abs(r[1] - r[5]) == best && r[4] > 0) {
            sum += r[4];
            n++;
            out.underlying = r[5];
        }
        if (n > 0) out.volatility = sum / n;
        return out;
    }

    private static double largest(Map<Double, Double> x) {
        double key = Double.NaN, best = 0;
        for (Map.Entry<Double, Double> e : x.entrySet()) if (e.getValue() > best) { best = e.getValue(); key = e.getKey(); }
        return key;
    }
}

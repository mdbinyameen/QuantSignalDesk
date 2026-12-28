package app.signals.cryptodesk;

import java.util.*;

public final class MoversTest {
    private static void check(boolean ok, String name) { if (!ok) throw new AssertionError(name); }
    private static Movers.Coin coin(String symbol, double price, double change, double volume, double cap) {
        return new Movers.Coin(symbol, symbol, price, change, volume, cap);
    }

    public static void main(String[] args) {
        Map<String, Movers.Listing> kraken = new HashMap<>();
        for (String s : new String[]{"A", "B", "DOWN", "FAKE", "TINY", "QUIET", "NOPRICE", "NOCAP", "NOCHANGE"}) kraken.put(s, new Movers.Listing(1, 5e6));
        kraken.put("THIN", new Movers.Listing(1, 99_999));
        Movers.Ranking r = Movers.rank(Arrays.asList(
            coin("a", 1.04, 10, 5e6, 5e8), coin("b", .97, 40, 6e7, 5e7), coin("down", 1, -5, 5e6, 5e8),
            coin("shill", 1, 900, 5e6, 5e8), coin("fake", 1.2, 900, 5e6, 5e8), coin("tiny", 1, 900, 5e6, 4.9e7),
            coin("quiet", 1, 900, 9e5, 5e8), coin("thin", 1, 900, 5e6, 5e8), coin("noprice", Double.NaN, 900, 5e6, 5e8),
            coin("nocap", 1, 900, 5e6, Double.NaN), coin("nochange", 1, Double.NaN, 5e6, 5e8)), kraken);
        check(r.gainers.size() == 2 && r.gainers.get(0).symbol.equals("B") && r.gainers.get(1).symbol.equals("A"), "only established gainers, largest first");
        check(r.scanned == 11 && r.unlisted == 1 && r.mismatched == 2 && r.small == 5 && r.passed == 3, "counts");
        check(Movers.risks(r.gainers.get(0)).size() == 3 && Movers.risks(r.gainers.get(1)).isEmpty(), "risk labels");
        check(Movers.price(48606.2).equals("$48,606.20") && Movers.price(.00001913).equals("$0.00001913"), "price digits");
        System.out.println("Movers screening, ranking and risk labels passed.");
    }
}

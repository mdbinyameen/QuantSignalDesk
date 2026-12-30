package app.signals.cryptodesk;

import java.math.BigDecimal;
import java.math.MathContext;
import java.util.*;

/** Screens a broad coin list down to established, Kraken-listed coins and ranks those already rising. */
final class Movers {
    static final double MIN_CAP = 50_000_000, MIN_VOLUME = 1_000_000, MIN_KRAKEN_VOLUME = 100_000;
    static final double BIG_JUMP = 20;
    private static final double MIN_CHANGE = 1, PRICE_GAP = .05;

    static final class Coin {
        final String symbol, name;
        final double price, change, volume, cap;

        Coin(String symbol, String name, double price, double change, double volume, double cap) {
            this.symbol = symbol.toUpperCase(Locale.ROOT);
            this.name = name.length() > 40 ? name.substring(0, 40) + "…" : name;
            this.price = price;
            this.change = change;
            this.volume = volume;
            this.cap = cap;
        }
    }

    static final class Listing {
        final double price, volume;
        Listing(double price, double volume) { this.price = price; this.volume = volume; }
    }

    static final class Ranking {
        final List<Coin> gainers = new ArrayList<>();
        int scanned, unlisted, mismatched, small, passed;
    }

    static Ranking rank(List<Coin> coins, Map<String, Listing> kraken) {
        Ranking out = new Ranking();
        for (Coin c : coins) {
            out.scanned++;
            Listing listing = kraken.get(c.symbol);
            if (listing == null) out.unlisted++;
            // Unrelated coins share symbols, so the price must also agree before a listing counts.
            else if (!(Math.abs(listing.price / c.price - 1) <= PRICE_GAP)) out.mismatched++;
            else if (!(c.cap >= MIN_CAP) || !(c.volume >= MIN_VOLUME) || !(listing.volume >= MIN_KRAKEN_VOLUME)
                || !Double.isFinite(c.change)) out.small++;
            else {
                out.passed++;
                if (c.change >= MIN_CHANGE) out.gainers.add(c);
            }
        }
        out.gainers.sort((a, b) -> Double.compare(b.change, a.change));
        return out;
    }

    static List<String> risks(Coin c) {
        List<String> out = new ArrayList<>();
        // Measured by the research engine's single hold-out run, July 2024 to November 2026.
        if (c.change >= BIG_JUMP) out.add("Up 20% or more in a day. In our test of past jumps this size, the coin rose over the next 24 hours 39% of the time, against 46% for all coins tested. The middle result was a 3.5% loss");
        if (c.volume > c.cap) out.add("Traded more than its whole market value today, which can signal hype");
        if (c.cap < 250_000_000) out.add("Smaller coin: market value under $250 million");
        return out;
    }

    /** Low-priced coins need significant digits because fixed decimals would show them as zero. */
    static String price(double p) {
        return p >= 1 ? String.format(Locale.US, "$%,.2f", p)
            : "$" + new BigDecimal(p).round(new MathContext(4)).stripTrailingZeros().toPlainString();
    }
}

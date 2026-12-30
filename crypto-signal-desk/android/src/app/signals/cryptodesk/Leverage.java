package app.signals.cryptodesk;

import java.util.List;

/** What a leveraged position opened on every past day would have done. Paper only: there is no direction signal. */
final class Leverage {
    static final int[] LEVELS = {3, 5, 10, 20};
    /** Share of the position the exchange requires, and the cost to open and close. Funding is ignored. */
    static final double MAINTENANCE = .005, COST = .001;

    static final class Result {
        int days;
        /** Shares of past trades, 0 to 1. Lost includes wiped out. */
        double wiped, lost;
    }

    /** Adverse move that closes the position. */
    static double room(int leverage) { return 1.0 / leverage - MAINTENANCE; }

    static double exit(double price, int leverage, boolean isLong) { return price * (isLong ? 1 - room(leverage) : 1 + room(leverage)); }

    /** The candles must be gap-free. Null with fewer than 60 trades. */
    static Result test(List<SignalMath.Bar> bars, int leverage, int hold, boolean isLong) {
        Result r = new Result();
        for (int i = 0; i + hold <= bars.size(); i++) {
            double open = bars.get(i).open, end = exit(open, leverage, isLong), last = bars.get(i + hold - 1).close / open - 1;
            boolean wiped = false;
            for (int k = i; k < i + hold; k++) wiped |= isLong ? bars.get(k).low <= end : bars.get(k).high >= end;
            r.days++;
            if (wiped) r.wiped++;
            if (wiped || (isLong ? last : -last) < COST) r.lost++;
        }
        if (r.days < 60) return null;
        r.wiped /= r.days;
        r.lost /= r.days;
        return r;
    }
}

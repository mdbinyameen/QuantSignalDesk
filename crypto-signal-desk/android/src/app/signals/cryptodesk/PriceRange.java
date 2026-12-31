package app.signals.cryptodesk;

import java.util.List;

/** The range a coin should stay inside about 90% of the time. It says nothing about direction. Rules come from research/improve.py. */
final class PriceRange {
    // Constant, then weights of the last day's, week's and month's log volatility, then the multiplier.
    private static final double[] DAY = {-0.3234771918821169, 0.26978881146851025, 0.36095370360550777, 0.24052202725921892, 2.0579076403159346},
        WEEK = {0.27757992221562405, 0.165388368336466, 0.13513441068205304, 0.4355112766658463, 2.1053792452006808};

    /** Furthest log move over 1 or 7 days, using the 30 candles before `start`. NaN when it cannot be measured. */
    static double move(List<SignalMath.Bar> bars, int start, int hold) {
        if (start < 30) return Double.NaN;
        double[] w = hold == 1 ? DAY : WEEK;
        double sum = 0, day = 0, week = 0;
        for (int k = 1; k <= 30; k++) {
            SignalMath.Bar b = bars.get(start - k);
            double x = Math.log(b.high / b.low);
            sum += x * x / (4 * Math.log(2));
            if (k == 1) day = sum;
            if (k == 7) week = sum / 7;
        }
        double move = w[4] * Math.exp(w[0] + (w[1] * Math.log(day) + w[2] * Math.log(week) + w[3] * Math.log(sum / 30)) / 2);
        return move > 0 && Double.isFinite(move) ? move : Double.NaN;
    }

    /** Chance of touching a price 5% above or below the current one within 24 hours, from 0 to 1. Tested in research/chances.py. */
    static double chance(List<SignalMath.Bar> bars, boolean up) {
        double need = (up ? Math.log(1.05) : -Math.log(.95)) * DAY[4] / move(bars, bars.size(), 1);
        double[] past = up ? ChanceTable.UP_1 : ChanceTable.DOWN_1;
        if (Double.isNaN(need) || need <= past[0]) return Double.isNaN(need) ? need : 1;
        for (int i = 1; i < past.length; i++) if (need <= past[i]) return 1 - (i - 1 + (need - past[i - 1]) / (past[i] - past[i - 1])) / (past.length - 1);
        return 0;
    }

    /** How often past prices stayed inside: share from 0 to 1, then number of days. The candles must be gap-free. */
    static double[] check(List<SignalMath.Bar> bars, int hold) {
        int days = 0, inside = 0;
        for (int i = 30; i + hold <= bars.size(); i++) {
            double move = move(bars, i, hold), open = bars.get(i).open;
            if (Double.isNaN(move)) continue;
            boolean in = true;
            for (int k = i; k < i + hold; k++) in &= Math.log(bars.get(k).high / open) <= move && Math.log(open / bars.get(k).low) <= move;
            days++;
            if (in) inside++;
        }
        return new double[]{days == 0 ? Double.NaN : (double) inside / days, days};
    }
}

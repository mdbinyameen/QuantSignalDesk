package app.signals.cryptodesk;

import java.util.Arrays;
import java.util.List;

/** Indicator values for every candle, for drawing. NaN until an indicator has enough candles. Formulas match Technical and Research. */
final class Indicators {
    final double[] ema20, ema50, sma200, upper, lower, rsi, macd, signal, volume;

    Indicators(List<SignalMath.Bar> bars) {
        double[] c = Research.closes(bars), v = new double[c.length];
        for (int i = 0; i < v.length; i++) v[i] = bars.get(i).volume;
        ema20 = hide(ema(c, 20), 19);
        ema50 = hide(ema(c, 50), 49);
        sma200 = sma(c, 200);
        volume = sma(v, 20);
        double[] middle = sma(c, 20), fast = ema(c, 12), slow = ema(c, 26);
        upper = new double[c.length];
        lower = new double[c.length];
        rsi = new double[c.length];
        for (int i = 0; i < c.length; i++) {
            double sum = 0;
            for (int j = Math.max(0, i - 19); j <= i; j++) sum += (c[j] - middle[i]) * (c[j] - middle[i]);
            upper[i] = middle[i] + 2 * Math.sqrt(sum / 20);
            lower[i] = middle[i] - 2 * Math.sqrt(sum / 20);
            rsi[i] = i < 14 ? Double.NaN : Research.rsi(Arrays.copyOfRange(c, i - 14, i + 1), 14);
            fast[i] -= slow[i];
        }
        signal = hide(ema(fast, 9), 33);
        macd = hide(fast, 33);
    }

    private static double[] ema(double[] x, int n) {
        double[] out = x.clone();
        for (int i = 1; i < x.length; i++) out[i] = out[i - 1] + (x[i] - out[i - 1]) * 2 / (n + 1);
        return out;
    }

    private static double[] sma(double[] x, int n) {
        double[] out = new double[x.length];
        double sum = 0;
        for (int i = 0; i < x.length; i++) {
            sum += x[i] - (i >= n ? x[i - n] : 0);
            out[i] = i < n - 1 ? Double.NaN : sum / n;
        }
        return out;
    }

    private static double[] hide(double[] x, int first) {
        Arrays.fill(x, 0, Math.min(first, x.length), Double.NaN);
        return x;
    }
}

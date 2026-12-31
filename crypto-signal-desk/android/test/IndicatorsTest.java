package app.signals.cryptodesk;

import java.util.ArrayList;
import java.util.List;

/** The chart must draw the same values that the text of the app states. */
public final class IndicatorsTest {
    private static void check(boolean ok, String name) { if (!ok) throw new AssertionError(name); }
    private static boolean near(double a, double b) { return Math.abs(a - b) < 1e-9; }

    public static void main(String[] args) {
        List<SignalMath.Bar> bars = new ArrayList<>();
        double sum = 0;
        for (int i = 0; i < 300; i++) {
            double c = 100 + 20 * Math.sin(i / 17.0) + 3 * Math.sin(i * 1.3);
            bars.add(new SignalMath.Bar(i * Research.DAY, c, c + 1, c - 1, c, i));
            if (i >= 100) sum += c;
        }
        Indicators x = new Indicators(bars);
        Technical.Frame f = Technical.frame(bars, Research.DAY);
        int n = 299;
        check(near(x.rsi[n], f.rsi) && near(x.macd[n] - x.signal[n], f.macd), "RSI and MACD match the text");
        double close = bars.get(n).close;
        String trend = close > x.ema20[n] && x.ema20[n] > x.ema50[n] ? "Up" : close < x.ema20[n] && x.ema20[n] < x.ema50[n] ? "Down" : "Mixed";
        check(trend.equals(f.trend), "averages match the trend label");
        check(near(x.sma200[n], sum / 200) && near(x.volume[n], 289.5), "simple averages");
        double mean = 0, square = 0;
        for (int i = 280; i < 300; i++) mean += bars.get(i).close / 20;
        for (int i = 280; i < 300; i++) square += Math.pow(bars.get(i).close - mean, 2) / 20;
        check(near(x.upper[n], mean + 2 * Math.sqrt(square)) && near(x.lower[n], mean - 2 * Math.sqrt(square)), "bands");
        check(Double.isNaN(x.sma200[198]) && !Double.isNaN(x.sma200[199]) && Double.isNaN(x.ema20[18]) && Double.isNaN(x.upper[18]) && Double.isNaN(x.rsi[13]), "nothing is drawn before there is enough data");
        Indicators brief = new Indicators(bars.subList(0, 5));
        check(Double.isNaN(brief.ema20[4]) && Double.isNaN(brief.macd[4]), "short history");
        System.out.println("Chart indicators passed.");
    }
}

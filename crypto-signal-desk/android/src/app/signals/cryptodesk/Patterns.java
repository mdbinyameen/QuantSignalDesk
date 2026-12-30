package app.signals.cryptodesk;

import java.util.*;

/** Classic chart patterns on closed daily candles. Same rules as research/patterns.py; test/PatternsTest checks that they agree. */
final class Patterns {
    private static final int WING = 3;      // days on each side that confirm a swing point

    static final class Hit {
        final String name;
        final int index;
        Hit(String name, int index) { this.name = name; this.index = index; }
    }

    private final double[] o, h, l, c, v, body, usual, m10, m20, m50, m200, r, gap, volume;
    private final List<Hit> hits = new ArrayList<>();
    private final Map<String, Integer> done = new HashMap<>();

    private Patterns(List<SignalMath.Bar> bars) {
        int n = bars.size();
        o = new double[n]; h = new double[n]; l = new double[n]; c = new double[n]; v = new double[n]; body = new double[n]; gap = new double[n];
        for (int i = 0; i < n; i++) {
            SignalMath.Bar b = bars.get(i);
            o[i] = b.open; h[i] = b.high; l[i] = b.low; c[i] = b.close; v[i] = b.volume;
            body[i] = Math.abs(c[i] - o[i]);
        }
        usual = sma(body, 14); m10 = sma(c, 10); m20 = sma(c, 20); m50 = sma(c, 50); m200 = sma(c, 200); volume = sma(v, 20);
        r = rsi(c, 14);
        double fast = c[0], slow = c[0], signal = 0;
        for (int i = 1; i < n; i++) {
            fast += (c[i] - fast) * 2 / 13;
            slow += (c[i] - slow) * 2 / 27;
            signal += (fast - slow - signal) * 2 / 10;
            gap[i] = fast - slow - signal;
        }
    }

    /** Oldest first. The candles must be gap-free. */
    static List<Hit> detect(List<SignalMath.Bar> bars) {
        if (bars.size() < 60) return Collections.emptyList();
        Patterns p = new Patterns(bars);
        p.run();
        return p.hits;
    }

    /** What the pattern is, what textbooks expect and what followed in our test. */
    static String evidence(String name) {
        for (String[] s : PatternStats.ROWS) if (s[0].equals(name)) {
            boolean up = s[2].equals("1"), day = !s[5].equals("no clear effect"), week = !s[7].equals("no clear effect");
            String text = "Textbooks expect " + (up ? "a rise" : "a fall") + ". ";
            String cases = String.format(Locale.US, " (%,d cases).", Integer.parseInt(s[3]));
            if (!day && !week) return text + "Our test found no clear effect" + cases;
            return text + ((day ? s[5] : s[7]).equals("worked") ? "Our test agrees: " : "Our test found the opposite: ") + (day ? s[4] : s[6])
                + "% did better than the middle coin over the next " + (day ? "day" : "7 days") + cases;
        }
        throw new IllegalArgumentException(name);
    }

    static String title(String name) {
        for (String[] s : PatternStats.ROWS) if (s[0].equals(name)) return s[1];
        throw new IllegalArgumentException(name);
    }

    /** Weak: the test says coins lagged after it, whatever the textbook says. */
    static boolean weak(String name) {
        for (String[] s : PatternStats.ROWS) if (s[0].equals(name)) {
            String expected = s[2].equals("1") ? "opposite" : "worked";
            return s[5].equals(expected) || s[7].equals(expected);
        }
        return false;
    }

    /** Busiest price of the last 60 days, then the low and high of the area holding 70% of volume. */
    static double[] profile(List<SignalMath.Bar> bars) {
        Patterns p = new Patterns(bars);
        return valueArea(p.h, p.l, p.v, bars.size() - 60, bars.size());
    }

    private void add(boolean yes, String name, int t) { if (yes) hits.add(new Hit(name, t)); }

    private void run() {
        List<Integer> highs = new ArrayList<>(), lows = new ArrayList<>();
        for (int t = 20; t < c.length; t++) {
            int p = t - 1, q = t - 2, before = swing(p), old = swing(t - 3);
            double span = h[t] - l[t], upper = h[t] - Math.max(o[t], c[t]), lower = Math.min(o[t], c[t]) - l[t], middle = (o[p] + c[p]) / 2;
            if (span > 0) {
                if (body[t] <= .1 * span) { add(before == 1, "doji_after_rise", t); add(before == -1, "doji_after_fall", t); }
                else if (lower >= 2 * body[t] && upper <= .1 * span) { add(before == -1, "hammer", t); add(before == 1, "hanging_man", t); }
                else if (upper >= 2 * body[t] && lower <= .1 * span) { add(before == -1, "inverted_hammer", t); add(before == 1, "shooting_star", t); }
            }
            boolean green = c[t] > o[t], greenP = c[p] > o[p], greenQ = c[q] > o[q], big = body[p] > usual[p], inside = big && body[t] > 0 && body[t] <= .5 * body[p];
            if (green && !greenP && before == -1) {
                add(c[t] >= o[p] && body[t] > body[p] && body[p] > 0, "bullish_engulfing", t);
                add(big && c[t] > middle && c[t] < o[p], "piercing_line", t);
                add(inside, "bullish_harami", t);
            }
            if (!green && greenP && before == 1) {
                add(c[t] <= o[p] && body[t] > body[p], "bearish_engulfing", t);
                add(big && c[t] > o[p] && c[t] < middle, "dark_cloud", t);
                add(inside, "bearish_harami", t);
            }
            boolean small = body[q] > usual[q] && body[p] < .3 * body[q];
            add(small && !greenQ && green && c[t] > (o[q] + c[q]) / 2 && old == -1, "morning_star", t);
            add(small && greenQ && !green && c[t] < (o[q] + c[q]) / 2 && old == 1, "evening_star", t);
            boolean soldiers = old == -1, crows = old == 1;
            for (int i = q; i <= t; i++) {
                boolean strong = body[i] > .7 * usual[i];
                soldiers &= strong && c[i] > o[i] && h[i] - Math.max(o[i], c[i]) <= .25 * (h[i] - l[i]);
                crows &= strong && !(c[i] > o[i]) && Math.min(o[i], c[i]) - l[i] <= .25 * (h[i] - l[i]);
            }
            add(soldiers, "white_soldiers", t);
            add(crows, "black_crows", t);
            if (t > 20) {
                String busy = v[t] >= 1.5 * volume[p] ? "_volume" : "";
                add(c[t] > max(h, t - 20, t) && !(c[p] > max(h, t - 21, p)), "breakout_up" + busy, t);
                add(c[t] < min(l, t - 20, t) && !(c[p] < min(l, t - 21, p)), "breakout_down" + busy, t);
            }
            if (t >= 200) {
                add(m50[t] > m200[t] && m50[p] <= m200[p], "golden_cross", t);
                add(m50[t] < m200[t] && m50[p] >= m200[p], "death_cross", t);
            }
            add(r[t] < 30 && r[p] >= 30, "rsi_oversold", t);
            add(r[t] > 70 && r[p] <= 70, "rsi_overbought", t);
            if (t >= 22) {
                double floor = min(l, t - 22, q), ceiling = max(h, t - 22, q);
                add(min(l, q, t + 1) < floor && c[p] <= floor && c[t] > floor, "spring", t);
                add(max(h, q, t + 1) > ceiling && c[p] >= ceiling && c[t] < ceiling, "upthrust", t);
            }
            if (t >= 60) {
                add(gap[t] > 0 && gap[p] <= 0, "macd_up", t);
                add(gap[t] < 0 && gap[p] >= 0, "macd_down", t);
                double[] area = valueArea(h, l, v, t - 60, t);
                add(c[t] > area[2] && c[p] <= area[2], "value_up", t);
                add(c[t] < area[1] && c[p] >= area[1], "value_down", t);
                add(m50[t] > m50[t - 10] && c[t] > m50[t] && c[p] < m20[p] && c[t] > m20[t], "pullback_up", t);
                add(m50[t] < m50[t - 10] && c[t] < m50[t] && c[p] > m20[p] && c[t] < m20[t], "pullback_down", t);
            }
            if (t >= 78) {
                add(c[t] > cloud(t, true) && c[p] <= cloud(p, true), "cloud_up", t);
                add(c[t] < cloud(t, false) && c[p] >= cloud(p, false), "cloud_down", t);
            }
            // A swing point is known only WING days later.
            int k = t - WING;
            if (h[k] == max(h, k - WING, t + 1) && (highs.isEmpty() || k - highs.get(highs.size() - 1) > WING)) {
                if (!highs.isEmpty()) { int a = highs.get(highs.size() - 1); add(k - a <= 60 && h[k] > h[a] && r[k] < r[a] - 3, "bearish_divergence", t); }
                highs.add(k);
            }
            if (l[k] == min(l, k - WING, t + 1) && (lows.isEmpty() || k - lows.get(lows.size() - 1) > WING)) {
                if (!lows.isEmpty()) { int a = lows.get(lows.size() - 1); add(k - a <= 60 && l[k] < l[a] && r[k] > r[a] + 3, "bullish_divergence", t); }
                lows.add(k);
            }
            twice("double_top", highs, true, t);
            twice("double_bottom", lows, false, t);
            shoulders("head_shoulders", highs, true, t);
            shoulders("inverse_shoulders", lows, false, t);
        }
    }

    private void twice(String name, List<Integer> points, boolean top, int t) {
        int n = points.size();
        if (n < 2) return;
        int a = points.get(n - 2), b = points.get(n - 1);
        double[] edge = top ? h : l;
        double neck = top ? min(l, a, b + 1) : max(h, a, b + 1);
        double deep = top ? Math.min(edge[a], edge[b]) / neck - 1 : 1 - Math.max(edge[a], edge[b]) / neck;
        if (b - a >= 10 && b - a <= 60 && t - b <= 30 && Math.abs(edge[a] / edge[b] - 1) <= .03 && deep >= .08 && (top ? c[t] < neck : c[t] > neck)) once(name, b, t);
    }

    private void shoulders(String name, List<Integer> points, boolean top, int t) {
        int n = points.size();
        if (n < 3) return;
        int a = points.get(n - 3), m = points.get(n - 2), b = points.get(n - 1), sign = top ? 1 : -1;
        double[] edge = top ? h : l;
        double neck = top ? min(l, a, b + 1) : max(h, a, b + 1);
        if (sign * (edge[m] / edge[a] - 1) >= .03 && sign * (edge[m] / edge[b] - 1) >= .03 && b - a <= 90 && t - b <= 30
            && Math.abs(edge[a] / edge[b] - 1) <= .05 && (top ? c[t] < neck : c[t] > neck)) once(name, b, t);
    }

    private void once(String name, int point, int t) {
        Integer last = done.put(name, point);
        add(last == null || last != point, name, t);
    }

    private int swing(int t) {
        return t < 9 ? 0 : c[t] < m10[t] && c[t] < c[t - 5] ? -1 : c[t] > m10[t] && c[t] > c[t - 5] ? 1 : 0;
    }

    private double centre(int t, int n) { return (max(h, t - n + 1, t + 1) + min(l, t - n + 1, t + 1)) / 2; }

    private double cloud(int t, boolean top) {
        double a = (centre(t - 26, 9) + centre(t - 26, 26)) / 2, b = centre(t - 26, 52);
        return top ? Math.max(a, b) : Math.min(a, b);
    }

    /** Volume by price over [from, to): busiest price, then the low and high of the area holding 70% of volume. */
    static double[] valueArea(double[] h, double[] l, double[] v, int from, int to) {
        final int bins = 24;
        double low = min(l, from, to), high = max(h, from, to), step = (high - low) / bins, sum = 0;
        if (!(high > low)) return new double[]{low, low, high};
        double[] total = new double[bins];
        for (int t = from; t < to; t++) {
            int i = Math.min(bins - 1, (int) ((l[t] - low) / step)), j = Math.min(bins - 1, (int) ((h[t] - low) / step));
            for (int k = i; k <= j; k++) total[k] += v[t] / (j - i + 1);
        }
        int poc = 0;
        for (int k = 0; k < bins; k++) { sum += total[k]; if (total[k] > total[poc]) poc = k; }
        int i = poc, j = poc;
        double inside = total[poc];
        while (inside < .7 * sum && (i > 0 || j < bins - 1)) {
            double below = i > 0 ? total[i - 1] : -1, above = j < bins - 1 ? total[j + 1] : -1;
            if (above >= below) { j++; inside += above; } else { i--; inside += below; }
        }
        return new double[]{low + (poc + .5) * step, low + i * step, low + (j + 1) * step};
    }

    private static double max(double[] x, int from, int to) { double m = x[from]; for (int i = from; i < to; i++) m = Math.max(m, x[i]); return m; }
    private static double min(double[] x, int from, int to) { double m = x[from]; for (int i = from; i < to; i++) m = Math.min(m, x[i]); return m; }

    private static double[] sma(double[] x, int n) {
        double[] out = new double[x.length];
        for (int i = 0; i < x.length; i++) {
            double sum = 0;
            if (i >= n - 1) for (int k = i - n + 1; k <= i; k++) sum += x[k];
            out[i] = i >= n - 1 ? sum / n : Double.NaN;
        }
        return out;
    }

    private static double[] rsi(double[] c, int n) {
        double[] out = new double[c.length];
        Arrays.fill(out, Double.NaN);
        double up = 0, down = 0;
        for (int i = 1; i < c.length; i++) {
            double m = c[i] - c[i - 1], a = Math.max(m, 0), b = Math.max(-m, 0);
            up = i <= n ? up + a / n : (up * (n - 1) + a) / n;
            down = i <= n ? down + b / n : (down * (n - 1) + b) / n;
            if (i >= n) out[i] = up + down == 0 ? 50 : 100 * up / (up + down);
        }
        return out;
    }
}

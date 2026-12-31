package app.signals.cryptodesk;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.graphics.Path;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/** Closed candles with indicators. Tap or drag sideways to read one candle. */
final class CandleChart extends View {
    interface Inspection { void onCandle(SignalMath.Bar candle); }

    static final int AVERAGES = 1, BANDS = 2, VOLUME = 4, RSI = 8, MACD = 16;
    private static final int SHOWN = 60, SMALL = 20;
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("MMM d", Locale.US).withZone(ZoneOffset.UTC),
        MONTH = DateTimeFormatter.ofPattern("MMM yyyy", Locale.US).withZone(ZoneOffset.UTC), LONG = DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.US).withZone(ZoneOffset.UTC), HOUR = DateTimeFormatter.ofPattern("MMM d, HH:mm 'UTC'", Locale.US).withZone(ZoneOffset.UTC);

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Inspection inspection;
    private final boolean small;
    private final float d, letter;
    private final List<Float> labels = new ArrayList<>();
    private List<SignalMath.Bar> bars = Collections.emptyList();
    private Indicators values;
    private int first, selected = -1, show = AVERAGES | VOLUME | RSI | MACD;
    private double price = Double.NaN, day = Double.NaN, week = Double.NaN;
    private boolean pinned, dragging;
    private float downX, downY, left, right, end, step;

    CandleChart(Context context, Inspection inspection) { this(context, inspection, false); }

    private CandleChart(Context context, Inspection inspection, boolean small) {
        super(context);
        this.inspection = inspection;
        this.small = small;
        d = getResources().getDisplayMetrics().density;
        letter = 12 * d * Math.min(1.3f, getResources().getConfiguration().fontScale);
        setFocusable(!small);
        setClickable(!small);
    }

    /** Candles only, for a list row. The row itself takes the tap. */
    static CandleChart small(Context context, List<SignalMath.Bar> bars) {
        CandleChart chart = new CandleChart(context, bar -> {}, true);
        chart.show = 0;
        chart.update(bars);
        chart.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        return chart;
    }

    /** Which indicators to draw, the live price, and the normal move for 1 and 7 days in log price. NaN leaves a part out. */
    void options(int show, double price, double day, double week) {
        this.show = show;
        this.price = price;
        this.day = day;
        this.week = week;
        requestLayout();
        invalidate();
    }

    void update(List<SignalMath.Bar> source) {
        long keep = selectedTime();
        bars = source;
        values = small || source.isEmpty() ? null : new Indicators(source);
        first = Math.max(0, source.size() - (small ? SMALL : SHOWN));
        select(keep);
    }

    /** Time of the candle the reader picked, or -1. */
    long selectedTime() { return selected < 0 || !pinned ? -1 : bars.get(selected).time; }

    void select(long time) {
        selected = bars.size() - 1;
        pinned = false;
        for (int i = first; i < bars.size(); i++) if (bars.get(i).time == time) { selected = i; pinned = true; }
        announce();
    }

    private void announce() {
        if (!small) setContentDescription("Candle chart. " + reading());
        inspection.onCandle(selected < 0 ? null : bars.get(selected));
        invalidate();
    }

    /** The selected candle and its indicators in words. */
    String reading() {
        if (selected < 0) return "Closed candles appear after the first update.";
        SignalMath.Bar b = bars.get(selected);
        long gap = bars.size() < 2 ? Research.DAY : bars.get(1).time - bars.get(0).time;
        Instant time = Instant.ofEpochSecond(b.time);
        StringBuilder out = new StringBuilder(gap > Research.DAY ? "Week from " + LONG.format(time) : gap == Research.DAY ? LONG.format(time) : HOUR.format(time));
        out.append("\nOpen ").append(Movers.price(b.open)).append("   High ").append(Movers.price(b.high)).append("\nLow ").append(Movers.price(b.low)).append("   Close ").append(Movers.price(b.close));
        if (on(VOLUME) && values.volume[selected] > 0) out.append(String.format(Locale.US, "\nVolume %.1f times normal", b.volume / values.volume[selected]));
        if (on(RSI) && !Double.isNaN(values.rsi[selected])) {
            double r = values.rsi[selected];
            out.append("\nRSI ").append(Math.round(r)).append(r >= 70 ? ", rose fast" : r <= 30 ? ", fell fast" : ", normal");
        }
        if (on(MACD) && !Double.isNaN(values.signal[selected])) out.append("\nMACD ").append(values.macd[selected] > values.signal[selected] ? "above its signal, momentum is up" : "below its signal, momentum is down");
        return out.toString();
    }

    private boolean on(int part) { return (show & part) != 0; }

    @Override protected void onMeasure(int width, int height) {
        if (small) super.onMeasure(width, height);
        else setMeasuredDimension(MeasureSpec.getSize(width), (int) (letter * 3 + d * (240 + (on(RSI) ? 78 : 0) + (on(MACD) ? 78 : 0))));
    }

    @Override protected void onDraw(Canvas canvas) {
        int n = bars.size() - first;
        if (n < 1) return;
        paint.setTextSize(letter);
        boolean fan = !small && !Double.isNaN(day) && !Double.isNaN(week);
        double last = bars.get(bars.size() - 1).close, low = Double.MAX_VALUE, high = 0;
        for (int i = first; i < bars.size(); i++) {
            low = Math.min(low, bars.get(i).low);
            high = Math.max(high, bars.get(i).high);
            if (on(BANDS) && !Double.isNaN(values.upper[i])) { low = Math.min(low, values.lower[i]); high = Math.max(high, values.upper[i]); }
        }
        if (fan) { low = Math.min(low, last * Math.exp(-week)); high = Math.max(high, last * Math.exp(week)); }
        if (!Double.isNaN(price)) { low = Math.min(low, price); high = Math.max(high, price); }
        if (high <= low) high = low * 1.001;
        left = small ? 0 : 2 * d;
        right = getWidth() - (small ? 0 : Math.max(paint.measureText(Movers.price(high)), paint.measureText(Movers.price(low))) + 8 * d);
        end = fan ? left + (right - left) * .82f : right;
        step = (end - left) / n;
        if (step <= 0) return;
        float top = small ? d : letter * 1.8f, bottom = small ? getHeight() - d : top + 240 * d - letter * .8f;
        labels.clear();
        if (!small) {
            if (fan) fan(canvas, last, low, high, top, bottom);
            if (!Double.isNaN(price)) {
                float y = y(price, low, high, top, bottom);
                stroke(R.color.accent, 1, true);
                canvas.drawLine(left, y, right, y, paint);
                label(canvas, price, y, R.color.accent);
            }
            if (fan) {
                label(canvas, last * Math.exp(week), y(last * Math.exp(week), low, high, top, bottom), SignalWidget.INK);
                label(canvas, last * Math.exp(-week), y(last * Math.exp(-week), low, high, top, bottom), SignalWidget.INK);
            }
            for (int i = 0; i <= 4; i++) {
                float y = top + (bottom - top) * i / 4;
                rule(canvas, y);
                label(canvas, high - (high - low) * i / 4, y, SignalWidget.TEXT);
            }
            if (on(VOLUME)) volume(canvas, bottom);
        }
        if (on(BANDS)) {
            line(canvas, values.upper, low, high, top, bottom, SignalWidget.TEXT, true);
            line(canvas, values.lower, low, high, top, bottom, SignalWidget.TEXT, true);
        }
        paint.setStyle(Paint.Style.FILL);
        for (int i = first; i < bars.size(); i++) {
            SignalMath.Bar bar = bars.get(i);
            float x = x(i), a = y(bar.open, low, high, top, bottom), b = y(bar.close, low, high, top, bottom), half = Math.max(step * .32f, .5f * d);
            paint.setColor(getContext().getColor(bar.close >= bar.open ? SignalWidget.GREEN : SignalWidget.RED));
            paint.setStrokeWidth(small ? .75f * d : d);
            canvas.drawLine(x, y(bar.high, low, high, top, bottom), x, y(bar.low, low, high, top, bottom), paint);
            canvas.drawRect(x - half, Math.min(a, b), x + half, Math.max(Math.min(a, b) + d, Math.max(a, b)), paint);
        }
        if (small) return;
        canvas.save();
        canvas.clipRect(left, top, right, bottom);
        if (on(AVERAGES)) {
            line(canvas, values.ema20, low, high, top, bottom, R.color.accent, false);
            line(canvas, values.ema50, low, high, top, bottom, SignalWidget.AMBER, false);
            line(canvas, values.sma200, low, high, top, bottom, R.color.violet, false);
        }
        canvas.restore();
        legend(canvas);
        float next = bottom;
        if (on(RSI)) next = rsi(canvas, next);
        if (on(MACD)) next = macd(canvas, next);
        dates(canvas, next, fan);
        if (pinned) {
            stroke(SignalWidget.INK, 1, false);
            canvas.drawLine(x(selected), top, x(selected), next, paint);
        }
    }

    private void fan(Canvas canvas, double last, double low, double high, float top, float bottom) {
        float now = y(last, low, high, top, bottom), turn = end + (right - end) / 7;
        Path shade = new Path();
        shade.moveTo(end, now);
        shade.quadTo(turn, y(last * Math.exp(day), low, high, top, bottom), right, y(last * Math.exp(week), low, high, top, bottom));
        shade.lineTo(right, y(last * Math.exp(-week), low, high, top, bottom));
        shade.quadTo(turn, y(last * Math.exp(-day), low, high, top, bottom), end, now);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(getContext().getColor(R.color.fill));
        canvas.drawPath(shade, paint);
    }

    /** Volume shares the foot of the price panel, faint enough to read the candles over it. */
    private void volume(Canvas canvas, float bottom) {
        double most = 0;
        for (int i = first; i < bars.size(); i++) most = Math.max(most, bars.get(i).volume);
        if (most <= 0) return;
        paint.setStyle(Paint.Style.FILL);
        for (int i = first; i < bars.size(); i++) {
            paint.setColor(getContext().getColor(bars.get(i).close >= bars.get(i).open ? SignalWidget.GREEN : SignalWidget.RED));
            paint.setAlpha(60);
            canvas.drawRect(x(i) - step * .4f, bottom - (float) (bars.get(i).volume / most) * 44 * d, x(i) + step * .4f, bottom, paint);
        }
    }

    private void legend(Canvas canvas) {
        float x = left, y = letter;
        paint.setStyle(Paint.Style.FILL);
        if (on(AVERAGES)) {
            x = word(canvas, "Averages:", x, y, SignalWidget.TEXT);
            x = word(canvas, "20", x, y, R.color.accent);
            x = word(canvas, "50", x, y, SignalWidget.AMBER);
            if (!Double.isNaN(values.sma200[bars.size() - 1])) x = word(canvas, "200", x, y, R.color.violet);
            x += 6 * d;
        }
        if (on(BANDS)) x = word(canvas, "Bands: dashed", x, y, SignalWidget.TEXT);
    }

    private float word(Canvas canvas, String text, float x, float y, int color) {
        paint.setTextAlign(Paint.Align.LEFT);
        paint.setColor(getContext().getColor(color));
        paint.setFakeBoldText(color != SignalWidget.TEXT);
        canvas.drawText(text, x, y, paint);
        x += paint.measureText(text) + 7 * d;
        paint.setFakeBoldText(false);
        return x;
    }

    private float rsi(Canvas canvas, float above) {
        float head = above + 8 * d + letter, top = head + 5 * d, bottom = above + 78 * d;
        word(canvas, "RSI", left, head, SignalWidget.INK);
        labels.clear();
        for (int level : new int[]{70, 30}) {
            float y = y(level, 0, 100, top, bottom);
            rule(canvas, y);
            tag(canvas, level + "", y, SignalWidget.TEXT);
        }
        line(canvas, values.rsi, 0, 100, top, bottom, R.color.accent, false);
        return bottom;
    }

    private float macd(Canvas canvas, float above) {
        float head = above + 8 * d + letter, top = head + 5 * d, bottom = above + 78 * d;
        word(canvas, "signal", word(canvas, "MACD", left, head, R.color.accent), head, SignalWidget.AMBER);
        double most = 0;
        for (int i = first; i < bars.size(); i++) if (!Double.isNaN(values.signal[i]))
            most = Math.max(most, Math.max(Math.abs(values.macd[i]), Math.max(Math.abs(values.signal[i]), Math.abs(values.macd[i] - values.signal[i]))));
        if (most <= 0) return bottom;
        float zero = y(0, -most, most, top, bottom);
        rule(canvas, zero);
        labels.clear();
        tag(canvas, "0", zero, SignalWidget.TEXT);
        paint.setStyle(Paint.Style.FILL);
        for (int i = first; i < bars.size(); i++) if (!Double.isNaN(values.signal[i])) {
            double gap = values.macd[i] - values.signal[i];
            float y = y(gap, -most, most, top, bottom);
            paint.setColor(getContext().getColor(gap >= 0 ? SignalWidget.GREEN : SignalWidget.RED));
            paint.setAlpha(90);
            canvas.drawRect(x(i) - step * .32f, Math.min(y, zero), x(i) + step * .32f, Math.max(y, zero), paint);
        }
        line(canvas, values.macd, -most, most, top, bottom, R.color.accent, false);
        line(canvas, values.signal, -most, most, top, bottom, SignalWidget.AMBER, false);
        return bottom;
    }

    private void dates(Canvas canvas, float above, boolean fan) {
        float y = above + 4 * d + letter;
        DateTimeFormatter form = bars.size() > 1 && bars.get(1).time - bars.get(0).time > Research.DAY ? MONTH : DAY;
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(getContext().getColor(SignalWidget.TEXT));
        paint.setTextAlign(Paint.Align.LEFT);
        canvas.drawText(form.format(Instant.ofEpochSecond(bars.get(first).time)), left, y, paint);
        paint.setTextAlign(Paint.Align.CENTER);
        canvas.drawText(form.format(Instant.ofEpochSecond(bars.get((first + bars.size() - 1) / 2).time)), (left + end) / 2, y, paint);
        paint.setTextAlign(Paint.Align.RIGHT);
        canvas.drawText(fan ? "next 7 days" : form.format(Instant.ofEpochSecond(bars.get(bars.size() - 1).time)), fan ? getWidth() : right, y, paint);
    }

    private void rule(Canvas canvas, float y) {
        stroke(SignalWidget.RULE, 1, false);
        canvas.drawLine(left, y, right, y, paint);
    }

    private void label(Canvas canvas, double value, float y, int color) { tag(canvas, Movers.price(value), y, color); }

    /** Labels are drawn in order of importance. One that would cover an earlier label is left out. */
    private void tag(Canvas canvas, String text, float y, int color) {
        for (float used : labels) if (Math.abs(used - y) < letter * 1.15f) return;
        labels.add(y);
        paint.setStyle(Paint.Style.FILL);
        paint.setTextAlign(Paint.Align.LEFT);
        paint.setColor(getContext().getColor(color));
        canvas.drawText(text, right + 6 * d, y + letter * .35f, paint);
    }

    private void line(Canvas canvas, double[] x, double low, double high, float top, float bottom, int color, boolean dashed) {
        Path path = new Path();
        boolean started = false;
        for (int i = first; i < bars.size(); i++) if (!Double.isNaN(x[i])) {
            float y = y(x[i], low, high, top, bottom);
            if (started) path.lineTo(x(i), y); else path.moveTo(x(i), y);
            started = true;
        }
        stroke(color, 1.5f, dashed);
        canvas.drawPath(path, paint);
        paint.setPathEffect(null);
        paint.setStyle(Paint.Style.FILL);
    }

    private void stroke(int color, float width, boolean dashed) {
        paint.setStyle(Paint.Style.STROKE);
        paint.setColor(getContext().getColor(color));
        paint.setStrokeWidth(width * d);
        paint.setPathEffect(dashed ? new DashPathEffect(new float[]{4 * d, 3 * d}, 0) : null);
    }

    private float x(int i) { return left + step * (i - first + .5f); }

    private static float y(double value, double low, double high, float top, float bottom) {
        return bottom - (float) ((value - low) / (high - low)) * (bottom - top);
    }

    @Override public boolean onTouchEvent(MotionEvent event) {
        if (small || bars.isEmpty()) return false;
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downX = event.getX();
                downY = event.getY();
                dragging = false;
                return true;
            case MotionEvent.ACTION_MOVE:
                float across = Math.abs(event.getX() - downX);
                // Up and down still scrolls the page.
                if (!dragging && across > ViewConfiguration.get(getContext()).getScaledTouchSlop() && across > Math.abs(event.getY() - downY)) {
                    dragging = true;
                    getParent().requestDisallowInterceptTouchEvent(true);
                }
                if (dragging) pick(event.getX());
                return true;
            case MotionEvent.ACTION_UP:
                pick(event.getX());
                performClick();
                return true;
            default:
                return true;
        }
    }

    private void pick(float x) {
        if (step <= 0) return;
        selected = Math.max(first, Math.min(bars.size() - 1, first + (int) ((x - left) / step)));
        pinned = true;
        announce();
    }

    @Override public boolean performClick() {
        super.performClick();
        return true;
    }
}

package app.signals.cryptodesk;

import android.content.Context;
import android.graphics.*;
import android.view.View;
import java.util.List;

/** Closing prices as one line. With a range, the line opens into a fan that shows where the price normally stays over the next 7 days. */
final class PriceLine extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final List<SignalMath.Bar> bars;
    private final double day, week;
    private final boolean fan;

    /** Moves are in log price. NaN draws the plain line. */
    PriceLine(Context context, List<SignalMath.Bar> source, int days, double day, double week) {
        super(context);
        bars = source.subList(Math.max(0, source.size() - days), source.size());
        this.day = day;
        this.week = week;
        fan = !Double.isNaN(day) && !Double.isNaN(week);
    }

    @Override protected void onDraw(Canvas canvas) {
        if (bars.size() < 2) return;
        float d = getResources().getDisplayMetrics().density, text = 12 * d * Math.min(1.3f, getResources().getConfiguration().fontScale);
        float top = fan ? text + 6 * d : 3 * d, bottom = getHeight() - top, end = fan ? getWidth() * .76f : getWidth() - 2 * d;
        double last = bars.get(bars.size() - 1).close, low = last, high = last;
        for (SignalMath.Bar b : bars) { low = Math.min(low, b.close); high = Math.max(high, b.close); }
        if (fan) { low = Math.min(low, last * Math.exp(-week)); high = Math.max(high, last * Math.exp(week)); }
        double span = Math.max(high - low, high * 1e-6);
        Path line = new Path();
        for (int i = 0; i < bars.size(); i++) {
            float x = end * i / (bars.size() - 1), y = y(bars.get(i).close, low, span, top, bottom);
            if (i == 0) line.moveTo(x, y); else line.lineTo(x, y);
        }
        float now = y(last, low, span, top, bottom);
        if (fan) {
            float right = getWidth(), step = (right - end) / 7;
            float up = y(last * Math.exp(week), low, span, top, bottom), down = y(last * Math.exp(-week), low, span, top, bottom);
            Path shade = new Path();
            shade.moveTo(end, now);
            shade.quadTo(end + step, y(last * Math.exp(day), low, span, top, bottom), right, up);
            shade.lineTo(right, down);
            shade.quadTo(end + step, y(last * Math.exp(-day), low, span, top, bottom), end, now);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(getContext().getColor(R.color.fill));
            canvas.drawPath(shade, paint);
            paint.setTextSize(text);
            paint.setTextAlign(Paint.Align.RIGHT);
            paint.setColor(getContext().getColor(SignalWidget.TEXT));
            canvas.drawText(Movers.price(last * Math.exp(week)), right, up - 5 * d, paint);
            canvas.drawText(Movers.price(last * Math.exp(-week)), right, down + text + 1 * d, paint);
        }
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth((fan ? 2 : 1.5f) * d);
        paint.setStrokeJoin(Paint.Join.ROUND);
        paint.setColor(getContext().getColor(fan ? R.color.accent : SignalWidget.TEXT));
        canvas.drawPath(line, paint);
        if (fan) {
            paint.setStyle(Paint.Style.FILL);
            canvas.drawCircle(end, now, 4.5f * d, paint);
        }
    }

    private static float y(double value, double low, double span, float top, float bottom) { return bottom - (float) ((value - low) / span) * (bottom - top); }
}

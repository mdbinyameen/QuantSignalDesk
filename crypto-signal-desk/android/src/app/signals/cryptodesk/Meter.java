package app.signals.cryptodesk;

import android.content.Context;
import android.graphics.*;
import android.view.View;

/** One bar from 0 to 1: either a dot at a value, or a filled length with a tick at the limit. */
final class Meter extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float value, limit;
    private final int color;

    /** Pass NaN as the limit to draw a dot. */
    Meter(Context context, double value, double limit, int color) {
        super(context);
        this.value = (float) Math.max(0, Math.min(1, value));
        this.limit = (float) Math.min(1, limit);
        this.color = color;
    }

    @Override protected void onDraw(Canvas canvas) {
        float d = getResources().getDisplayMetrics().density, r = 4 * d, y = getHeight() / 2f, w = getWidth();
        paint.setColor(getContext().getColor(SignalWidget.RULE));
        canvas.drawRoundRect(0, y - r, w, y + r, r, r, paint);
        paint.setColor(getContext().getColor(color));
        if (Float.isNaN(limit)) {
            canvas.drawCircle(Math.max(8 * d, Math.min(w - 8 * d, value * w)), y, 8 * d, paint);
            return;
        }
        canvas.drawRoundRect(0, y - r, Math.max(2 * r, value * w), y + r, r, r, paint);
        paint.setColor(getContext().getColor(SignalWidget.INK));
        float x = Math.max(d, Math.min(w - d, limit * w));
        canvas.drawRect(x - d, y - 10 * d, x + d, y + 10 * d, paint);
    }
}

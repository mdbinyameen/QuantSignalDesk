package app.signals.cryptodesk;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.MotionEvent;
import android.view.View;
import java.util.*;

/** Order size by distance from the price (rows) and exchange (columns). Tap a cell for its amount. */
final class HeatMap extends View {
    interface Pick { void onPick(String text); }

    private static final int ROWS = 2 * Depth.SIDE;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final double[][] cells = new double[Venues.NAMES.length][ROWS];
    private final Pick pick;
    private final double mid;
    private double top;

    HeatMap(Context context, List<Depth.Book> books, Pick pick) {
        super(context);
        this.pick = pick;
        mid = Depth.mid(books);
        List<Double> all = new ArrayList<>();
        for (double[] column : cells) Arrays.fill(column, Double.NaN);
        for (Depth.Book b : books) for (int r = 0; r < ROWS; r++) {
            double x = Depth.cell(b, r);
            cells[Arrays.asList(Venues.NAMES).indexOf(b.venue)][r] = x;
            if (!Double.isNaN(x)) all.add(x);
        }
        Collections.sort(all);
        // One giant order would wash out everything else, so the strongest colour starts at the 95th percentile.
        top = all.isEmpty() ? 1 : Math.max(1, all.get((int) (.95 * (all.size() - 1))));
        setContentDescription("Heatmap of order size by exchange and distance from the price. The largest walls are listed below as text.");
        setClickable(true);
    }

    private float left() { return 62 * density(); }
    private float head() { return 22 * density(); }
    private float density() { return getResources().getDisplayMetrics().density; }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float d = density(), w = (getWidth() - left()) / cells.length, h = (getHeight() - head()) / ROWS;
        paint.setTextSize(11 * d);
        for (int c = 0; c < cells.length; c++) {
            paint.setColor(getContext().getColor(SignalWidget.TEXT));
            paint.setTextAlign(Paint.Align.CENTER);
            canvas.drawText(Venues.SHORT[c], left() + (c + .5f) * w, head() - 8 * d, paint);
            for (int r = 0; r < ROWS; r++) {
                float x = left() + c * w, y = head() + r * h;
                if (Double.isNaN(cells[c][r])) {
                    paint.setColor(getContext().getColor(SignalWidget.RULE));
                    canvas.drawCircle(x + w / 2, y + h / 2, 1.2f * d, paint);
                    continue;
                }
                paint.setColor(getContext().getColor(r < Depth.SIDE ? SignalWidget.RED : SignalWidget.GREEN));
                paint.setAlpha((int) (18 + 237 * Math.sqrt(Math.min(1, cells[c][r] / top))));
                canvas.drawRect(x + d, y + d, x + w - d, y + h - d, paint);
                paint.setAlpha(255);
            }
        }
        paint.setTextAlign(Paint.Align.LEFT);
        paint.setColor(getContext().getColor(SignalWidget.TEXT));
        for (int r = 0; r < ROWS; r += r == Depth.SIDE - 1 ? 1 : 3)
            canvas.drawText(String.format(Locale.US, "%+.1f%%", 100 * edge(r)), 0, head() + (r + .5f) * h + 4 * d, paint);
        paint.setColor(getContext().getColor(SignalWidget.INK));
        canvas.drawRect(0, head() + Depth.SIDE * h - d / 2, getWidth(), head() + Depth.SIDE * h + d / 2, paint);
    }

    /** The row's edge farthest from the price. */
    private static double edge(int row) { return Depth.STEP * (row < Depth.SIDE ? Depth.SIDE - row : Depth.SIDE - 1 - row); }

    @Override public boolean onTouchEvent(MotionEvent event) {
        if (event.getActionMasked() == MotionEvent.ACTION_UP) {
            int c = (int) ((event.getX() - left()) / (getWidth() - left()) * cells.length), r = (int) ((event.getY() - head()) / (getHeight() - head()) * ROWS);
            if (event.getX() >= left() && event.getY() >= head() && c < cells.length && r < ROWS) {
                double x = cells[c][r];
                pick.onPick(Venues.NAMES[c] + ", up to " + String.format(Locale.US, "%+.1f%%", 100 * edge(r)) + " (about " + Movers.price(mid * (1 + edge(r))) + "): "
                    + (Double.isNaN(x) ? "not covered by this feed" : String.format(Locale.US, "$%,.0f of %s orders", x, r < Depth.SIDE ? "sell" : "buy")));
            }
            performClick();
        }
        return event.getActionMasked() != MotionEvent.ACTION_CANCEL;
    }

    @Override public boolean performClick() {
        super.performClick();
        return true;
    }
}

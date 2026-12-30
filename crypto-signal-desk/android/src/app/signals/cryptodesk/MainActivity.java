package app.signals.cryptodesk;

import android.appwidget.AppWidgetManager;
import android.content.ComponentName;
import android.os.Bundle;
import android.widget.*;

/** Settings for the home screen widget. */
public final class MainActivity extends DeskScreen {
    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        LinearLayout root = page("Home screen widget");
        text(root, "The widget shows one coin's price and its recent candles. Tap the price or the chart to open that coin in the app.", 16, SignalWidget.INK, false);
        Spinner coin = picker(root, "Coin", Market.COINS, Market.coin(this));
        Spinner frame = picker(root, "Each candle covers", new String[]{"15 minutes", "1 hour", "4 hours", "1 day"}, Market.frame(this));
        TextView status = note(root, "These settings apply to every copy of the widget.");
        Runnable save = () -> {
            Market.prefs(this).edit().putInt("coin", coin.getSelectedItemPosition()).putInt("frame", frame.getSelectedItemPosition()).apply();
            SignalWidget.paintSettingsChange(this);
        };
        button(root, "Save", () -> { save.run(); status.setText("Saved."); });
        button(root, "Add to home screen", () -> {
            save.run();
            AppWidgetManager m = AppWidgetManager.getInstance(this);
            if (m.isRequestPinAppWidgetSupported() && m.requestPinAppWidget(new ComponentName(this, SignalWidget.class), null, null)) status.setText("Confirm the widget on your home screen.");
            else status.setText("Touch and hold an empty spot on your home screen, tap Widgets, and choose Quant Signal Desk.");
        });
        note(root, "Prices come from Kraken. Android decides how often the widget updates, and you can tap ↻ at any time. The widget does not trade or send alerts.");
    }
}

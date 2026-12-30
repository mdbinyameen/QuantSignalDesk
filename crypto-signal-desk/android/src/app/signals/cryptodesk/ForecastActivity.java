package app.signals.cryptodesk;

import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.widget.*;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.Collections;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

public final class ForecastActivity extends DeskScreen {
    private static final int FOUR_HOUR_FRAME = 2;
    private static final long FRESH_MS = 6 * 60_000L;
    private static final DateTimeFormatter UTC =
        DateTimeFormatter.ofPattern("MMM d, HH:mm 'UTC'", Locale.getDefault()).withZone(ZoneOffset.UTC);

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final Runnable tick = new Runnable() {
        @Override public void run() {
            renderForecasts();
            if (!loading) refresh();
            handler.postDelayed(this, 60_000L);
        }
    };

    private Spinner coin, fee;
    private TextView price, marketStatus, ohlc, outcome24, outcome72;
    private CandleChart chart;
    private Market.Snapshot asset, bitcoin;
    private Future<?> request;
    private int requestId, currentCoin = -1;
    private boolean loading;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        LinearLayout root = page("Paper forecasts");
        text(root, "This older model did not pass our tests. It is here for comparison. Do not trade on it.", 16, SignalWidget.AMBER, false);
        coin = picker(root, "Coin", Market.COINS,
            Math.max(0, Math.min(Market.COINS.length - 1,
                Market.prefs(this).getInt("native_pair", Market.coin(this)))));
        LinearLayout marketPanel = group(root, "Four-hour candles");
        price = figure(marketPanel, "—");
        marketStatus = text(marketPanel, "Loading prices from Kraken…", 14, SignalWidget.TEXT, false);
        ohlc = new TextView(this);
        ohlc.setTextColor(getColor(SignalWidget.TEXT));
        ohlc.setTextSize(14);
        chart = new CandleChart(this, this::inspect);
        marketPanel.addView(chart, new LinearLayout.LayoutParams(-1, dp(208)));
        marketPanel.addView(ohlc);
        button(marketPanel, "Update prices", this::refresh);

        fee = picker(root, "Your Kraken fee for each buy or sell", new String[]{"0.80%, entry level", "0.38%, lower level"},
            Market.prefs(this).getInt("native_fee", 80) == 38 ? 1 : 0);
        outcome24 = forecastCard(root, "Over 24 hours");
        outcome72 = forecastCard(root, "Over 72 hours");

        coin.setOnItemSelectedListener(listener(() -> {
            int index = coin.getSelectedItemPosition();
            Market.prefs(this).edit().putInt("native_pair", index).apply();
            if (index != currentCoin) refresh();
        }));
        fee.setOnItemSelectedListener(listener(() -> {
            Market.prefs(this).edit().putInt("native_fee", selectedFee()).apply();
            renderForecasts();
        }));
    }

    @Override protected void onResume() {
        super.onResume();
        if (!loading) refresh();
        handler.postDelayed(tick, 60_000L);
    }

    @Override protected void onPause() {
        handler.removeCallbacks(tick);
        super.onPause();
    }

    @Override protected void onDestroy() {
        requestId++;
        if (request != null) request.cancel(true);
        io.shutdownNow();
        super.onDestroy();
    }

    private void refresh() {
        int selected = coin.getSelectedItemPosition();
        if (selected < 0 || isDestroyed()) return;
        if (loading && selected == currentCoin) return;
        if (request != null) request.cancel(true);
        if (selected != currentCoin) {
            asset = Market.cached(this, selected, FOUR_HOUR_FRAME);
            bitcoin = selected == 0 ? asset : Market.cached(this, 0, FOUR_HOUR_FRAME);
            chart.update(Collections.emptyList());
        }
        currentCoin = selected;
        int generation = ++requestId;
        loading = true;
        renderMarket("Refreshing Kraken…");
        renderForecasts();

        request = io.submit(() -> {
            Market.Snapshot latestAsset = null, latestBtc = null;
            try {
                latestAsset = Market.fetch(getApplicationContext(), selected, FOUR_HOUR_FRAME);
            } catch (Exception ignored) {
                // Keep the chart available from its last snapshot during a feed failure.
            }
            if (Thread.currentThread().isInterrupted()) return;
            if (latestAsset != null) {
                try {
                    latestBtc = selected == 0 ? latestAsset : Market.fetch(getApplicationContext(), 0, FOUR_HOUR_FRAME);
                } catch (Exception ignored) {
                    // Asset price and chart can still update when the benchmark is unavailable.
                }
            }
            Market.Snapshot fetchedAsset = latestAsset, fetchedBtc = latestBtc;
            runOnUiThread(() -> {
                if (generation != requestId || isDestroyed()) return;
                loading = false;
                if (fetchedAsset != null) asset = fetchedAsset;
                if (fetchedBtc != null) bitcoin = fetchedBtc;
                renderMarket(fetchedAsset == null ? "Refresh failed" : "Updated");
                renderForecasts();
            });
        });
    }

    private void renderMarket(String status) {
        price.setText(asset == null ? "—" : Market.COINS[currentCoin] + " " + Market.price(asset.price));
        marketStatus.setText(asset == null ? status : status + ". Price from " + timestamp(asset.fetched / 1000));
        chart.update(asset == null ? Collections.emptyList() : asset.bars);
    }

    private void renderForecasts() {
        long now = System.currentTimeMillis();
        if (!fresh(asset, now) || !fresh(bitcoin, now)) {
            String status = loading ? "Waiting for fresh Kraken data…" : "No forecast. It needs fresh prices for this coin and BTC.";
            outcome24.setText(status);
            outcome72.setText(status);
            return;
        }
        show(outcome24, PaperForecast.estimate(asset.bars, bitcoin.bars, now, 24, selectedFee()));
        show(outcome72, PaperForecast.estimate(asset.bars, bitcoin.bars, now, 72, selectedFee()));
    }

    private static boolean fresh(Market.Snapshot snapshot, long now) {
        return snapshot != null && snapshot.fetched > 0 && snapshot.fetched <= now &&
            now - snapshot.fetched <= FRESH_MS;
    }

    private void inspect(SignalMath.Bar bar) {
        ohlc.setText(bar == null ? "Closed candles appear after the first update." :
            timestamp(bar.time) + "\nOpen " + Market.price(bar.open) +
            "   High " + Market.price(bar.high) + "\nLow " + Market.price(bar.low) + "   Close " + Market.price(bar.close));
    }

    private void show(TextView target, PaperForecast.Result view) {
        if (view == null) {
            target.setText("No forecast. Some candles are missing or out of date.");
            return;
        }
        target.setText("On paper: " + (view.side.equals("Hold") ? "do nothing" : view.side.toLowerCase(Locale.US)) + "\nExpected price move " + signed(view.gross) +
            "\nAfter costs, betting on a rise " + signed(view.longNet) + "\nAfter costs, betting on a fall " + signed(view.shortNet) +
            "\n" + view.reason + "\nFrom " + timestamp(view.entry) + " to " + timestamp(view.exit));
    }

    private static String signed(double n) { return String.format(Locale.getDefault(), "%+.2f%%", n); }
    private static String timestamp(long sec) { return UTC.format(Instant.ofEpochSecond(sec)); }
    private int selectedFee() { return fee.getSelectedItemPosition() == 1 ? 38 : 80; }
    private TextView forecastCard(LinearLayout root, String title) {
        return text(group(root, title), "Waiting for Kraken…", 16, SignalWidget.INK, false);
    }
}

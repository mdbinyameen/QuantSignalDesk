package app.signals.cryptodesk;

import android.content.Intent;
import android.os.Bundle;
import android.view.accessibility.AccessibilityManager;
import android.view.MotionEvent;
import android.os.SystemClock;
import android.os.Looper;
import android.os.Handler;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.widget.*;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Launcher screen: market regime, per-coin research and portfolio risk on daily Kraken candles. */
public final class DeskActivity extends DeskScreen {
    private static final int FOUR_HOUR = 2, DAILY = 3, HISTORY = 721, N = Market.COINS.length;
    private static final int MARKETS = 0, RESEARCH = 1, PORTFOLIO = 2, MOVERS = 3;
    private static final String PRIVACY_URL = "https://github.com/mdbinyameen/QuantSignalDesk/blob/main/docs/PRIVACY.md";
    private static final long REFRESH_MS = 15 * 60_000L, PRICE_MS = 60_000L, READING_MS = 10_000L;
    private static final double RISK_PCT = 1, STOP_ATRS = 2;
    private static final DateTimeFormatter UTC =
        DateTimeFormatter.ofPattern("MMM d, HH:mm 'UTC'", Locale.US).withZone(ZoneOffset.UTC), DATE = DateTimeFormatter.ofPattern("MMM d", Locale.US).withZone(ZoneOffset.UTC);
    private static final String[] NAMES = {"Bitcoin", "Ethereum", "Solana", "XRP", "Cardano", "Chainlink", "Dogecoin", "Avalanche", "Bittensor", "Hyperliquid", "Pump.fun"};

    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final Market.Snapshot[] markets = new Market.Snapshot[N];
    private final Research.Asset[] assets = new Research.Asset[N];
    private Market.Perp[] perps;
    private Research.Regime regime;
    private Market.Snapshot fourHour;
    private boolean loading, failed, fourHourLoading;
    private int tab, coin, fourHourCoin = -1;
    private Movers.Ranking movers;
    private long moversAt;
    private boolean moversLoading, moversFailed;
    private static final double[] SIZES = {100, 1_000, 10_000, 100_000};
    private Venues.Result books;
    private int booksCoin = -1, size = 1;
    private boolean booksLoading, showFutures, editing, allMovers;
    private boolean leverShort, leverWeek;
    private LagRisk lagRisk;
    private DeepDive[] dives;
    private long divesAt;
    private boolean divesLoading;
    private long lagAt;
    private boolean lagLoading, lagFailed, showLag;
    private int lagCoin;
    private ScrollView scroll;
    private long touched, inspected = -1;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable tick = new Runnable() {
        @Override public void run() {
            loadPrices();
            handler.postDelayed(this, PRICE_MS);
        }
    };
    private LinearLayout content, results;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().setStatusBarColor(getColor(BACKGROUND));
        getWindow().setNavigationBarColor(getColor(BACKGROUND));
        tab = state == null ? getIntent().getIntExtra("tab", MARKETS) : state.getInt("tab", MARKETS);
        if (state == null) choose(getIntent());
        LinearLayout root = stack();
        root.setBackgroundColor(getColor(BACKGROUND));
        scroll = new ScrollView(this);
        content = stack();
        content.setPadding(dp(24), dp(16), dp(24), dp(32));
        scroll.addView(content);
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        LinearLayout bar = tabBar();
        root.addView(bar);
        root.setOnApplyWindowInsetsListener((view, insets) -> {
            int left = Math.max(gutter(this), insets.getSystemWindowInsetLeft());
            int right = Math.max(gutter(this), insets.getSystemWindowInsetRight());
            scroll.setPadding(left, insets.getSystemWindowInsetTop(), right, 0);
            bar.setPadding(left, 0, right, insets.getSystemWindowInsetBottom());
            return insets;
        });
        setContentView(root);
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        state.putInt("tab", tab);
    }

    @Override protected void onResume() {
        super.onResume();
        coin = Math.max(0, Math.min(N - 1, Market.prefs(this).getInt("native_pair", Market.coin(this))));
        render();
        refresh(false);
        loadFourHour(false);
        if (tab == MOVERS) loadTab();
        if (tab == PORTFOLIO || tab == RESEARCH) loadLagRisk(false);
        if (tab == RESEARCH) loadDives();
        handler.postDelayed(tick, PRICE_MS);
    }

    @Override protected void onPause() {
        handler.removeCallbacks(tick);
        super.onPause();
    }

    @Override public boolean dispatchTouchEvent(MotionEvent event) {
        touched = SystemClock.elapsedRealtime();
        return super.dispatchTouchEvent(event);
    }

    /** New prices every minute while the app is open. Candles and the analysis keep their own timing. */
    private void loadPrices() {
        if (loading) return;
        io.execute(() -> {
            double[] latest;
            try {
                latest = Market.prices();
            } catch (Exception e) {
                return;     // The screen keeps the older price with its time.
            }
            long now = System.currentTimeMillis();
            runOnUiThread(() -> {
                if (isDestroyed()) return;
                for (int i = 0; i < N; i++)
                    if (markets[i] != null && !Double.isNaN(latest[i])) markets[i] = new Market.Snapshot(markets[i].bars, latest[i], now);
                // Redrawing would interrupt a finger on a chart, or a screen reader.
                boolean busy = SystemClock.elapsedRealtime() - touched < READING_MS || getSystemService(AccessibilityManager.class).isTouchExplorationEnabled();
                if (tab != MOVERS && !busy) update();
            });
        });
    }

    private void loadTab() {
        if (showLag) loadLagRisk(false);
        else loadMovers(false);
    }

    @Override protected void onDestroy() {
        io.shutdownNow();
        super.onDestroy();
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        choose(intent);
        open(intent.getIntExtra("tab", tab));
    }

    /** The widget opens its own coin. */
    private void choose(Intent intent) {
        int index = intent.getIntExtra("coin", -1);
        if (index >= 0 && index < N) {
            coin = index;
            Market.prefs(this).edit().putInt("native_pair", index).apply();
        }
    }

    @Override void open(int index) {
        tab = index;
        scroll.scrollTo(0, 0);
        render();
        if (tab == MOVERS) loadTab();
        if (tab == PORTFOLIO || tab == RESEARCH) loadLagRisk(false);
        if (tab == RESEARCH) loadDives();
    }

    private void refresh(boolean force) {
        if (loading) return;
        loading = true;
        failed = false;
        update();
        Market.Snapshot[] known = markets.clone();
        io.execute(() -> {
            for (int i = 0; i < N; i++) {
                if (known[i] != null) continue;
                Market.Snapshot saved = known[i] = Market.cached(getApplicationContext(), i, DAILY, HISTORY);
                int index = i;
                runOnUiThread(() -> markets[index] = saved);
            }
            runOnUiThread(this::analyze);
            boolean error = false;
            for (int i = 0; i < N && !Thread.currentThread().isInterrupted(); i++) {
                Market.Snapshot saved = known[i];
                long now = System.currentTimeMillis();
                if (!force && saved != null && now >= saved.fetched && now - saved.fetched < REFRESH_MS
                    && Research.current(saved.bars, now)) continue;
                try {
                    Market.Snapshot fresh = Market.fetch(getApplicationContext(), i, DAILY, HISTORY);
                    int index = i;
                    runOnUiThread(() -> markets[index] = fresh);
                } catch (Exception e) {
                    error = true;
                }
            }
            Market.Perp[] latest = null;
            try {
                latest = Market.perps();
            } catch (Exception e) {
                error = true;
            }
            Market.Perp[] fetched = latest;
            boolean anyError = error;
            runOnUiThread(() -> {
                perps = fetched;
                loading = false;
                failed = anyError;
                analyze();
            });
        });
    }

    /** Loads four-hour candles for the selected coin only. */
    private void loadFourHour(boolean force) {
        int index = coin;
        fourHourLoading = true;
        io.execute(() -> {
            Market.Snapshot saved = Market.cached(getApplicationContext(), index, FOUR_HOUR, HISTORY);
            long now = System.currentTimeMillis();
            boolean recent = saved != null && now >= saved.fetched && now - saved.fetched < REFRESH_MS
                && Technical.current(saved.bars, Technical.FOUR_HOURS, now);
            if (force || !recent) try {
                saved = Market.fetch(getApplicationContext(), index, FOUR_HOUR, HISTORY);
            } catch (Exception e) {
                // Keep the saved candles. The technical read hides them once they are out of date.
            }
            Market.Snapshot latest = saved;
            runOnUiThread(() -> {
                if (isDestroyed() || index != coin) return;
                fourHour = latest;
                fourHourCoin = index;
                fourHourLoading = false;
                if (tab == RESEARCH) render();
            });
        });
    }

    /** Results stay in memory for 15 minutes to respect free rate limits. */
    private void loadMovers(boolean force) {
        long now = System.currentTimeMillis();
        if (movers == null) {
            movers = Market.savedMovers(this);
            moversAt = Market.moversTime(this);
            if (movers != null) render();
        }
        if (moversLoading || (!force && movers != null && now >= moversAt && now - moversAt < REFRESH_MS)) return;
        moversLoading = true;
        moversFailed = false;
        render();
        io.execute(() -> {
            Movers.Ranking latest = null;
            try {
                latest = Market.movers();
                Market.saveMovers(getApplicationContext(), latest, System.currentTimeMillis());
            } catch (Exception e) {
                // The screen reports the failure and keeps the previous list with its time.
            }
            Movers.Ranking result = latest;
            runOnUiThread(() -> {
                if (isDestroyed()) return;
                if (result != null) {
                    movers = result;
                    moversAt = System.currentTimeMillis();
                }
                moversLoading = false;
                moversFailed = result == null;
                if (tab == MOVERS) render();
            });
        });
    }

    /** Order books change every second, so they are kept for one minute only and never saved. */
    private void loadBooks(boolean force) {
        int index = coin;
        if (booksLoading || (!force && books != null && booksCoin == index && System.currentTimeMillis() - books.time < 60_000)) return;
        booksLoading = true;
        render();
        io.execute(() -> {
            Venues.Result latest = null;
            try {
                latest = Venues.load(index);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            Venues.Result result = latest;
            runOnUiThread(() -> {
                if (isDestroyed()) return;
                booksLoading = false;
                if (result != null) {
                    books = result;
                    booksCoin = index;
                }
                if (tab == RESEARCH) render();
            });
        });
    }

    private void renderBooks(LinearLayout root) {
        Venues.Result r = booksCoin == coin ? books : null;
        if (r == null && !booksLoading) content.post(() -> loadBooks(false));
        if (booksLoading) text(root, "Reading " + Market.COINS[coin] + " order books from nine exchanges…", 14, SignalWidget.TEXT, false);
        if (r != null && r.books.isEmpty()) text(root, "No exchange answered. Check your connection.", 16, SignalWidget.AMBER, false);
        else if (r != null) {
            List<Depth.Book> spot = Depth.only(r.books, false), futures = Depth.only(r.books, true), shown = showFutures ? futures : spot;
            text(root, "Snapshot at " + UTC.format(Instant.ofEpochMilli(r.time)) + " · " + spot.size() + " spot and " + futures.size() + " futures books"
                + (r.missing.isEmpty() ? "" : "\nNo usable data: " + String.join(", ", r.missing)), 14, SignalWidget.TEXT, false);

            Depth.Near s = Depth.near(spot), f = Depth.near(futures);
            LinearLayout reading = group(root, "Spot, futures and options");
            text(reading, Depth.reading(s.balance(), f.balance()), 16, SignalWidget.INK, false);
            nearRows(reading, "Spot", s);
            nearRows(reading, "Futures", f);
            row(reading, "Futures price against spot", String.format(Locale.US, "%+.3f%%", 100 * Depth.premium(r.books)), SignalWidget.INK);
            if (r.options != null) {
                Depth.Options o = r.options;
                row(reading, "Options: expected daily move\nFrom Deribit prices, up or down", "±" + percent(o.dayMove()), SignalWidget.INK);
                row(reading, "Options: puts per call\nOpen contracts", number(o.puts / o.calls), SignalWidget.INK);
                row(reading, "Strikes with most open contracts\nCall / put", dollars(o.callStrike) + " / " + dollars(o.putStrike), SignalWidget.INK);
            } else if (!Venues.hasOptions(coin)) text(reading, "Options are shown for BTC and ETH only.", 14, SignalWidget.TEXT, false);
            text(reading, "Balance compares buy and sell orders within 0.25% of the price: +100% is all buy orders, −100% all sell orders. None of these readings has been tested as a predictor, so they do not change the engine's call.", 14, SignalWidget.TEXT, false);

            LinearLayout heat = group(root, "Liquidity heatmap");
            choice(heat, null, new String[]{"Spot", "Futures"}, showFutures ? 1 : 0, i -> { showFutures = i == 1; root.removeAllViews(); renderBooks(root); });
            if (shown.isEmpty()) text(heat, "No data for this market.", 16, SignalWidget.TEXT, false);
            else {
                TextView detail = new TextView(this);
                HeatMap map = new HeatMap(this, shown, detail::setText);
                heat.addView(map, new LinearLayout.LayoutParams(-1, dp(340)));
                detail.setText("Tap a cell for its amount.");
                detail.setTextSize(14);
                detail.setTextColor(getColor(SignalWidget.INK));
                detail.setPadding(0, dp(6), 0, dp(6));
                heat.addView(detail);
                text(heat, "Red rows are sell orders above the price, green rows buy orders below it. Stronger colour means more dollars. A dot means the free feed does not reach that far.", 14, SignalWidget.TEXT, false);
                walls(heat, "Sell walls", Depth.walls(shown, false), Depth.mid(shown), SignalWidget.RED);
                walls(heat, "Buy walls", Depth.walls(shown, true), Depth.mid(shown), SignalWidget.GREEN);
                text(heat, "A wall holds at least 2.5 times what the same exchanges usually hold per row. Large orders can be fake and vanish in seconds.", 14, SignalWidget.TEXT, false);
            }

            LinearLayout cost = group(root, "What a spot order would cost");
            String[] amounts = new String[SIZES.length];
            for (int i = 0; i < amounts.length; i++) amounts[i] = dollars(SIZES[i]);
            choice(cost, null, amounts, size, i -> { size = i; root.removeAllViews(); renderBooks(root); });
            for (Depth.Book b : spot) row(cost, b.venue, slip(b.slip(SIZES[size], true)) + " buy   " + slip(b.slip(SIZES[size], false)) + " sell", SignalWidget.INK);
            text(cost, "Price slip against the middle price for an immediate order. Trading fees are extra and usually larger. Some exchanges listed here may not serve your country.", 14, SignalWidget.TEXT, false);
        }
        if (!booksLoading) button(root, "Read the order books again", () -> loadBooks(true));
        text(root, "Each refresh contacts the nine exchanges, and Deribit for BTC and ETH, directly from this phone and can use over 1 MB of data. Sizes quoted in USDT are treated as dollars.", 14, SignalWidget.TEXT, false);
    }

    private void nearRows(LinearLayout root, String name, Depth.Near n) {
        row(root, name + " balance\n" + dollars(n.bids) + " buy / " + dollars(n.asks) + " sell, " + n.venues + (n.venues == 1 ? " exchange" : " exchanges"),
            Double.isNaN(n.balance()) ? "—" : String.format(Locale.US, "%+.0f%%", 100 * n.balance()), SignalWidget.INK);
        if (n.counted > 0) row(root, name + " order count\n" + n.counted + (n.counted == 1 ? " exchange shares" : " exchanges share") + " it, average " + dollars(n.orderDollars / n.orders),
            String.format(Locale.US, "%,.0f", n.orders), SignalWidget.INK);
    }

    private void walls(LinearLayout root, String title, List<Depth.Wall> walls, double mid, int color) {
        List<String> lines = new ArrayList<>();
        for (Depth.Wall w : walls.subList(0, Math.min(3, walls.size())))
            lines.add(String.format(Locale.US, "%s near %s (%+.1f%%), %.1f times usual, %d exchanges", dollars(w.dollars), Movers.price(mid * (1 + (w.from() + w.to()) / 2)), 100 * w.to(), w.times, w.venues));
        bullets(root, title, lines, color);
    }

    private static String slip(double x) { return Double.isNaN(x) ? "too large" : String.format(Locale.US, "%.3f%%", 100 * x); }

    private void loadLagRisk(boolean force) {
        long now = System.currentTimeMillis();
        if (lagRisk == null) lagRisk = Market.savedLagRisk(this);
        if (lagLoading || (!force && lagRisk != null && now >= lagAt && now - lagAt < REFRESH_MS)) return;
        lagLoading = true;
        lagFailed = false;
        update();
        io.execute(() -> {
            LagRisk latest = null;
            try {
                latest = Market.lagRisk(getApplicationContext());
            } catch (Exception e) {
                // The screen reports the failure. A saved call stays visible only until its window closes.
            }
            LagRisk result = latest;
            runOnUiThread(() -> {
                if (isDestroyed()) return;
                if (result != null) {
                    lagRisk = result;
                    lagAt = System.currentTimeMillis();
                }
                lagLoading = false;
                lagFailed = result == null;
                if (tab == PORTFOLIO || tab == RESEARCH || tab == MOVERS && showLag) update();
            });
        });
    }

    private void analyze() {
        if (isDestroyed()) return;
        List<List<SignalMath.Bar>> series = series();
        double[] funding = new double[Market.CORE];
        for (int i = 0; i < N; i++) {
            assets[i] = Research.asset(series.get(i), series.get(0));
            if (i < Market.CORE) funding[i] = perps == null || perps[i] == null ? Double.NaN : perps[i].hourlyFunding;
        }
        // Without funding the other weights shift, so a score shown before it arrives would jump.
        regime = loading && perps == null ? null : Research.regime(series.subList(0, Market.CORE), funding);
        update();
    }

    private List<List<SignalMath.Bar>> series() {
        List<List<SignalMath.Bar>> out = new ArrayList<>();
        for (Market.Snapshot m : markets) out.add(m == null ? null : m.bars);
        return out;
    }

    /** Leaves the form alone while it is open, because rebuilding it would drop keyboard focus. */
    private void update() {
        if (tab == PORTFOLIO && editing) return;
        render();
    }

    private void render() {
        content.removeAllViews();
        results = null;
        selectTab(tab);
        if (tab == RESEARCH) renderCoin();
        else if (tab == PORTFOLIO) renderPortfolio();
        else if (tab == MOVERS) renderExplore();
        else renderToday();
    }

    private void renderStatus(LinearLayout root) {
        Market.Snapshot btc = markets[0];
        boolean current = btc != null && Research.current(btc.bars, System.currentTimeMillis());
        String when = btc == null ? "" : UTC.format(Instant.ofEpochMilli(btc.fetched));
        String status = loading ? "Updating prices…" : btc == null ? "Could not load prices. Check your connection." : failed ? "Some prices did not update. Showing saved ones from " + when + "."
            : "Prices from Kraken, " + when + (current ? "" : ". The analysis is out of date.");
        text(root, status, 14, !loading && (failed || !current) ? SignalWidget.AMBER : SignalWidget.TEXT, false);
        if (failed && !loading) button(root, "Try again", () -> { refresh(true); loadFourHour(true); });
    }

    // ---- Today

    private void renderToday() {
        title(content, "Today");
        renderStatus(content);
        LinearLayout panel = answer(content);
        if (regime == null || Double.isNaN(regime.score)) text(panel, loading ? "Reading the market…" : "Not enough current data to judge the market.", 17, SignalWidget.INK, false);
        else {
            boolean weak = regime.zone.equals("Risk-off"), strong = regime.zone.equals("Risk-on");
            text(panel, weak ? "The market is weak" : strong ? "The market is strong" : "The market is mixed", 24, weak ? SignalWidget.RED : strong ? SignalWidget.GREEN : SignalWidget.INK, true);
            int up = 0, known = 0;
            for (int i = 0; i < Market.CORE; i++) if (assets[i] != null) { known++; if (assets[i].r30 > 0) up++; }
            text(panel, (assets[0] == null ? "" : "Bitcoin is " + (assets[0].close < assets[0].sma200 ? "below" : "above") + " its average price of the last 200 days. ")
                + up + " of " + known + " large coins rose this month.", 16, SignalWidget.INK, false);
            Meter meter = new Meter(this, regime.score / 100, Double.NaN, weak ? SignalWidget.RED : strong ? SignalWidget.GREEN : ACCENT);
            meter.setContentDescription("Market score " + Math.round(regime.score) + " out of 100");
            panel.addView(meter, new LinearLayout.LayoutParams(-1, dp(32)));
            ends(panel, "Weak", "Strong");
        }
        boolean[] mine = new boolean[N];
        boolean any = false;
        for (int i = 0; i < N; i++) any |= mine[i] = held(Market.COINS[i]) > 0;
        String hint = "The change is over 30 days. Tap a coin for the full picture.";
        if (any) { LinearLayout own = group(content, "Your coins"); note(own, hint); coinList(own, mine, true); }
        LinearLayout others = group(content, any ? "Other coins" : "Coins");
        if (!any) note(others, hint);
        coinList(others, mine, false);
        LinearLayout more = group(content, null);
        section(more, "How the market score works", regime == null || Double.isNaN(regime.score) ? "Five checks" : Math.round(regime.score) + " out of 100", body -> {
            if (regime != null) for (Research.Component part : regime.parts)
                row(body, part.name + "\n" + part.signal, part.available ? part.score + "" : "—", SignalWidget.INK);
            note(body, "Each check scores 0 to 100 on eight large coins. The score describes conditions now. It does not predict prices.");
        });
        section(more, "Privacy and risk", "No account, no ads, no tracking", body -> {
            note(body, "Your coins and settings stay on this phone and are deleted when you uninstall. "
                + "Prices come directly from Kraken. Coin facts and Explore also use CoinGecko, Coin Metrics and a daily research file on GitHub, and the order-book section contacts nine exchanges and Deribit. Each can see your IP address like any website. This app is not affiliated with them.");
            note(body, "For research only. This is not financial advice, and crypto can lose all of its value.");
            button(body, "Read the privacy policy", () -> {
                try {
                    startActivity(new Intent(Intent.ACTION_VIEW, android.net.Uri.parse(PRIVACY_URL)).addCategory(Intent.CATEGORY_BROWSABLE));
                } catch (android.content.ActivityNotFoundException error) {
                    Toast.makeText(this, "Install a browser to open the privacy policy.", Toast.LENGTH_LONG).show();
                }
            });
        });
        line(more);
        button(content, "Update prices", () -> { refresh(true); loadFourHour(true); });
    }

    private void ends(LinearLayout root, String left, String right) {
        LinearLayout line = new LinearLayout(this);
        TextView a = note(line, left), b = note(line, right);
        a.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1));
        b.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1));
        b.setGravity(Gravity.END);
        root.addView(line);
    }

    private void coinList(LinearLayout root, boolean[] mine, boolean wanted) {
        for (int i = 0; i < N; i++) if (mine[i] == wanted) {
            int index = i;
            Market.Snapshot m = markets[i];
            line(root);
            LinearLayout item = new LinearLayout(this), left = stack(), right = stack();
            item.setGravity(Gravity.CENTER_VERTICAL);
            item.setMinimumHeight(dp(68));
            text(left, NAMES[i], 16, SignalWidget.INK, true).setPadding(0, 0, 0, dp(1));
            text(left, Market.COINS[i] + ", " + trend(assets[i]), 14, SignalWidget.TEXT, false).setPadding(0, 0, 0, 0);
            double change = m == null || m.bars.size() < 31 ? Double.NaN : 100 * (m.price / m.bars.get(m.bars.size() - 30).close - 1);
            TextView price = text(right, m == null ? loading ? "…" : "—" : Movers.price(m.price), 16, SignalWidget.INK, false), move = text(right, signed(change), 14, change < 0 ? SignalWidget.RED : SignalWidget.GREEN, false);
            price.setGravity(Gravity.END);
            price.setPadding(0, 0, 0, dp(1));
            move.setGravity(Gravity.END);
            move.setPadding(0, 0, 0, 0);
            item.addView(left, new LinearLayout.LayoutParams(0, -2, 1));
            if (m != null && getResources().getConfiguration().fontScale <= 1.3f) {
                item.addView(CandleChart.small(this, m.bars), new LinearLayout.LayoutParams(dp(64), dp(28)));
            }
            LinearLayout.LayoutParams end = new LinearLayout.LayoutParams(-2, -2);
            end.setMarginStart(dp(12));
            right.setMinimumWidth(dp(96));
            item.addView(right, end);
            item.setOnClickListener(v -> { select(index); open(RESEARCH); });
            root.addView(item);
        }
        line(root);
    }

    private static String trend(Research.Asset a) {
        return a == null ? "short history" : a.stance.equals("Constructive") ? "rising trend" : a.stance.equals("Defensive") ? "falling trend" : "mixed trend";
    }

    private void select(int index) {
        inspected = -1;
        coin = index;
        Market.prefs(this).edit().putInt("native_pair", index).apply();
        loadFourHour(false);
    }

    // ---- Coins

    private void renderCoin() {
        choice(content, null, Market.COINS, coin, chosen -> { select(chosen); scroll.scrollTo(0, 0); render(); });
        Market.Snapshot market = markets[coin];
        Research.Asset a = assets[coin];
        text(content, NAMES[coin], 19, SignalWidget.INK, true).setPadding(0, dp(8), 0, 0);
        figure(content, market == null ? "—" : Movers.price(market.price));
        boolean ready = market != null && market.bars.size() >= 60 && Research.contiguous(market.bars);
        double day = ready ? PriceRange.move(market.bars, market.bars.size(), 1) : Double.NaN, week = ready ? PriceRange.move(market.bars, market.bars.size(), 7) : Double.NaN;
        renderVerdict(a);
        if (market != null) renderChart(market, day, week);
        renderStatus(content);
        if (!Double.isNaN(day) && Research.current(market.bars, System.currentTimeMillis())) renderChances(market);
        if (!Double.isNaN(day) && !Double.isNaN(week)) renderRange(market, day, week);
        renderFacts();

        LinearLayout more = group(content, "Look deeper");
        if (market != null) {
            section(more, "Borrowing to trade (leverage)", "How often 3x to 20x would have lost everything", body -> renderLeverage(body, market));
            section(more, "Chart patterns", "What appeared this week, and whether it means anything", body -> renderPatterns(body, market));
        }
        if (a != null) {
            section(more, "How much to buy at most", "A size that limits the loss to 1% of your money", body -> renderSize(body, a));
            section(more, "Trend signals", "Averages, momentum and price levels", body -> { renderSignals(body, a); renderTechnical(body, market); });
            section(more, "Risk numbers", "How far it can fall, from the last year", body -> renderRiskNumbers(body, a));
            if (a.rule != null) section(more, "Would following the trend have worked?", "A replay of the last " + a.rule.days + " days", body -> renderRule(body, a));
        }
        section(more, "Orders waiting on exchanges", "Buy and sell walls across nine exchanges", this::renderBooks);
        section(more, "Futures market", "What traders with borrowed money pay", this::renderPerp);
        line(more);
        if (a == null && !loading) note(content, "Some sections need one year of daily prices for this coin and for BTC.");
    }

    private void renderChart(Market.Snapshot market, double day, double week) {
        int frame = Market.prefs(this).getInt("chart_frame", 1), show = Market.prefs(this).getInt("chart_show", CandleChart.AVERAGES | CandleChart.VOLUME | CandleChart.RSI | CandleChart.MACD);
        choice(content, null, new String[]{"4 hours", "1 day", "1 week"}, frame, i -> { inspected = -1; Market.prefs(this).edit().putInt("chart_frame", i).apply(); render(); });
        List<SignalMath.Bar> bars = frame == 1 ? market.bars : frame == 2 ? Technical.weekly(market.bars) : fourHourCoin == coin && fourHour != null ? fourHour.bars : null;
        if (bars == null || bars.size() < 2) note(content, frame == 0 && fourHourLoading ? "Loading 4-hour candles…" : "No candles for this view yet.");
        else {
            TextView reading = new TextView(this);
            CandleChart[] chart = new CandleChart[1];
            chart[0] = new CandleChart(this, bar -> {
                if (chart[0] == null) return;
                inspected = chart[0].selectedTime();
                reading.setText(chart[0].reading());
            });
            boolean fan = frame == 1 && Research.current(market.bars, System.currentTimeMillis());
            chart[0].options(show, market.price, fan ? day : Double.NaN, fan ? week : Double.NaN);
            long keep = inspected;
            chart[0].update(bars);
            chart[0].select(keep);
            content.addView(chart[0], new LinearLayout.LayoutParams(-1, -2));
            reading.setTextColor(getColor(SignalWidget.INK));
            reading.setTextSize(14);
            reading.setLineSpacing(0, 1.15f);
            reading.setPadding(0, dp(8), 0, dp(10));
            content.addView(reading);
        }
        toggles(content, new String[]{"Averages", "Bands", "Volume", "RSI", "MACD"}, new int[]{CandleChart.AVERAGES, CandleChart.BANDS, CandleChart.VOLUME, CandleChart.RSI, CandleChart.MACD}, show,
            next -> { Market.prefs(this).edit().putInt("chart_show", next).apply(); render(); });
        section(content, "How to read this chart", "What each line and colour means", body -> {
            note(body, "Tap a candle, or drag sideways, to read it.");
            row(body, "Candle\nGreen closed higher than it opened, red lower. The thin line shows the highest and lowest price", "", SignalWidget.INK);
            row(body, "Averages of 20, 50 and 200 candles\nPrice above them means it has been rising", "", SignalWidget.INK);
            row(body, "Bands\nWhere most recent prices were. Outside them is an unusual move", "", SignalWidget.INK);
            row(body, "Volume\nHow much was traded on Kraken", "", SignalWidget.INK);
            row(body, "RSI, 0 to 100\nAbove 70 it rose fast, below 30 it fell fast", "", SignalWidget.INK);
            row(body, "MACD\nAbove its signal line, momentum is up. Below it, momentum is down", "", SignalWidget.INK);
            row(body, "Shaded area\nWhere the price normally stays over the next 7 days. The dashed line is the latest price", "", SignalWidget.INK);
            note(body, "Indicators describe what already happened. In our tests, most chart signals did not show what comes next.");
        });
    }

    /** Puts tested evidence in the answer and leaves the rest below, so a long list cannot pass for proof. */
    private void renderVerdict(Research.Asset a) {
        LagRisk.Coin c = lagRisk == null || !lagRisk.current(System.currentTimeMillis()) ? null : lagRisk.find(Market.COINS[coin]);
        boolean weak = c != null && c.fifth == 1, falling = a != null && (a.close < a.sma200 || a.r90 < 0);
        LinearLayout panel = answer(content);
        text(panel, weak ? "Weak today" : a == null ? loading ? "Reading the prices…" : "Too new to judge" : falling ? a.close < a.sma200 && a.r90 < 0 ? "Falling. Better to wait" : "Mixed signs. Better to wait" : "Healthy trend", 24,
            weak ? SignalWidget.RED : a == null || falling ? SignalWidget.AMBER : SignalWidget.GREEN, true);
        text(panel, a == null ? "It has less than a year of prices, so its long trend and its worst fall cannot be measured."
            : "The price is " + percent(100 * Math.abs(a.close / a.sma200 - 1)) + (a.close < a.sma200 ? " below" : " above") + " its average of the last 200 days, " + (a.close < a.sma200 == a.r90 < 0 ? "and " : "but ") + (a.r90 < 0 ? "down " : "up ") + percent(Math.abs(a.r90)) + " in 90 days.", 16, SignalWidget.INK, false);
        if (c != null) text(panel, "Next 24 hours: a " + Math.round(100 * c.lag) + "% chance of doing worse than most other coins." + (weak ? "" : c.fifth == 5 ? " That is better than usual." : " That is about average."), 16, SignalWidget.INK, false);
        note(panel, a == null ? "Coins this new can fall 80% or more." : "In our tests, waiting out falling trends made losses smaller. It did not make a profit.");
        LinearLayout why = group(content, null);
        section(why, "Why, in the engine's words", c == null ? lagLoading ? "Loading today's call…" : "No call for today yet" : "Reasons for and against, with test results", body -> {
            if (c == null) note(body, "A new call normally appears between 11:30 and 16:00 UTC and covers about 100 of the most-traded coins.");
            else reasoning(body, lagRisk, c);
        });
        line(why);
    }

    private void renderChances(Market.Snapshot market) {
        double up = PriceRange.chance(market.bars, true), down = PriceRange.chance(market.bars, false);
        LinearLayout root = group(content, "Chances in the next 24 hours");
        row(root, "Rises 5% at some point\nReaches " + Movers.price(market.price * 1.05), chance(up), SignalWidget.INK);
        row(root, "Falls 5% at some point\nReaches " + Movers.price(market.price * .95), chance(down), SignalWidget.INK);
        row(root, "Ends higher or lower\nNo method we tested could tell", "about 50/50", SignalWidget.INK);
        note(root, "In testing on 20 large coins, these chances matched what happened to within 2 points on average. For the wildest coins, such as PUMP, big moves came up to 7 points more often than stated. Do not read the larger number as a direction.");
    }

    private static String chance(double p) { return p < .01 ? "under 1%" : Math.round(100 * p) + "%"; }

    private void renderRange(Market.Snapshot market, double day, double week) {
        SignalMath.Bar last = market.bars.get(market.bars.size() - 1);
        LinearLayout root = group(content, "What is normal");
        text(root, "About 9 times out of 10, the price stays inside these limits.", 16, SignalWidget.INK, false);
        for (int hold : new int[]{1, 7}) {
            double move = hold == 1 ? day : week;
            double[] past = PriceRange.check(market.bars, hold);
            row(root, "Until " + DATE.format(Instant.ofEpochSecond(last.time + (hold + 1) * Research.DAY)) + String.format(Locale.US, "\nHeld on %.0f%% of the last %.0f days", 100 * past[0], past[1]),
                Movers.price(last.close * Math.exp(-move)) + " to " + Movers.price(last.close * Math.exp(move)), SignalWidget.INK);
        }
        note(root, "The other time, the move can be much larger. This does not say whether the price goes up or down. Dates end at 00:00 UTC.");
    }

    private void renderFacts() {
        DeepDive d = dives == null ? null : dives[coin];
        LinearLayout root = group(content, "About this coin");
        if (d == null) {
            note(root, divesLoading ? "Loading coin facts…" : "Coin facts are unavailable. They come from CoinGecko and Coin Metrics.");
            return;
        }
        bullets(root, "Watch out for", d.risks(), SignalWidget.RED);
        bullets(root, "In its favour", d.supports(), SignalWidget.GREEN);
        section(root, "Coin facts", "Size, supply and trading", body -> {
            row(body, "Market value\nAll coins in circulation at today's price", big(d.cap), SignalWidget.INK);
            row(body, "Already in circulation\nShare of all coins that will exist", percent(d.floating()), SignalWidget.INK);
            row(body, "Traded each day\nShare of the market value", percent(d.turnover()), SignalWidget.INK);
            row(body, "Below its record high", percent(-d.fromPeak), SignalWidget.INK);
            row(body, "MVRV\nPrice against holders' average cost", number(d.mvrv), SignalWidget.INK);
            note(body, "These facts have not been tested as predictors. Supply and volume come from CoinGecko. MVRV comes from Coin Metrics community data, for BTC, ETH, XRP, ADA, LINK and DOGE only.");
        });
        line(root);
    }

    private void renderSignals(LinearLayout root, Research.Asset a) {
        bullets(root, "Good signs", a.supports, SignalWidget.GREEN);
        bullets(root, "Bad signs", a.risks, SignalWidget.RED);
        text(root, "The trend would change with a daily close " + (a.close > a.sma200 ? "below " : "above ") + Market.price(a.sma200) + ", the 200-day average ("
            + signed(100 * (a.sma200 / a.close - 1)) + " from the last close).", 16, SignalWidget.INK, false);
        note(root, "Measured at the last daily close.");
        row(root, "Average of the last 50 days", Market.price(a.sma50), SignalWidget.INK);
        row(root, "Average of the last 200 days", Market.price(a.sma200), SignalWidget.INK);
        row(root, "Change in 30 days", signed(a.r30), SignalWidget.INK);
        row(root, "Change in 90 days\nRank " + rank(coin) + " of the tracked coins", signed(a.r90), SignalWidget.INK);
        row(root, "Change in 1 year", signed(a.r365), SignalWidget.INK);
        if (coin != 0) row(root, "Against Bitcoin, 90 days", signed(a.relative90), SignalWidget.INK);
        row(root, "RSI, 14 days\nAbove 70 is stretched up, below 30 stretched down", number(a.rsi), SignalWidget.INK);
    }

    private void renderRiskNumbers(LinearLayout root, Research.Asset a) {
        row(root, "Worst fall in the last year\nFrom a high to the next low", percent(a.maxDrawdown), SignalWidget.INK);
        row(root, "A bad day\n19 of 20 days lose less than this", percent(a.var95), SignalWidget.INK);
        row(root, "A very bad day\nAverage of the worst 1 in 20", percent(a.es95), SignalWidget.INK);
        row(root, "How jumpy the price is\nYearly swing, from the last 30 days", percent(a.vol30), SignalWidget.INK);
        row(root, "Jumpiness against its own year\n0% is the calmest, 100% the wildest", percent(100 * a.volRank), SignalWidget.INK);
        if (coin != 0) {
            row(root, "Move when Bitcoin moves 1%\nBeta, 90 days", number(a.beta) + "%", SignalWidget.INK);
            row(root, "Moves together with Bitcoin\n1 is always, 0 is not at all", number(a.corr), SignalWidget.INK);
        }
        row(root, "Return for the risk taken\nSharpe ratio, below 0 is a loss", number(a.sharpe), SignalWidget.INK);
        row(root, "Return for the falls taken\nSortino ratio", number(a.sortino), SignalWidget.INK);
    }

    private void renderPerp(LinearLayout root) {
        Market.Perp perp = perps == null ? null : perps[coin];
        if (perp == null) {
            note(root, loading ? "Loading…" : "Kraken Futures data is unavailable.");
            return;
        }
        row(root, "Yearly cost of betting on a rise\nFunding rate. Below 0, those betting on a fall pay", signed(perp.hourlyFunding * 24 * 365 * 100), SignalWidget.INK);
        row(root, "Futures price against the real price", String.format(Locale.US, "%+.3f%%", perp.basisPct), SignalWidget.INK);
        row(root, "Money in open futures on Kraken", big(perp.openInterestUsd), SignalWidget.INK);
    }

    private void renderRule(LinearLayout root, Research.Asset a) {
        note(root, "This holds the coin only while it is above its 200-day average, and pays 0.85% for every buy or sell.");
        row(root, "Following the trend", signed(a.rule.rule), SignalWidget.INK);
        row(root, "Just holding", signed(a.rule.hold), SignalWidget.INK);
        row(root, "Worst fall, following the trend", percent(a.rule.ruleDrawdown), SignalWidget.INK);
        row(root, "Worst fall, just holding", percent(a.rule.holdDrawdown), SignalWidget.INK);
        row(root, "Times it bought or sold", a.rule.switches + "", SignalWidget.INK);
        note(root, "One short sample with few trades. It does not prove the rule works.");
    }

    private void renderSize(LinearLayout root, Research.Asset a) {
        double equity = equity(), stop = STOP_ATRS * a.atrPct;
        if (equity <= 0) {
            note(root, "Add your coins or cash in My money first.");
            return;
        }
        row(root, "All your money", dollars(equity), SignalWidget.INK);
        row(root, "Sell if it falls by\nTwice its average daily range", percent(stop), SignalWidget.INK);
        row(root, "Buy at most\nThen that fall costs you 1% of your money", dollars(Research.positionSize(equity, RISK_PCT, stop)), SignalWidget.INK);
        note(root, "Leaves out fees and sudden jumps past the selling price. No borrowed money.");
    }

    private int rank(int index) {
        int place = 1;
        for (Research.Asset other : assets) if (other != null && other.r90 > assets[index].r90) place++;
        return place;
    }

    private void renderPatterns(LinearLayout root, Market.Snapshot market) {
        List<SignalMath.Bar> bars = market.bars;
        if (bars.size() < 60 || !Research.contiguous(bars)) {
            note(root, "Needs 60 daily candles without gaps.");
            return;
        }
        text(root, "We tested 40 classic patterns on crypto from 2020 to November 2026. Two worked as textbooks say, five did the opposite, and the rest showed no clear effect.", 16, SignalWidget.INK, false);
        List<Patterns.Hit> hits = Patterns.detect(bars);
        int shown = 0;
        for (int i = hits.size() - 1; i >= 0; i--) {
            Patterns.Hit h = hits.get(i);
            if (h.index < bars.size() - 7) break;
            boolean weak = Patterns.weak(h.name);
            row(root, Patterns.title(h.name) + "\n" + Patterns.evidence(h.name), DATE.format(Instant.ofEpochSecond(bars.get(h.index).time)), weak ? SignalWidget.RED : SignalWidget.TEXT);
            shown++;
        }
        if (shown == 0) note(root, "None of the 40 patterns appeared in the last 7 days.");
        else note(root, "A red date marks a pattern after which coins tended to do worse.");
        double[] area = Patterns.profile(bars);
        text(root, "Where people traded, last 60 days", 16, SignalWidget.INK, true);
        row(root, "Busiest price", Movers.price(area[0]), SignalWidget.INK);
        row(root, "Most trading\n70% happened between these prices", Movers.price(area[1]) + " to " + Movers.price(area[2]), SignalWidget.INK);
        note(root, "These prices describe the past. They are not a signal.");
    }

    private void renderLeverage(LinearLayout root, Market.Snapshot market) {
        List<SignalMath.Bar> bars = market.bars;
        int days = leverWeek ? 7 : 1;
        if (!Research.contiguous(bars) || Leverage.test(bars, 20, days, true) == null) {
            note(root, "Needs about 70 daily candles without gaps.");
            return;
        }
        text(root, "For learning only, with no real money. Borrowing multiplies gains and losses. If the price moves too far against you, the exchange takes your whole stake, even if the price later recovers.", 16, SignalWidget.INK, false);
        choice(root, "You win if the price", new String[]{"Rises (long)", "Falls (short)"}, leverShort ? 1 : 0, i -> { leverShort = i == 1; root.removeAllViews(); renderLeverage(root, market); });
        choice(root, "You hold for", new String[]{"1 day", "7 days"}, leverWeek ? 1 : 0, i -> { leverWeek = i == 1; root.removeAllViews(); renderLeverage(root, market); });
        int tested = 0;
        for (int x : Leverage.LEVELS) {
            Leverage.Result r = Leverage.test(bars, x, days, !leverShort);
            tested = r.days;
            row(root, x + "x\nLoses everything at " + Movers.price(Leverage.exit(market.price, x, !leverShort)) + String.format(Locale.US, ", a %.1f%% ", 100 * Leverage.room(x)) + (leverShort ? "rise" : "fall"),
                String.format(Locale.US, "%.0f%% lost everything\n%.0f%% lost money", 100 * r.wiped, 100 * r.lost), r.wiped >= .05 ? SignalWidget.RED : SignalWidget.INK);
        }
        note(root, "This is what would have happened if you had started on each of the last " + tested + " days.");
        note(root, "We give no long or short signal. Our direction models were right 52% to 54% of the time over a day, no better than always saying fall (54%). "
            + "Figures assume 0.5% maintenance margin and 0.1% cost, and leave out funding. Real exchanges can close you earlier.");
    }

    private void loadDives() {
        long now = System.currentTimeMillis();
        if (divesLoading || dives != null && now - divesAt < 6 * REFRESH_MS && now >= divesAt) return;
        divesLoading = true;
        io.execute(() -> {
            DeepDive[] latest = null;
            try {
                latest = Market.deepDives();
            } catch (Exception e) {
                // The card says the facts are unavailable.
            }
            DeepDive[] result = latest;
            runOnUiThread(() -> {
                if (isDestroyed()) return;
                divesLoading = false;
                if (result != null) {
                    dives = result;
                    divesAt = System.currentTimeMillis();
                }
                if (tab == RESEARCH) render();
            });
        });
    }

    private void renderTechnical(LinearLayout card, Market.Snapshot market) {
        long now = System.currentTimeMillis();
        boolean live = fourHourCoin == coin && fourHour != null && Technical.current(fourHour.bars, Technical.FOUR_HOURS, now);
        double price = live && fourHour.fetched > market.fetched ? fourHour.price : market.price;
        Technical.Frame week = Technical.frame(Technical.weekly(market.bars), 7 * Research.DAY),
            day = Technical.frame(market.bars, Research.DAY),
            hours = live ? Technical.frame(fourHour.bars, Technical.FOUR_HOURS) : null;
        Technical.Daily d = Technical.daily(market.bars, price);
        String summary = Technical.summary(week, day, hours);
        text(card, "The chart now", 16, SignalWidget.INK, true).setPadding(0, dp(18), 0, 0);
        text(card, summary, 19, summary.endsWith("ptrend") ? SignalWidget.GREEN
            : summary.endsWith("owntrend") ? SignalWidget.RED : SignalWidget.AMBER, true);
        frameRow(card, "Weekly", week, "weeks", "Not enough history");
        frameRow(card, "Daily", day, "days", "Not enough history");
        frameRow(card, "4-hour", hours, "candles", fourHourLoading ? "Loading…" : "Unavailable");
        text(card, "Price levels", 16, SignalWidget.INK, true);
        row(card, "Next price where it turned down\nResistance", levelText(d.resistance, price), SignalWidget.INK);
        row(card, "Next price where it turned up\nSupport", levelText(d.support, price), SignalWidget.INK);
        text(card, "Strength", 16, SignalWidget.INK, true);
        row(card, "Strength of the trend\nADX, 14 days. Above 25 is strong", Math.round(d.adx) + (d.adx >= 25 ? ", strong" : d.adx >= 20 ? ", building" : ", weak"), SignalWidget.INK);
        if (day != null) row(card, "Momentum\nDaily MACD", (day.macd > 0 ? "Above" : "Below") + " signal, " + (day.macdRising ? "improving" : "weakening"), SignalWidget.INK);
        row(card, "Last day's volume", Double.isFinite(d.volumeRatio) ? String.format(Locale.US, "%.1f× 20-day average", d.volumeRatio) : "—", SignalWidget.INK);
        text(card, "Up means price above the 20-period average and that above the 50. Levels are swing highs and lows from the last 180 days. "
            + "This describes the chart now. It has not been tested as a trading signal.", 14, SignalWidget.TEXT, false);
    }

    private void frameRow(LinearLayout root, String label, Technical.Frame f, String unit, String missing) {
        row(root, label, f == null ? missing : f.trend + ", " + f.age + " " + (f.age == 1 ? unit.substring(0, unit.length() - 1) : unit)
            + ", RSI " + Math.round(f.rsi), f == null ? SignalWidget.TEXT : f.trend.equals("Up") ? SignalWidget.GREEN
            : f.trend.equals("Down") ? SignalWidget.RED : SignalWidget.AMBER);
    }

    private static String levelText(double level, double price) {
        return Double.isNaN(level) ? "None in 180 days" : Market.price(level) + ", " + signed(100 * (level / price - 1));
    }

    // ---- My money

    private void renderPortfolio() {
        title(content, "My money");
        boolean any = held("USD") > 0;
        for (String c : Market.COINS) any |= held(c) > 0;
        if (editing || !any) {
            renderForm(any);
            return;
        }
        results = stack();
        content.addView(results);
        renderRisk();
        button(content, "Change my coins or limit", () -> { editing = true; scroll.scrollTo(0, 0); render(); });
    }

    private void renderForm(boolean any) {
        editing = true;
        text(content, "Enter what you own and the most you could accept losing. It stays on this phone.", 16, SignalWidget.INK, false);
        LinearLayout inputs = group(content, "How many coins you have");
        for (int i = 0; i < N; i++) input(inputs, NAMES[i], Market.COINS[i], "hold_" + Market.COINS[i], "0");
        LinearLayout money = group(content, "Money and limit");
        input(money, "Cash", "US dollars", "hold_USD", "0");
        input(money, "Most I could accept losing", "Percent of all my money", "loss_limit", "20");
        button(content, "Show my plan", () -> {
            View focused = getCurrentFocus();
            if (focused != null) focused.clearFocus();
            getSystemService(android.view.inputmethod.InputMethodManager.class).hideSoftInputFromWindow(content.getWindowToken(), 0);
            boolean entered = held("USD") > 0;
            for (String c : Market.COINS) entered |= held(c) > 0;
            if (!entered) {
                Toast.makeText(this, "Enter at least one coin or some cash.", Toast.LENGTH_LONG).show();
                return;
            }
            editing = false;
            scroll.scrollTo(0, 0);
            render();
        });
    }

    private void input(LinearLayout root, String label, String unit, String key, String hint) {
        line(root);
        LinearLayout line = new LinearLayout(this), words = stack();
        line.setGravity(Gravity.CENTER_VERTICAL);
        line.setMinimumHeight(dp(64));
        TextView title = text(words, label, 16, SignalWidget.INK, true);
        title.setPadding(0, 0, 0, 0);
        text(words, unit, 14, SignalWidget.TEXT, false).setPadding(0, 0, 0, 0);
        line.addView(words, new LinearLayout.LayoutParams(0, -2, 3));
        EditText field = new EditText(this);
        field.setId(View.generateViewId());
        // Restored text belongs in preferences; generated view IDs can change between instances.
        field.setSaveEnabled(false);
        title.setLabelFor(field.getId());
        field.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL);
        field.setHint(hint);
        field.setGravity(Gravity.END);
        field.setMinHeight(dp(48));
        field.setText(Market.prefs(this).getString(key, ""));
        field.addTextChangedListener(new android.text.TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override public void afterTextChanged(android.text.Editable s) {
                String value = s.toString().trim();
                if (!value.isEmpty() && amount(value) < 0) { field.setError("Enter a number from 0 to 1 trillion"); return; }
                Market.prefs(DeskActivity.this).edit().putString(key, value).apply();
            }
        });
        line.addView(field, new LinearLayout.LayoutParams(0, -2, 2));
        root.addView(line);
    }

    /** Negative when the text is not a usable amount. */
    private static double amount(String value) {
        try {
            double n = Double.parseDouble(value);
            return n >= 0 && n <= 1e12 ? n : -1;
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    private double held(String symbol) { return Math.max(0, amount(Market.prefs(this).getString("hold_" + symbol, ""))); }

    private double equity() {
        double total = held("USD");
        for (int i = 0; i < N; i++) {
            double quantity = held(Market.COINS[i]);
            if (quantity > 0 && markets[i] == null) return 0;
            if (quantity > 0) total += quantity * markets[i].price;
        }
        return total;
    }

    private void renderRisk() {
        results.removeAllViews();
        renderStatus(results);
        double[] values = new double[N], measured = new double[N];
        List<String> brief = new ArrayList<>();
        double cash = held("USD");
        boolean any = false;
        for (int i = 0; i < N; i++) {
            double quantity = held(Market.COINS[i]);
            if (quantity <= 0) continue;
            any = true;
            if (markets[i] == null || i == 0 && assets[i] == null) {
                text(results, (loading ? "Loading " : "Your plan needs price history for ") + NAMES[i] + ".", 16, SignalWidget.AMBER, false);
                return;
            }
            values[i] = quantity * markets[i].price;
            if (assets[i] == null) brief.add(NAMES[i]); else measured[i] = values[i];
        }
        renderPlan(values, cash);
        if (!any) return;
        LinearLayout more = group(results, "Look deeper");
        String left = brief.isEmpty() ? "" : String.join(", ", brief) + (brief.size() == 1 ? " has" : " have") + " less than a year of prices, so these figures leave " + (brief.size() == 1 ? "it" : "them") + " out. The plan above includes " + (brief.size() == 1 ? "it." : "them.");
        Research.Portfolio p = Arrays.stream(measured).sum() <= 0 ? null : Research.portfolio(measured, cash, series());
        if (p == null) {
            text(more, left.isEmpty() ? "The detailed figures need current Bitcoin history." : left, 16, SignalWidget.AMBER, false);
            return;
        }
        section(more, "What if", "Losses in past and imagined falls", body -> {
            if (!left.isEmpty()) note(body, left);
            row(body, "Bitcoin falls 20%\nOther coins follow as they usually do", signedDollars(-.2 * p.beta * p.total), SignalWidget.RED);
            row(body, "Every coin falls 30%", signedDollars(-.3 * (p.total - cash)), SignalWidget.RED);
            row(body, "The worst day of the last year again", signedDollars(p.worstDay / 100 * p.total), SignalWidget.RED);
            row(body, "The worst fall of the last year again", "−" + loss(p, p.maxDrawdown), SignalWidget.RED);
        });
        section(more, "Which coin adds the most risk", "Share of your money against share of the swings", body -> {
            for (int i = 0; i < N; i++) if (measured[i] > 0)
                row(body, NAMES[i] + "\n" + percent(100 * p.weight[i]) + " of your money. For equal swings it would be " + percent(100 * p.inverseVol[i]), percent(100 * p.riskShare[i]) + " of risk", SignalWidget.INK);
            if (cash > 0) row(body, "Cash", percent(100 * cash / p.total) + " of money", SignalWidget.INK);
            note(body, (left.isEmpty() ? "" : left + " ") + "The equal-swings figure is for comparison. It is not advice to trade.");
        });
        section(more, "Risk numbers", "Measured from the last 365 days", body -> {
            if (!left.isEmpty()) note(body, left);
            row(body, "A bad day\n19 of 20 days lose less than this", loss(p, p.var95), SignalWidget.INK);
            row(body, "A very bad day\nAverage of the worst 1 in 20", loss(p, p.es95), SignalWidget.INK);
            row(body, "How jumpy your money is\nYearly swing", percent(p.vol), SignalWidget.INK);
            row(body, "Move when Bitcoin moves 1%\nBeta", number(p.beta) + "%", SignalWidget.INK);
            row(body, "Spread of risk\nNear 1 means your coins move together", number(p.diversification), SignalWidget.INK);
        });
        line(more);
    }

    private void renderPlan(double[] values, double cash) {
        double chosen = amount(Market.prefs(this).getString("loss_limit", "")), limit = chosen > 0 ? chosen : 20;
        boolean known = lagRisk != null && lagRisk.current(System.currentTimeMillis());
        int[] fifth = new int[N];
        if (known) for (LagRisk.Coin c : lagRisk.coins) for (int i = 0; i < N; i++) if (Market.COINS[i].equals(c.symbol)) fifth[i] = c.fifth;
        Plan p = Plan.make(Market.COINS, values, cash, limit, assets, fifth, series());
        if (p == null) {
            text(results, loading ? "Loading price history…" : "No plan yet. Current price history is missing.", 16, SignalWidget.AMBER, false);
            return;
        }
        figure(results, dollars(p.total));
        LinearLayout plan = answer(results);
        text(plan, p.reduce > 0 ? "More risk than you want" : p.add > 0 ? "Room to add " + dollars(p.add) : p.held.isEmpty() ? "Keep cash for now" : "Within your limit",
            24, p.reduce > 0 ? SignalWidget.RED : p.add > 0 ? SignalWidget.GREEN : SignalWidget.INK, true);
        String most = "Your limit is " + dollars(p.limit) + ", " + shortPercent(Math.min(limit, 100)) + " of your money.";
        if (p.held.isEmpty()) text(plan, most, 16, SignalWidget.INK, false);
        else {
            text(plan, "In a crash you could lose about " + dollars(p.atRisk) + ". " + most, 16, SignalWidget.INK, false);
            Meter meter = new Meter(this, p.atRisk / p.total, p.limit / p.total, p.reduce > 0 ? SignalWidget.RED : ACCENT);
            meter.setContentDescription("Crash loss " + percent(100 * p.atRisk / p.total) + " of your money, limit " + percent(Math.min(limit, 100)));
            plan.addView(meter, new LinearLayout.LayoutParams(-1, dp(32)));
            note(plan, "The bar is the crash loss out of all your money. The mark is your limit.");
        }

        if (!p.held.isEmpty()) {
            LinearLayout check = group(results, p.reduce > 0 ? "To get back inside your limit" : "Your coins");
            if (p.reduce > 0) text(check, "Move about " + dollars(p.reduce) + " from coins to cash. This takes the same share from every coin.", 16, SignalWidget.INK, false);
            for (Plan.Coin c : p.held) {
                line(check);
                row(check, name(c.name) + "\nYou have " + dollars(c.value) + ". It could fall " + Math.round(100 * c.fall) + "% in a crash", c.reduce >= 1 ? "Reduce by " + dollars(c.reduce) : c.warnings.isEmpty() ? "No warnings" : c.warnings.size() + (c.warnings.size() == 1 ? " warning" : " warnings"),
                    c.reduce >= 1 ? SignalWidget.RED : c.warnings.isEmpty() ? SignalWidget.GREEN : SignalWidget.AMBER);
                if (!c.warnings.isEmpty()) note(check, "• " + String.join("\n• ", c.warnings));
            }
            line(check);
            if (p.reduce > 0) note(check, "You can cut coins with warnings more and others less. Selling can have fees and tax.");
        }

        LinearLayout fresh = group(results, "New money");
        if (p.reduce > 0) text(fresh, "Do not add coins until your risk is back inside your limit.", 16, SignalWidget.INK, false);
        else if (p.add < 1) text(fresh, cash <= 0 ? "Enter cash to see amounts." : p.ideas.isEmpty() ? "None of the " + N + " coins passes every check today, so the plan is to wait in cash." : "Your limit is already used.", 16, SignalWidget.INK, false);
        else for (Plan.Coin c : p.ideas) row(fresh, name(c.name), "up to " + dollars(c.add), SignalWidget.GREEN);
        if (p.reduce <= 0 && !p.rejected.isEmpty()) section(fresh, "Coins that do not pass today", p.rejected.size() + " of " + N, body -> {
            for (Map.Entry<String, String> e : p.rejected.entrySet()) row(body, name(e.getKey()) + "\n" + e.getValue(), "", SignalWidget.INK);
        });
        section(fresh, "How this plan works", "The crash case and the checks", body -> {
            note(body, "The crash case assumes every coin falls together by 50%, or by its own worst fall of the last year if larger, and by 80% if it has less than a year of prices. Real falls can be worse: Bitcoin fell 77% between 2021 and 2022.");
            note(body, "A coin passes for new money if it is above its 200-day average, up over 90 days" + (known ? ", and not in today's weak group" : "") + ". Calmer coins get more, and no coin gets more than a quarter of your money."
                + (known ? "" : " Today's weak-coin call is not available, so it was not used."));
        });
        line(fresh);
        text(fresh, "These checks limit losses. They do not promise a profit: in our tests a trend filter mainly helped by holding less, and it lost money after costs from May 2025 to November 2026. This is not financial advice.", 14, SignalWidget.AMBER, false);
    }

    private static String name(String symbol) { return NAMES[Arrays.asList(Market.COINS).indexOf(symbol)]; }

    // ---- Explore

    private void renderExplore() {
        title(content, "Explore");
        choice(content, null, new String[]{"Rising now", "Weak today"}, showLag ? 1 : 0, i -> { showLag = i == 1; render(); loadTab(); });
        if (showLag) renderLagRisk(); else renderMovers();
        LinearLayout tools = group(content, "More tools");
        link(tools, "Paper forecasts", "An older model that did not pass our tests", ForecastActivity.class);
        link(tools, "Home screen widget", "Choose its coin and timeframe", MainActivity.class);
        line(tools);
    }

    private void link(LinearLayout root, String title, String hint, Class<?> screen) {
        line(root);
        LinearLayout item = stack();
        item.setGravity(Gravity.CENTER_VERTICAL);
        item.setMinimumHeight(dp(64));
        text(item, title, 16, ACCENT, true).setPadding(0, 0, 0, dp(2));
        text(item, hint, 14, SignalWidget.TEXT, false).setPadding(0, 0, 0, 0);
        item.setOnClickListener(v -> startActivity(new Intent(this, screen)));
        root.addView(item);
    }

    private void reasoning(LinearLayout root, LagRisk r, LagRisk.Coin c) {
        text(root, c.fifth == 1 ? "Likely to do worse than most coins" : c.fifth == 5 ? "Likely to do better than most coins" : "No clear edge either way", 19, c.fifth == 1 ? SignalWidget.RED : c.fifth == 5 ? SignalWidget.GREEN : SignalWidget.INK, true);
        row(root, "Chance of doing worse than the middle coin\n50% is a coin flip", percent(100 * c.lag), SignalWidget.INK);
        row(root, "Expected place\n0 is the worst coin, 100 the best", String.format(Locale.US, "%.0f", r.place(c)), SignalWidget.INK);
        bullets(root, "It may do worse because", c.down, SignalWidget.RED);
        bullets(root, "It may do better because", c.up, SignalWidget.GREEN);
        note(root, "This is a small tilt, not a promise. A coin can beat the others and still fall. The engine does not see news, hacks or coin releases.");
    }

    private void renderLagRisk() {
        text(content, "Large coins that look likely to do worse than the others over one day. It does not say that they will fall.", 16, SignalWidget.INK, false);
        if (lagLoading) note(content, "Loading today's call…");
        else if (lagFailed) text(content, "Today's call is not available. It may not be published yet, or you may be offline.", 14, SignalWidget.AMBER, false);
        LagRisk r = lagRisk;
        if (r != null && !r.current(System.currentTimeMillis())) {
            text(content, "The last call ended " + UTC.format(Instant.ofEpochMilli(r.to)) + ". A new call normally appears between 11:30 and 16:00 UTC.", 16, SignalWidget.AMBER, false);
        } else if (r != null) {
            note(content, "For " + UTC.format(Instant.ofEpochMilli(r.from)) + " to " + UTC.format(Instant.ofEpochMilli(r.to)));
            String[] names = new String[r.coins.size()];
            for (int i = 0; i < names.length; i++) names[i] = r.coins.get(i).symbol + (r.coins.get(i).fifth == 1 ? ", weak" : "");
            lagCoin = Math.min(lagCoin, names.length - 1);
            Spinner picker = picker(content, "Coin, weakest first", names, lagCoin);
            picker.setOnItemSelectedListener(listener(() -> {
                if (picker.getSelectedItemPosition() == lagCoin) return;
                lagCoin = picker.getSelectedItemPosition();
                render();
            }));
            LagRisk.Coin c = r.coins.get(lagCoin);
            reasoning(answer(content), r, c);
            section(content, "The math", "How each input moved the score", body -> {
                note(body, "Expected place is 50 plus each input's share. A machine-learning model sets the shares.");
                row(body, "Middle coin", "50.00", SignalWidget.INK);
                row(body, "Model constant", String.format(Locale.US, "%+.2f", r.base), SignalWidget.INK);
                for (int i : r.order(c)) row(body, r.labels.get(i), String.format(Locale.US, "%+.2f", c.part[i]), c.part[i] < 0 ? SignalWidget.RED : SignalWidget.GREEN);
                row(body, "Expected place", String.format(Locale.US, "%.2f", r.place(c)), SignalWidget.INK);
            });
        }
        if (r != null) {
            section(content, "Track record", "How often the engine was right", body -> {
                row(body, "Past test: weak coins that did worse\n" + r.testedDays + " days, January 2024 to November 2026", percent(r.testedLagged), SignalWidget.INK);
                row(body, "Live: weak coins that did worse\n" + r.liveDays + (r.liveDays == 1 ? " day marked" : " days marked"), percent(r.liveLagged), SignalWidget.INK);
                if (r.liveDays > 0) row(body, "Live: the older engine on the same days", percent(r.firstLagged), SignalWidget.INK);
                if (r.liveDays > 0) row(body, "Live forecast error (Brier)\nAlways saying 50% scores 0.2500", String.format(Locale.US, "%.4f", r.brier), SignalWidget.INK);
                if (Double.isFinite(r.liveT)) row(body, "Live t-statistic\nAbove 2 is unlikely to be luck", number(r.liveT), SignalWidget.INK);
                note(body, "Every call is saved before its 24 hours begin and marked afterwards, wrong calls included. This record needs about two months of live days before it means much. Trading on the score lost money after fees in the past test.");
            });
            line(content);
        }
        note(content, "Covers up to 100 of the most-traded Binance perpetual contracts, using Binance's public data archive.");
        if (!lagLoading) button(content, "Check for a new call", () -> loadLagRisk(true));
    }

    private void renderMovers() {
        text(content, "Established coins that already rose in the last 24 hours. This does not say what rises next.", 16, SignalWidget.INK, false);
        if (moversLoading) note(content, "Scanning 1,000 coins…");
        else if (moversFailed) text(content, "The scan failed. The free data service may be busy. Wait a minute and try again.", 14, SignalWidget.AMBER, false);
        if (movers != null) {
            note(content, UTC.format(Instant.ofEpochMilli(moversAt)) + ". " + movers.passed + " of " + movers.scanned + " coins passed our checks, and " + movers.gainers.size() + " rose at least 1%.");
            if (movers.gainers.isEmpty()) text(content, "No established coin is up at least 1%.", 16, SignalWidget.INK, false);
            // The jump warning is the same for every coin in a band, so it is said once.
            for (Movers.Coin c : movers.gainers) if (c.change >= Movers.BIG_JUMP) {
                text(content, "Be careful with big jumps", 16, SignalWidget.AMBER, true);
                note(content, Movers.risks(c).get(0) + ".");
                break;
            }
            int show = allMovers ? movers.gainers.size() : Math.min(10, movers.gainers.size());
            for (Movers.Coin c : movers.gainers.subList(0, show)) {
                line(content);
                row(content, c.name + " (" + c.symbol + ")\n" + Movers.price(c.price) + ". Worth " + big(c.cap), String.format(Locale.US, "%+,.1f%%", c.change), SignalWidget.GREEN);
                List<String> risks = new ArrayList<>(Movers.risks(c));
                if (c.change >= Movers.BIG_JUMP) risks.remove(0);
                if (!risks.isEmpty()) text(content, String.join(". ", risks) + ".", 14, SignalWidget.AMBER, false).setPadding(0, 0, 0, dp(9));
            }
            line(content);
            if (show < movers.gainers.size()) button(content, "Show all " + movers.gainers.size() + " coins", () -> { allMovers = true; render(); });
        }
        if (!moversLoading) button(content, "Scan again", () -> loadMovers(true));
        section(content, "How coins are checked", "Small, thin and look-alike coins are hidden", body -> {
            if (movers != null) {
                row(body, "Hidden: not sold for dollars on Kraken", movers.unlisted + "", SignalWidget.INK);
                row(body, "Hidden: price differs from Kraken\nIt may be another coin with the same symbol", movers.mismatched + "", SignalWidget.INK);
                row(body, "Hidden: too small or thinly traded", movers.small + "", SignalWidget.INK);
            }
            note(body, "A coin needs a live Kraken USD market with $100,000 daily volume, $50 million market value and $1 million total daily volume. "
                + "This removes most throwaway coins. It cannot prove a project is honest, and a listed coin can still collapse.");
            note(body, "The jump test covers 1,580 cases among the 100 most-traded Binance perpetual contracts, delisted coins included, from July 2024 to November 2026.");
            note(body, "Data provided by CoinGecko, covering its 1,000 most-traded coins, and Kraken.");
        });
        line(content);
    }

    // ---- Shared

    private void bullets(LinearLayout root, String title, List<String> lines, int color) {
        if (lines.isEmpty()) return;
        text(root, title, 16, color, true);
        for (String line : lines) text(root, line, 16, SignalWidget.INK, false);
    }

    /** A label may carry a second, quieter line that explains it. */
    private void row(LinearLayout root, String label, String value, int color) {
        LinearLayout line = new LinearLayout(this), left = stack();
        line.setGravity(Gravity.CENTER_VERTICAL);
        line.setPadding(0, dp(9), 0, dp(9));
        String[] parts = label.split("\n", 2);
        text(left, parts[0], 16, SignalWidget.INK, false).setPadding(0, 0, 0, 0);
        if (parts.length > 1) text(left, parts[1], 14, SignalWidget.TEXT, false).setPadding(0, dp(1), 0, 0);
        TextView right = new TextView(this);
        right.setText(value);
        right.setTextSize(16);
        right.setTypeface(MEDIUM);
        right.setFontFeatureSettings("tnum");
        right.setTextColor(getColor(color));
        right.setGravity(Gravity.END);
        if (getResources().getConfiguration().fontScale > 1.3f) {
            // Large text needs the full width, so the value goes under its label.
            line.setOrientation(LinearLayout.VERTICAL);
            line.setGravity(Gravity.START);
            line.addView(left);
            line.addView(right);
        } else {
            line.addView(left, new LinearLayout.LayoutParams(0, -2, 1));
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-2, -2);
            params.setMarginStart(dp(16));
            line.addView(right, params);
        }
        root.addView(line);
    }

    private static String loss(Research.Portfolio p, double pct) { return dollars(p.total * pct / 100) + ", " + percent(pct); }
    private static String signed(double n) { return Double.isFinite(n) ? String.format(Locale.US, "%+.1f%%", n) : "—"; }
    private static String percent(double n) { return Double.isFinite(n) ? String.format(Locale.US, "%.1f%%", n) : "—"; }
    private static String shortPercent(double n) { return String.format(Locale.US, n == Math.rint(n) ? "%.0f%%" : "%.1f%%", n); }
    private static String number(double n) { return Double.isFinite(n) ? String.format(Locale.US, "%.2f", n) : "—"; }
    private static String dollars(double n) { return Double.isFinite(n) ? String.format(Locale.US, "$%,.0f", n) : "—"; }
    private static String big(double n) {
        return !(n >= 1e6) ? dollars(n) : n >= 1e12 ? String.format(Locale.US, "$%.1f trillion", n / 1e12) : n >= 1e9 ? String.format(Locale.US, "$%.1f billion", n / 1e9) : String.format(Locale.US, "$%.0f million", n / 1e6);
    }
    private static String signedDollars(double n) { return Double.isFinite(n) ? (n < 0 ? "−" : "+") + dollars(Math.abs(n)) : "—"; }
}

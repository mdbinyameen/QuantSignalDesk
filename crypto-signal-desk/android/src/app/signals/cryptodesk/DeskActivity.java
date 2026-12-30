package app.signals.cryptodesk;

import android.content.Intent;
import android.os.Bundle;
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
    private static final long REFRESH_MS = 15 * 60_000L;
    private static final double RISK_PCT = 1, STOP_ATRS = 2;
    private static final DateTimeFormatter UTC =
        DateTimeFormatter.ofPattern("MMM d, HH:mm 'UTC'", Locale.US).withZone(ZoneOffset.UTC);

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
    private boolean booksLoading, showBooks, showFutures;
    private boolean leverShort, leverWeek;
    private LagRisk lagRisk;
    private DeepDive[] dives;
    private long divesAt;
    private boolean divesLoading;
    private long lagAt;
    private boolean lagLoading, lagFailed, showLag;
    private int lagCoin;
    private ScrollView scroll;
    private LinearLayout content, results;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().setStatusBarColor(getColor(BACKGROUND));
        getWindow().setNavigationBarColor(getColor(PANEL));
        tab = state == null ? getIntent().getIntExtra("tab", MARKETS) : state.getInt("tab", MARKETS);
        LinearLayout root = stack();
        root.setBackgroundColor(getColor(BACKGROUND));
        scroll = new ScrollView(this);
        content = stack();
        content.setPadding(dp(20), dp(12), dp(20), dp(24));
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
        if (tab == RESEARCH && showBooks) loadBooks(false);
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
        open(intent.getIntExtra("tab", tab));
    }

    @Override void open(int index) {
        if (index == TABS.length - 1) {
            startActivity(new Intent(this, ForecastActivity.class));
            return;
        }
        tab = index;
        scroll.scrollTo(0, 0);
        render();
        if (tab == MOVERS) loadTab();
        if (tab == PORTFOLIO || tab == RESEARCH) loadLagRisk(false);
        if (tab == RESEARCH) loadDives();
        if (tab == RESEARCH && showBooks) loadBooks(false);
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
                if (tab != RESEARCH || !showBooks) return;
                render();
                if (index != coin) loadBooks(false);
            });
        });
    }

    private void renderBooks() {
        Venues.Result r = booksCoin == coin ? books : null;
        if (booksLoading) text(content, "Reading " + Market.COINS[coin] + " order books from nine exchanges…", 14, SignalWidget.TEXT, false);
        if (r != null && r.books.isEmpty()) text(content, "No exchange answered. Check your connection.", 15, SignalWidget.AMBER, false);
        else if (r != null) {
            List<Depth.Book> spot = Depth.only(r.books, false), futures = Depth.only(r.books, true), shown = showFutures ? futures : spot;
            text(content, "Snapshot at " + UTC.format(Instant.ofEpochMilli(r.time)) + " · " + spot.size() + " spot and " + futures.size() + " futures books"
                + (r.missing.isEmpty() ? "" : "\nNo usable data: " + String.join(", ", r.missing)), 13, SignalWidget.TEXT, false);

            Depth.Near s = Depth.near(spot), f = Depth.near(futures);
            LinearLayout reading = card(content);
            text(reading, "Spot, futures and options", 18, SignalWidget.INK, true);
            text(reading, Depth.reading(s.balance(), f.balance()), 15, SignalWidget.INK, false);
            nearRows(reading, "Spot", s);
            nearRows(reading, "Futures", f);
            row(reading, "Futures price against spot", String.format(Locale.US, "%+.3f%%", 100 * Depth.premium(r.books)), SignalWidget.INK);
            if (r.options != null) {
                Depth.Options o = r.options;
                row(reading, "Options: expected daily move\nFrom Deribit prices, up or down", "±" + percent(o.dayMove()), SignalWidget.INK);
                row(reading, "Options: puts per call\nOpen contracts", number(o.puts / o.calls), SignalWidget.INK);
                row(reading, "Strikes with most open contracts\nCall / put", dollars(o.callStrike) + " / " + dollars(o.putStrike), SignalWidget.INK);
            } else if (!Venues.hasOptions(coin)) text(reading, "Options are shown for BTC and ETH only.", 13, SignalWidget.TEXT, false);
            text(reading, "Balance compares buy and sell orders within 0.25% of the price: +100% is all buy orders, −100% all sell orders. None of these readings has been tested as a predictor, so they do not change the lag-risk score.", 13, SignalWidget.TEXT, false);

            LinearLayout heat = card(content);
            text(heat, "Liquidity heatmap", 18, SignalWidget.INK, true);
            Spinner kind = picker(heat, "Market", new String[]{"Spot", "Futures"}, showFutures ? 1 : 0);
            kind.setOnItemSelectedListener(listener(() -> {
                if ((kind.getSelectedItemPosition() == 1) == showFutures) return;
                showFutures = !showFutures;
                render();
            }));
            if (shown.isEmpty()) text(heat, "No data for this market.", 15, SignalWidget.TEXT, false);
            else {
                TextView detail = new TextView(this);
                HeatMap map = new HeatMap(this, shown, detail::setText);
                heat.addView(map, new LinearLayout.LayoutParams(-1, dp(340)));
                detail.setText("Tap a cell for its amount.");
                detail.setTextSize(14);
                detail.setTextColor(getColor(SignalWidget.INK));
                detail.setPadding(0, dp(6), 0, dp(6));
                heat.addView(detail);
                text(heat, "Red rows are sell orders above the price, green rows buy orders below it. Stronger colour means more dollars. A dot means the free feed does not reach that far.", 13, SignalWidget.TEXT, false);
                walls(heat, "Sell walls", Depth.walls(shown, false), Depth.mid(shown), SignalWidget.RED);
                walls(heat, "Buy walls", Depth.walls(shown, true), Depth.mid(shown), SignalWidget.GREEN);
                text(heat, "A wall holds at least 2.5 times what the same exchanges usually hold per row. Large orders can be fake and vanish in seconds.", 13, SignalWidget.TEXT, false);
            }

            LinearLayout cost = card(content);
            text(cost, "What a spot order would cost", 18, SignalWidget.INK, true);
            String[] amounts = new String[SIZES.length];
            for (int i = 0; i < amounts.length; i++) amounts[i] = dollars(SIZES[i]);
            Spinner amount = picker(cost, "Order size", amounts, size);
            amount.setOnItemSelectedListener(listener(() -> {
                if (amount.getSelectedItemPosition() == size) return;
                size = amount.getSelectedItemPosition();
                render();
            }));
            for (Depth.Book b : spot) row(cost, b.venue, slip(b.slip(SIZES[size], true)) + " buy   " + slip(b.slip(SIZES[size], false)) + " sell", SignalWidget.INK);
            text(cost, "Price slip against the middle price for an immediate order. Trading fees are extra and usually larger. Some exchanges listed here may not serve your country.", 13, SignalWidget.TEXT, false);
        }
        if (!booksLoading) button(content, "Refresh", () -> loadBooks(true));
        text(content, "Each refresh contacts the nine exchanges, and Deribit for BTC and ETH, directly from this phone and can use over 1 MB of data. Sizes quoted in USDT are treated as dollars.", 13, SignalWidget.TEXT, false);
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

    private void reasoning(LinearLayout root, LagRisk r, LagRisk.Coin c) {
        text(root, LagRisk.verdict(c), 27, c.fifth == 1 ? SignalWidget.RED : c.fifth == 5 ? SignalWidget.GREEN : SignalWidget.AMBER, true);
        row(root, "Expected place, 0 worst to 100 best", String.format(Locale.US, "%.0f", r.place(c)), SignalWidget.INK);
        row(root, "Chance of doing worse than the middle coin", percent(100 * c.lag), SignalWidget.INK);
        bullets(root, "Reasons it may do worse", c.down, SignalWidget.RED);
        bullets(root, "Reasons it may do better", c.up, SignalWidget.GREEN);
        text(root, "50% would be a coin flip, so this is a small tilt, not a promise. The engine does not see news, hacks or token unlocks.", 13, SignalWidget.TEXT, false);
    }

    private void renderLagRisk() {
        text(content, "Which liquid coins look more likely to do worse than the middle coin over one day. It does not say a coin will fall, and it is not advice to trade.", 15, SignalWidget.TEXT, false);
        if (lagLoading) text(content, "Loading today's call…", 14, SignalWidget.TEXT, false);
        else if (lagFailed) text(content, "Could not load the latest call. Check your connection.", 14, SignalWidget.AMBER, false);
        LagRisk r = lagRisk;
        if (r != null && !r.current(System.currentTimeMillis())) {
            text(content, "The last call ended " + UTC.format(Instant.ofEpochMilli(r.to)) + ". A new call normally appears between 11:30 and 16:00 UTC.", 15, SignalWidget.AMBER, false);
        } else if (r != null) {
            text(content, "Call for " + UTC.format(Instant.ofEpochMilli(r.from)) + " to " + UTC.format(Instant.ofEpochMilli(r.to)), 13, SignalWidget.TEXT, false);
            String[] names = new String[r.coins.size()];
            for (int i = 0; i < names.length; i++) names[i] = r.coins.get(i).symbol + (r.coins.get(i).fifth == 1 ? " · more likely to lag" : "");
            lagCoin = Math.min(lagCoin, names.length - 1);
            Spinner picker = picker(content, "Coin, highest lag risk first", names, lagCoin);
            picker.setOnItemSelectedListener(listener(() -> {
                if (picker.getSelectedItemPosition() == lagCoin) return;
                lagCoin = picker.getSelectedItemPosition();
                render();
            }));
            LagRisk.Coin c = r.coins.get(lagCoin);
            LinearLayout report = card(content);
            text(report, c.symbol + " report", 18, SignalWidget.INK, true);
            reasoning(report, r, c);
            LinearLayout math = card(content);
            text(math, "The math", 18, SignalWidget.INK, true);
            text(math, "Expected place = 50 + each input's share. 0 is the worst coin and 100 the best. A machine-learning model sets the shares.", 13, SignalWidget.TEXT, false);
            row(math, "Middle coin", "50.00", SignalWidget.INK);
            row(math, "Model constant", String.format(Locale.US, "%+.2f", r.base), SignalWidget.INK);
            for (int i : r.order(c)) row(math, r.labels.get(i), String.format(Locale.US, "%+.2f", c.part[i]), c.part[i] < 0 ? SignalWidget.RED : SignalWidget.GREEN);
            row(math, "Expected place", String.format(Locale.US, "%.2f", r.place(c)), SignalWidget.INK);
        }
        if (r != null) {
            LinearLayout record = card(content);
            text(record, "Track record", 18, SignalWidget.INK, true);
            row(record, "Past test: flagged coins that lagged\n" + r.testedDays + " days, January 2024 to November 2026", percent(r.testedLagged), SignalWidget.INK);
            row(record, "Live: flagged coins that lagged\n" + r.liveDays + (r.liveDays == 1 ? " day marked" : " days marked"), percent(r.liveLagged), SignalWidget.INK);
            if (r.liveDays > 0) row(record, "Live: the older engine on the same days", percent(r.firstLagged), SignalWidget.INK);
            if (r.liveDays > 0) row(record, "Live forecast error (Brier)\nAlways saying 50% scores 0.2500", String.format(Locale.US, "%.4f", r.brier), SignalWidget.INK);
            if (Double.isFinite(r.liveT)) row(record, "Live t-statistic\nAbove 2 is unlikely to be luck", number(r.liveT), SignalWidget.INK);
            text(record, "Every call is saved before its 24 hours begin and marked afterwards, wrong calls included. About two months of live days are needed before this record means much. "
                + "Trading on the score lost money after fees in the past test.", 13, SignalWidget.TEXT, false);
        }
        if (!lagLoading) button(content, "Refresh", () -> loadLagRisk(true));
        text(content, "Covers up to 100 of the most-traded Binance perpetual contracts, using Binance's public data archive.", 13, SignalWidget.TEXT, false);
    }

    private void renderMovers() {
        text(content, "Movers", 29, SignalWidget.INK, true);
        Spinner view = picker(content, "Show", new String[]{"Rising now", "Lag risk"}, showLag ? 1 : 0);
        view.setOnItemSelectedListener(listener(() -> {
            if ((view.getSelectedItemPosition() == 1) == showLag) return;
            showLag = !showLag;
            render();
            if (showLag) loadLagRisk(false);
            else loadMovers(false);
        }));
        if (showLag) {
            renderLagRisk();
            return;
        }
        text(content, "Established coins that have already risen in the last 24 hours. This does not predict what rises next and is not advice to buy.", 15, SignalWidget.TEXT, false);
        if (moversLoading) text(content, "Scanning 1,000 coins…", 14, SignalWidget.TEXT, false);
        else if (moversFailed) text(content, "Scan failed. The free data service may be busy. Wait a minute and try again.", 14, SignalWidget.AMBER, false);
        if (movers != null) {
            text(content, UTC.format(Instant.ofEpochMilli(moversAt)) + " · " + movers.passed + " of " + movers.scanned + " coins passed, "
                + movers.gainers.size() + " up at least 1%", 13, SignalWidget.TEXT, false);
            if (movers.gainers.isEmpty()) text(content, "No established coin is up at least 1%.", 15, SignalWidget.TEXT, false);
            for (Movers.Coin c : movers.gainers) {
                LinearLayout item = card(content);
                row(item, c.symbol + " · " + c.name, String.format(Locale.US, "%+,.1f%%", c.change), SignalWidget.GREEN);
                text(item, Movers.price(c.price) + "\nMarket value " + dollars(c.cap) + "\n24h volume " + dollars(c.volume), 14, SignalWidget.TEXT, false);
                List<String> risks = Movers.risks(c);
                if (!risks.isEmpty()) text(item, "• " + String.join("\n• ", risks), 13, SignalWidget.AMBER, false);
            }
        }
        if (!moversLoading) button(content, "Scan again", () -> loadMovers(true));
        LinearLayout rules = card(content);
        text(rules, "How coins are screened", 18, SignalWidget.INK, true);
        if (movers != null) {
            row(rules, "Hidden: no Kraken USD market", movers.unlisted + "", SignalWidget.INK);
            row(rules, "Hidden: price differs from Kraken, so it may be another coin with the same symbol", movers.mismatched + "", SignalWidget.INK);
            row(rules, "Hidden: too small or thinly traded", movers.small + "", SignalWidget.INK);
        }
        text(rules, "A coin needs a live Kraken USD market with $100,000 daily volume, $50 million market value and $1 million total daily volume. "
            + "This removes most throwaway tokens. It cannot prove a project is honest, and a listed coin can still collapse.\n\n"
            + "The jump test covers 1,580 cases among the 100 most-traded Binance perpetual contracts, delisted coins included, from July 2024 to November 2026.\n\n"
            + "Data provided by CoinGecko, covering its 1,000 most-traded coins, and Kraken.", 13, SignalWidget.TEXT, false);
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

    /** Refreshes numbers without rebuilding the portfolio inputs, which would drop keyboard focus. */
    private void update() {
        if (tab == PORTFOLIO && results != null) renderRisk();
        else render();
    }

    private void render() {
        content.removeAllViews();
        results = null;
        selectTab(tab);
        if (tab == RESEARCH) renderResearch();
        else if (tab == PORTFOLIO) renderPortfolio();
        else if (tab == MOVERS) renderMovers();
        else renderMarkets();
    }

    private void renderStatus(LinearLayout root) {
        Market.Snapshot btc = markets[0];
        boolean current = btc != null && Research.current(btc.bars, System.currentTimeMillis());
        String status = loading ? "Refreshing Kraken…" : failed ? btc == null ? "Could not load Kraken data. Check your connection." : "Some feeds failed. Showing the latest saved data." : "Kraken daily candles";
        if (btc != null) status += "\nBTC price " + UTC.format(Instant.ofEpochMilli(btc.fetched))
            + (current ? "" : " · analysis is out of date");
        text(root, status, 13, !loading && (failed || !current) ? SignalWidget.AMBER : SignalWidget.TEXT, false);
        if (failed && !loading) button(root, "Try again", () -> { refresh(true); loadFourHour(true); });
    }

    private void renderMarkets() {
        text(content, "Quant Signal Desk", 29, SignalWidget.INK, true);
        renderStatus(content);
        LinearLayout panel = card(content);
        text(panel, "Market regime", 18, SignalWidget.INK, true);
        if (regime == null || Double.isNaN(regime.score)) {
            text(panel, loading ? "Loading market history…" : "Not enough current data to classify.", 15, SignalWidget.TEXT, false);
        } else {
            text(panel, regime.zone + " · " + Math.round(regime.score) + "/100", 27, tone(regime.zone), true);
            for (Research.Component part : regime.parts)
                row(panel, part.name + "\n" + part.signal, part.available ? part.score + "" : "—", SignalWidget.INK);
            text(panel, "Heuristic score on eight coins. It describes conditions and does not predict returns.", 13, SignalWidget.TEXT, false);
        }
        text(content, "Coins", 22, SignalWidget.INK, true);
        for (int i = 0; i < N; i++) {
            int index = i;
            Research.Asset a = assets[i];
            LinearLayout item = card(content);
            row(item, Market.COINS[i], markets[i] == null ? "—" : Market.price(markets[i].price), SignalWidget.INK);
            if (a == null) text(item, loading ? "Loading…" : markets[i] == null ? "Not loaded." : "One year of aligned daily history unavailable.", 14, SignalWidget.TEXT, false);
            else {
                row(item, "90-day return rank " + rank(i) + " of " + N, a.stance, tone(a.stance));
                text(item, "7d " + signed(a.r7) + "   30d " + signed(a.r30) + "   90d " + signed(a.r90)
                    + "\nVolatility " + percent(a.vol30) + "   Below 1-year high " + percent(a.drawdown), 14, SignalWidget.TEXT, false);
            }
            item.setMinimumHeight(dp(48));
            item.setOnClickListener(v -> { select(index); open(RESEARCH); });
        }
        button(content, "Refresh", () -> { refresh(true); loadFourHour(true); });
        LinearLayout about = card(content);
        text(about, "Privacy and risk", 18, SignalWidget.INK, true);
        text(about, "Quant Signal Desk has no account, ads or tracking. Your holdings and settings stay on this device and are deleted when you uninstall. "
            + "Prices come directly from Kraken. The Movers tab also uses CoinGecko and a daily research file on GitHub, and the Liquidity view contacts nine exchanges and Deribit. Each can see your IP address like any website. This app is not affiliated with them.\n\n"
            + "For research only. This is not financial advice, and crypto can lose all of its value.", 14, SignalWidget.TEXT, false);
        button(about, "Read the privacy policy", () -> {
            try {
                startActivity(new Intent(Intent.ACTION_VIEW, android.net.Uri.parse(PRIVACY_URL)).addCategory(Intent.CATEGORY_BROWSABLE));
            } catch (android.content.ActivityNotFoundException error) {
                Toast.makeText(this, "Install a browser to open the privacy policy.", Toast.LENGTH_LONG).show();
            }
        });
    }

    private int rank(int index) {
        int place = 1;
        for (Research.Asset other : assets) if (other != null && other.r90 > assets[index].r90) place++;
        return place;
    }

    private void select(int index) {
        coin = index;
        Market.prefs(this).edit().putInt("native_pair", index).apply();
        loadFourHour(false);
    }

    private void renderResearch() {
        text(content, "Research", 29, SignalWidget.INK, true);
        if (!showBooks) renderStatus(content);
        Spinner view = picker(content, "Show", new String[]{"Research note", "Liquidity: spot, futures and options"}, showBooks ? 1 : 0);
        view.setOnItemSelectedListener(listener(() -> {
            if ((view.getSelectedItemPosition() == 1) == showBooks) return;
            showBooks = !showBooks;
            render();
            if (showBooks) loadBooks(false);
        }));
        Spinner picker = picker(content, "USD spot pair", Market.COINS, coin);
        picker.setOnItemSelectedListener(listener(() -> {
            int chosen = picker.getSelectedItemPosition();
            if (chosen != coin) { select(chosen); render(); if (showBooks) loadBooks(false); }
        }));
        if (showBooks) {
            renderBooks();
            return;
        }
        Market.Snapshot market = markets[coin];
        Research.Asset a = assets[coin];
        LinearLayout chartCard = card(content);
        text(chartCard, "Kraken · daily candlesticks", 17, SignalWidget.INK, true);
        text(chartCard, market == null ? "—" : Market.price(market.price), 31, SignalWidget.INK, true);
        TextView ohlc = new TextView(this);
        ohlc.setTextColor(getColor(SignalWidget.TEXT));
        CandleChart chart = new CandleChart(this, bar -> ohlc.setText(bar == null ? "No candles loaded." :
            Instant.ofEpochSecond(bar.time).toString().substring(0, 10) + "\nO " + Market.price(bar.open) + "   H " + Market.price(bar.high)
                + "\nL " + Market.price(bar.low) + "   C " + Market.price(bar.close)));
        chart.setContentDescription("Daily candlestick chart. Tap to inspect a candle.");
        chartCard.addView(chart, new LinearLayout.LayoutParams(-1, dp(208)));
        chartCard.addView(ohlc);
        if (market != null) chart.update(market.bars);
        if (market != null) renderRange(market);
        renderDeepDive(a);
        if (market != null) renderPatterns(market);
        if (market != null) renderLeverage(card(content), market);
        if (a == null) {
            text(content, loading ? "Loading one year of history…" : market == null ? "Not loaded." : "Analysis needs one year of gap-free daily candles for this coin and BTC.", 15, SignalWidget.TEXT, false);
            return;
        }

        renderTechnical(market);

        LinearLayout memo = card(content);
        text(memo, "Research note", 18, SignalWidget.INK, true);
        text(memo, a.stance, 27, tone(a.stance), true);
        if (regime != null && !Double.isNaN(regime.score))
            text(memo, "Market backdrop: " + regime.zone.toLowerCase(Locale.US) + ", " + Math.round(regime.score) + "/100.", 15, SignalWidget.TEXT, false);
        bullets(memo, "Supports", a.supports, SignalWidget.GREEN);
        bullets(memo, "Risks", a.risks, SignalWidget.RED);
        text(memo, "What would change the trend", 15, SignalWidget.INK, true);
        text(memo, "A daily close " + (a.close > a.sma200 ? "below " : "above ") + Market.price(a.sma200) + ", the 200-day average ("
            + signed(100 * (a.sma200 / a.close - 1)) + " from the last close).", 15, SignalWidget.TEXT, false);
        text(memo, "The stance counts trend evidence. It is not a forecast, and the tested models have no after-cost edge.", 13, SignalWidget.AMBER, false);

        LinearLayout trend = card(content);
        text(trend, "Trend and momentum", 18, SignalWidget.INK, true);
        row(trend, "50-day average", Market.price(a.sma50), SignalWidget.INK);
        row(trend, "200-day average", Market.price(a.sma200), SignalWidget.INK);
        row(trend, "30-day return", signed(a.r30), SignalWidget.INK);
        row(trend, "90-day return", signed(a.r90), SignalWidget.INK);
        row(trend, "1-year return", signed(a.r365), SignalWidget.INK);
        if (coin != 0) row(trend, "90-day return minus BTC", signed(a.relative90), SignalWidget.INK);
        row(trend, "RSI, 14 days", number(a.rsi), SignalWidget.INK);

        LinearLayout risk = card(content);
        text(risk, "Risk, last 365 days", 18, SignalWidget.INK, true);
        row(risk, "Volatility, 30 days annualized", percent(a.vol30), SignalWidget.INK);
        row(risk, "Volatility rank in 1-year range", percent(100 * a.volRank), SignalWidget.INK);
        row(risk, "1-day value at risk, 95%", percent(a.var95), SignalWidget.INK);
        row(risk, "1-day expected shortfall, 95%", percent(a.es95), SignalWidget.INK);
        row(risk, "Maximum drawdown", percent(a.maxDrawdown), SignalWidget.INK);
        row(risk, "Sharpe ratio, zero cash rate", number(a.sharpe), SignalWidget.INK);
        row(risk, "Sortino ratio", number(a.sortino), SignalWidget.INK);
        if (coin != 0) {
            row(risk, "Beta to BTC, 90 days", number(a.beta), SignalWidget.INK);
            row(risk, "Correlation to BTC, 90 days", number(a.corr), SignalWidget.INK);
        }

        LinearLayout futures = card(content);
        text(futures, "Perpetual futures", 18, SignalWidget.INK, true);
        Market.Perp perp = perps == null ? null : perps[coin];
        if (perp == null) text(futures, loading ? "Loading…" : "Kraken Futures data unavailable.", 15, SignalWidget.TEXT, false);
        else {
            row(futures, "Funding, annualized", signed(perp.hourlyFunding * 24 * 365 * 100), SignalWidget.INK);
            row(futures, "Mark price vs index", String.format(Locale.US, "%+.3f%%", perp.basisPct), SignalWidget.INK);
            row(futures, "Open interest on Kraken", dollars(perp.openInterestUsd), SignalWidget.INK);
            text(futures, "Positive funding means longs pay shorts.", 13, SignalWidget.TEXT, false);
        }

        if (a.rule != null) {
            LinearLayout check = card(content);
            text(check, "Does the trend rule work here?", 18, SignalWidget.INK, true);
            text(check, "Replay of holding only above the 200-day average, last " + a.rule.days + " days, 0.85% cost per fill.", 14, SignalWidget.TEXT, false);
            row(check, "Trend rule return", signed(a.rule.rule), SignalWidget.INK);
            row(check, "Buy and hold return", signed(a.rule.hold), SignalWidget.INK);
            row(check, "Trend rule max drawdown", percent(a.rule.ruleDrawdown), SignalWidget.INK);
            row(check, "Buy and hold max drawdown", percent(a.rule.holdDrawdown), SignalWidget.INK);
            row(check, "Position changes", a.rule.switches + "", SignalWidget.INK);
            text(check, "One short sample. Too few trades to prove an edge.", 13, SignalWidget.AMBER, false);
        }

        LinearLayout size = card(content);
        text(size, "Position size guide", 18, SignalWidget.INK, true);
        double equity = equity(), stop = STOP_ATRS * a.atrPct;
        if (equity <= 0) text(size, "Enter holdings or cash in Portfolio to size a position.", 15, SignalWidget.TEXT, false);
        else {
            row(size, "Portfolio value", dollars(equity), SignalWidget.INK);
            row(size, "Stop distance, 2 × 14-day ATR", percent(stop), SignalWidget.INK);
            row(size, "Largest position for 1% loss at stop", dollars(Research.positionSize(equity, RISK_PCT, stop)), SignalWidget.INK);
            text(size, "Excludes fees and gaps through the stop. No leverage.", 13, SignalWidget.TEXT, false);
        }
    }

    /** Puts tested evidence first and marks the rest as untested, so a long list cannot pass for proof. */
    private void renderDeepDive(Research.Asset a) {
        LinearLayout card = card(content);
        text(card, "Deep dive", 18, SignalWidget.INK, true);
        LagRisk.Coin c = lagRisk == null || !lagRisk.current(System.currentTimeMillis()) ? null : lagRisk.find(Market.COINS[coin]);
        boolean falling = a != null && (a.close < a.sma200 || a.r90 < 0);
        text(card, c != null && c.fifth == 1 ? "Weak today" : a == null ? "Trend unknown" : falling ? "Wait: the trend is down" : "Passes the new-money checks", 23,
            c != null && c.fifth == 1 ? SignalWidget.RED : a == null || falling ? SignalWidget.AMBER : SignalWidget.GREEN, true);
        text(card, a == null ? "It has less than a year of current daily prices, so its long trend and yearly risk cannot be measured." : (falling ? "It is " + (a.close < a.sma200 ? percent(100 * (1 - a.close / a.sma200)) + " below its 200-day average" : "above its 200-day average") + " and moved " + signed(a.r90) + " in 90 days. "
            : "It is above its 200-day average and up " + percent(a.r90) + " in 90 days. ") + "In our tests this rule reduced losses but did not make a profit.", 15, SignalWidget.TEXT, false);
        text(card, "Next 24 hours, tested evidence", 15, SignalWidget.INK, true);
        if (c == null) text(card, lagLoading ? "Loading today's call…" : "No current call for " + Market.COINS[coin] + ". Calls normally appear between 11:30 and 16:00 UTC and cover about 100 of the most-traded coins.", 15, SignalWidget.TEXT, false);
        else reasoning(card, lagRisk, c);
        text(card, "Coin facts, not tested as predictors", 15, SignalWidget.INK, true);
        DeepDive d = dives == null ? null : dives[coin];
        if (d == null) text(card, divesLoading ? "Loading…" : "Unavailable.", 15, SignalWidget.TEXT, false);
        else {
            row(card, "Market value", dollars(d.cap), SignalWidget.INK);
            row(card, "Share of supply in circulation", percent(d.floating()), SignalWidget.INK);
            row(card, "Traded per day, share of market value", percent(d.turnover()), SignalWidget.INK);
            row(card, "Below its record high", percent(-d.fromPeak), SignalWidget.INK);
            row(card, "MVRV\nPrice against holders' average cost", number(d.mvrv), SignalWidget.INK);
            bullets(card, "Concerns", d.risks(), SignalWidget.RED);
            bullets(card, "Strengths", d.supports(), SignalWidget.GREEN);
        }
        text(card, "Supply and volume from CoinGecko. MVRV from Coin Metrics community data, for BTC, ETH, XRP, ADA, LINK and DOGE only.", 13, SignalWidget.TEXT, false);
    }

    private void renderPatterns(Market.Snapshot market) {
        List<SignalMath.Bar> bars = market.bars;
        LinearLayout card = card(content);
        text(card, "Chart patterns, last 7 days", 18, SignalWidget.INK, true);
        if (bars.size() < 60 || !Research.contiguous(bars)) {
            text(card, "Needs 60 gap-free daily candles.", 15, SignalWidget.TEXT, false);
            return;
        }
        List<Patterns.Hit> hits = Patterns.detect(bars);
        int shown = 0;
        for (int i = hits.size() - 1; i >= 0; i--) {
            Patterns.Hit h = hits.get(i);
            if (h.index < bars.size() - 7) break;
            boolean weak = Patterns.weak(h.name);
            row(card, Patterns.title(h.name), LocalDate.ofEpochDay(bars.get(h.index).time / Research.DAY).toString(), weak ? SignalWidget.RED : SignalWidget.TEXT);
            text(card, Patterns.evidence(h.name), 14, weak ? SignalWidget.INK : SignalWidget.TEXT, false);
            shown++;
        }
        if (shown == 0) text(card, "None of the 40 patterns we check appeared.", 15, SignalWidget.TEXT, false);
        double[] area = Patterns.profile(bars);
        text(card, "Volume profile, last 60 days", 15, SignalWidget.INK, true);
        row(card, "Busiest price", Movers.price(area[0]), SignalWidget.INK);
        row(card, "Value area\n70% of trading happened here", Movers.price(area[1]) + " – " + Movers.price(area[2]), SignalWidget.INK);
        text(card, "We tested 40 classic patterns on crypto from 2020 to November 2026. Two worked as textbooks say, five did the opposite and the rest showed no clear effect. "
            + "Red marks patterns after which coins tended to lag. Volume profile levels are a description, not a signal.", 13, SignalWidget.TEXT, false);
    }

    private void renderRange(Market.Snapshot market) {
        List<SignalMath.Bar> bars = market.bars;
        LinearLayout card = card(content);
        text(card, "90% price range", 18, SignalWidget.INK, true);
        int n = bars.size();
        if (n < 60 || !Research.contiguous(bars) || Double.isNaN(PriceRange.move(bars, n, 1))) {
            text(card, "Needs 60 gap-free daily candles.", 15, SignalWidget.TEXT, false);
            return;
        }
        SignalMath.Bar last = bars.get(n - 1);
        for (int hold : new int[]{1, 7}) {
            double move = PriceRange.move(bars, n, hold);
            double[] past = PriceRange.check(bars, hold);
            String end = UTC.format(Instant.ofEpochSecond(last.time + (hold + 1) * Research.DAY));
            row(card, (hold == 1 ? "1 day" : "7 days") + ", until " + end + String.format(Locale.US, "\nHeld on %.0f%% of this coin's last %.0f days", 100 * past[0], past[1]),
                Market.price(last.close * Math.exp(-move)) + " – " + Market.price(last.close * Math.exp(move)), SignalWidget.INK);
        }
        text(card, "Measured from the last daily close, " + Market.price(last.close) + ". In testing on 20 large coins from 2024 to November 2026, price stayed inside about 91% of the time. "
            + "About one time in ten it does not, and the move can then be much larger. This is not a direction signal.", 13, SignalWidget.TEXT, false);
    }

    private void renderLeverage(LinearLayout card, Market.Snapshot market) {
        text(card, "Leverage risk, paper only", 18, SignalWidget.INK, true);
        List<SignalMath.Bar> bars = market.bars;
        int days = leverWeek ? 7 : 1;
        if (!Research.contiguous(bars) || Leverage.test(bars, 20, days, true) == null) {
            text(card, "Needs about 70 gap-free daily candles.", 15, SignalWidget.TEXT, false);
            return;
        }
        Spinner side = picker(card, "Position", new String[]{"Long, gains if price rises", "Short, gains if price falls"}, leverShort ? 1 : 0);
        Spinner hold = picker(card, "Hold for", new String[]{"1 day", "7 days"}, leverWeek ? 1 : 0);
        Runnable changed = () -> {
            boolean s = side.getSelectedItemPosition() == 1, w = hold.getSelectedItemPosition() == 1;
            if (s == leverShort && w == leverWeek) return;
            leverShort = s;
            leverWeek = w;
            card.removeAllViews();
            renderLeverage(card, market);
        };
        side.setOnItemSelectedListener(listener(changed));
        hold.setOnItemSelectedListener(listener(changed));
        int tested = 0;
        for (int x : Leverage.LEVELS) {
            Leverage.Result r = Leverage.test(bars, x, days, !leverShort);
            tested = r.days;
            row(card, x + "x\nWiped out if price " + (leverShort ? "rises" : "falls") + String.format(Locale.US, " %.1f%% to ", 100 * Leverage.room(x)) + Market.price(Leverage.exit(market.price, x, !leverShort)),
                String.format(Locale.US, "%.0f%% wiped out\n%.0f%% lost money", 100 * r.wiped, 100 * r.lost), r.wiped >= .05 ? SignalWidget.RED : SignalWidget.INK);
        }
        text(card, "This is what would have happened to a position opened on each of the last " + tested + " days. Wiped out means the whole stake is lost, even if the price later recovers.", 14, SignalWidget.TEXT, false);
        text(card, "No long or short signal: our direction models were right 52% to 54% of the time over a day, no better than always saying fall (54%). "
            + "Figures assume 0.5% maintenance margin and 0.1% cost, and leave out funding. Real exchanges can close you earlier.", 13, SignalWidget.TEXT, false);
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

    private void renderTechnical(Market.Snapshot market) {
        long now = System.currentTimeMillis();
        boolean live = fourHourCoin == coin && fourHour != null && Technical.current(fourHour.bars, Technical.FOUR_HOURS, now);
        double price = live && fourHour.fetched > market.fetched ? fourHour.price : market.price;
        Technical.Frame week = Technical.frame(Technical.weekly(market.bars), 7 * Research.DAY),
            day = Technical.frame(market.bars, Research.DAY),
            hours = live ? Technical.frame(fourHour.bars, Technical.FOUR_HOURS) : null;
        Technical.Daily d = Technical.daily(market.bars, price);
        String summary = Technical.summary(week, day, hours);
        LinearLayout card = card(content);
        text(card, "Technical read", 18, SignalWidget.INK, true);
        text(card, summary, 27, summary.endsWith("ptrend") ? SignalWidget.GREEN
            : summary.endsWith("owntrend") ? SignalWidget.RED : SignalWidget.AMBER, true);
        frameRow(card, "Weekly", week, "weeks", "Not enough history");
        frameRow(card, "Daily", day, "days", "Not enough history");
        frameRow(card, "4-hour", hours, "candles", fourHourLoading ? "Loading…" : "Unavailable");
        text(card, "Price levels", 15, SignalWidget.INK, true);
        row(card, "Next resistance", levelText(d.resistance, price), SignalWidget.INK);
        row(card, "Next support", levelText(d.support, price), SignalWidget.INK);
        text(card, "Strength", 15, SignalWidget.INK, true);
        row(card, "Trend strength, ADX 14", Math.round(d.adx) + (d.adx >= 25 ? " · strong" : d.adx >= 20 ? " · building" : " · weak"), SignalWidget.INK);
        if (day != null) row(card, "Daily MACD", (day.macd > 0 ? "Above" : "Below") + " signal, " + (day.macdRising ? "improving" : "weakening"), SignalWidget.INK);
        row(card, "Last day's volume", Double.isFinite(d.volumeRatio) ? String.format(Locale.US, "%.1f× 20-day average", d.volumeRatio) : "—", SignalWidget.INK);
        text(card, "Up means price above the 20-period average and that above the 50. Levels are swing highs and lows from the last 180 days. "
            + "This describes the chart now. It has not been tested as a trading signal.", 13, SignalWidget.TEXT, false);
    }

    private void frameRow(LinearLayout root, String label, Technical.Frame f, String unit, String missing) {
        row(root, label, f == null ? missing : f.trend + " · " + f.age + " " + (f.age == 1 ? unit.substring(0, unit.length() - 1) : unit)
            + " · RSI " + Math.round(f.rsi), f == null ? SignalWidget.TEXT : f.trend.equals("Up") ? SignalWidget.GREEN
            : f.trend.equals("Down") ? SignalWidget.RED : SignalWidget.AMBER);
    }

    private static String levelText(double level, double price) {
        return Double.isNaN(level) ? "None in 180 days" : Market.price(level) + " · " + signed(100 * (level / price - 1));
    }

    private void renderPortfolio() {
        text(content, "Portfolio", 29, SignalWidget.INK, true);
        text(content, "Enter your coins, your cash and the most you could accept losing. They stay on this device.", 15, SignalWidget.TEXT, false);
        LinearLayout inputs = card(content);
        for (int i = 0; i < N; i++) input(inputs, Market.COINS[i] + " quantity", "hold_" + Market.COINS[i]);
        input(inputs, "Cash, USD", "hold_USD");
        input(inputs, "Most I could accept losing, % (blank = 20)", "loss_limit");
        button(content, "Check my portfolio", () -> {
            View focused = getCurrentFocus();
            if (focused != null) focused.clearFocus();
            getSystemService(android.view.inputmethod.InputMethodManager.class).hideSoftInputFromWindow(content.getWindowToken(), 0);
            renderRisk();
            scroll.post(() -> scroll.smoothScrollTo(0, results.getTop()));
        });
        results = stack();
        content.addView(results);
        renderRisk();
    }

    private void input(LinearLayout root, String label, String key) {
        LinearLayout line = new LinearLayout(this);
        line.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = new TextView(this);
        title.setText(label);
        title.setTextColor(getColor(SignalWidget.TEXT));
        title.setTextSize(15);
        line.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        EditText field = new EditText(this);
        field.setId(View.generateViewId());
        // Restored text belongs in preferences; generated view IDs can change between instances.
        field.setSaveEnabled(false);
        title.setLabelFor(field.getId());
        field.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL);
        field.setHint("0");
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
        line.addView(field, new LinearLayout.LayoutParams(0, -2, 1));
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
                text(results, (loading ? "Loading " : "Risk not calculated. Missing history for ") + Market.COINS[i] + ".", 15, SignalWidget.AMBER, false);
                return;
            }
            values[i] = quantity * markets[i].price;
            if (assets[i] == null) brief.add(Market.COINS[i]); else measured[i] = values[i];
        }
        if (!any && cash <= 0) {
            text(results, "Add coins or cash to get a plan.", 15, SignalWidget.TEXT, false);
            return;
        }
        renderPlan(values, cash);
        if (!any) return;
        if (!brief.isEmpty()) text(results, String.join(", ", brief) + " cannot be measured without a full year of current prices. The plan above includes " + (brief.size() == 1 ? "it" : "them") + ". The figures below leave " + (brief.size() == 1 ? "it" : "them") + " out.", 14, SignalWidget.AMBER, false);
        if (Arrays.stream(measured).sum() <= 0) return;
        Research.Portfolio p = Research.portfolio(measured, cash, series());
        if (p == null) {
            text(results, "Risk not calculated. Current BTC history is required.", 15, SignalWidget.AMBER, false);
            return;
        }
        LinearLayout risk = card(results);
        text(risk, "Portfolio risk", 18, SignalWidget.INK, true);
        text(risk, dollars(p.total), 31, SignalWidget.INK, true);
        row(risk, "1-day value at risk, 95%", loss(p, p.var95), SignalWidget.INK);
        row(risk, "1-day expected shortfall, 95%", loss(p, p.es95), SignalWidget.INK);
        row(risk, "Annualized volatility", percent(p.vol), SignalWidget.INK);
        row(risk, "Beta to BTC", number(p.beta), SignalWidget.INK);
        row(risk, "Diversification ratio", number(p.diversification), SignalWidget.INK);
        text(risk, "Applies today's weights to the last 365 daily returns. A ratio near 1 means little diversification.", 13, SignalWidget.TEXT, false);

        LinearLayout stress = card(results);
        text(stress, "Stress tests", 18, SignalWidget.INK, true);
        row(stress, "BTC falls 20%, others follow beta", signedDollars(-.2 * p.beta * p.total), SignalWidget.RED);
        row(stress, "Every coin here falls 30%", signedDollars(-.3 * (p.total - cash)), SignalWidget.RED);
        row(stress, "Worst day of the last year", signedDollars(p.worstDay / 100 * p.total), SignalWidget.RED);
        row(stress, "Worst drawdown of the last year", loss(p, p.maxDrawdown), SignalWidget.RED);

        LinearLayout mix = card(results);
        text(mix, "Where the risk comes from", 18, SignalWidget.INK, true);
        for (int i = 0; i < N; i++) if (measured[i] > 0)
            row(mix, Market.COINS[i] + "\n" + dollars(measured[i]) + " · weight " + percent(100 * p.weight[i])
                + "\nEqual-volatility weight " + percent(100 * p.inverseVol[i]), percent(100 * p.riskShare[i]) + " of risk", SignalWidget.INK);
        if (cash > 0) row(mix, "Cash", percent(100 * cash / p.total) + " weight", SignalWidget.INK);
        text(mix, "Equal-volatility weights are a reference for comparison, not advice to rebalance.", 13, SignalWidget.TEXT, false);
    }

    private void renderPlan(double[] values, double cash) {
        double limit = amount(Market.prefs(this).getString("loss_limit", ""));
        if (!(limit > 0)) limit = 20;
        boolean known = lagRisk != null && lagRisk.current(System.currentTimeMillis());
        int[] fifth = new int[N];
        if (known) for (LagRisk.Coin c : lagRisk.coins) for (int i = 0; i < N; i++) if (Market.COINS[i].equals(c.symbol)) fifth[i] = c.fifth;
        Plan p = Plan.make(Market.COINS, values, cash, limit, assets, fifth, series());
        if (p == null) {
            text(results, loading ? "Loading price history…" : "No plan. Current price history is missing.", 15, SignalWidget.AMBER, false);
            return;
        }
        LinearLayout plan = card(results);
        text(plan, "Your plan", 18, SignalWidget.INK, true);
        text(plan, p.reduce > 0 ? "Too much risk for your limit" : p.add > 0 ? "Room for up to " + dollars(p.add) : p.held.isEmpty() ? "Keep cash for now" : "Within your limit",
            27, p.reduce > 0 ? SignalWidget.RED : p.add > 0 ? SignalWidget.GREEN : SignalWidget.AMBER, true);
        row(plan, "Your loss limit\n" + percent(Math.min(limit, 100)) + " of " + dollars(p.total), dollars(p.limit), SignalWidget.INK);
        if (!p.held.isEmpty()) row(plan, "Loss in a crash", dollars(p.atRisk), p.reduce > 0 ? SignalWidget.RED : SignalWidget.INK);
        if (p.reduce > 0) row(plan, "Coins to move to cash to fit your limit", dollars(p.reduce), SignalWidget.RED);
        text(plan, "The crash case assumes every coin falls together by 50%, or by its own worst fall of the last year if larger, and by 80% if it has less than a year of prices. Real falls can be worse: BTC fell 77% between 2021 and 2022.", 13, SignalWidget.TEXT, false);

        if (!p.held.isEmpty()) {
            LinearLayout check = card(results);
            text(check, "Coins you hold", 18, SignalWidget.INK, true);
            for (Plan.Coin c : p.held) {
                row(check, c.name + " · " + dollars(c.value) + "\nCrash case −" + Math.round(100 * c.fall) + "%", c.reduce >= 1 ? "Reduce " + dollars(c.reduce) : c.warnings.isEmpty() ? "No warnings" : c.warnings.size() + (c.warnings.size() == 1 ? " warning" : " warnings"),
                    c.reduce >= 1 ? SignalWidget.RED : c.warnings.isEmpty() ? SignalWidget.GREEN : SignalWidget.AMBER);
                if (!c.warnings.isEmpty()) text(check, "• " + String.join("\n• ", c.warnings), 14, SignalWidget.TEXT, false);
            }
            text(check, "To fit your limit, every coin is cut by the same percentage. You can cut coins with warnings more and others less. Selling can have fees and tax.", 13, SignalWidget.TEXT, false);
        }

        LinearLayout fresh = card(results);
        text(fresh, "New money", 18, SignalWidget.INK, true);
        if (p.reduce > 0) text(fresh, "Do not add coins until your risk is back inside your limit.", 15, SignalWidget.INK, false);
        else {
            if (p.add < 1) text(fresh, cash <= 0 ? "Enter cash to see amounts." : p.ideas.isEmpty() ? "None of the " + N + " tracked coins passes every check today, so the plan is to wait in cash." : "Your limit is already used.", 15, SignalWidget.INK, false);
            else for (Plan.Coin c : p.ideas) row(fresh, c.name, "up to " + dollars(c.add), SignalWidget.GREEN);
            if (!p.rejected.isEmpty()) {
                List<String> lines = new ArrayList<>();
                for (Map.Entry<String, String> e : p.rejected.entrySet()) lines.add(e.getKey() + ": " + e.getValue());
                bullets(fresh, "Not passing today", lines, SignalWidget.AMBER);
            }
        }
        text(fresh, "A coin passes if it is above its 200-day average, up over 90 days" + (known ? ", and not in today's lag-risk group" : "") + ". Calmer coins get more, and no coin gets more than a quarter of your money."
            + (known ? "" : " Today's lag-risk call is not available, so it was not used."), 13, SignalWidget.TEXT, false);
        text(fresh, "These checks limit losses. In our tests a trend filter cut falls mainly by holding less, and it lost money after costs from May 2025 to November 2026. This is not financial advice.", 13, SignalWidget.AMBER, false);
    }

    private void bullets(LinearLayout root, String title, List<String> lines, int color) {
        text(root, title, 15, color, true);
        text(root, lines.isEmpty() ? "None" : "• " + String.join("\n• ", lines), 15, SignalWidget.TEXT, false);
    }

    private void row(LinearLayout root, String label, String value, int color) {
        LinearLayout line = new LinearLayout(this);
        line.setGravity(Gravity.CENTER_VERTICAL);
        line.setPadding(0, dp(5), 0, dp(5));
        TextView left = new TextView(this), right = new TextView(this);
        left.setText(label);
        left.setTextSize(15);
        left.setTextColor(getColor(SignalWidget.TEXT));
        right.setText(value);
        right.setTextSize(15);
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
            params.setMarginStart(dp(12));
            line.addView(right, params);
        }
        root.addView(line);
    }

    private static int tone(String label) {
        return label.equals("Constructive") || label.equals("Risk-on") ? SignalWidget.GREEN
            : label.equals("Defensive") || label.equals("Risk-off") ? SignalWidget.RED : SignalWidget.AMBER;
    }

    private static String loss(Research.Portfolio p, double pct) { return dollars(p.total * pct / 100) + " · " + percent(pct); }
    private static String signed(double n) { return Double.isFinite(n) ? String.format(Locale.US, "%+.1f%%", n) : "—"; }
    private static String percent(double n) { return Double.isFinite(n) ? String.format(Locale.US, "%.1f%%", n) : "—"; }
    private static String number(double n) { return Double.isFinite(n) ? String.format(Locale.US, "%.2f", n) : "—"; }
    private static String dollars(double n) { return Double.isFinite(n) ? String.format(Locale.US, "$%,.0f", n) : "—"; }
    private static String signedDollars(double n) { return Double.isFinite(n) ? (n < 0 ? "−" : "+") + dollars(Math.abs(n)) : "—"; }
}

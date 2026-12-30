package app.signals.cryptodesk;

import org.json.*;
import java.time.*;
import java.time.format.*;
import java.util.*;
import java.util.concurrent.*;

/** Public order books from nine exchanges, spot and perpetual futures, plus Deribit options. No account is used. */
final class Venues {
    static final String[] NAMES = {"Kraken", "Coinbase", "Binance", "OKX", "Bybit", "Bitfinex", "KuCoin", "Gate", "Bitstamp"};
    static final String[] SHORT = {"KRK", "CB", "BIN", "OKX", "BYB", "BFX", "KUC", "GAT", "BST"};

    static final class Result {
        final List<Depth.Book> books = new ArrayList<>();
        final List<String> missing = new ArrayList<>();
        Depth.Options options;
        long time;
    }

    static boolean lists(int venue, boolean futures, int coin) { return !futures || venue != 1 || coin < 2; }
    static boolean hasOptions(int coin) { return coin < 2; }

    static Result load(int coin) throws InterruptedException {
        Result out = new Result();
        ExecutorService pool = Executors.newFixedThreadPool(6);
        try {
            List<Callable<Object>> jobs = new ArrayList<>();
            List<String> labels = new ArrayList<>();
            for (int f = 0; f < 2; f++) for (int v = 0; v < NAMES.length; v++) {
                boolean futures = f == 1;
                int venue = v;
                if (!lists(v, futures, coin)) continue;
                jobs.add(() -> book(venue, futures, Market.COINS[coin]));
                labels.add(NAMES[v] + (futures ? " futures" : " spot"));
            }
            if (hasOptions(coin)) {
                jobs.add(() -> options(Market.COINS[coin]));
                labels.add("Deribit options");
            }
            List<Future<Object>> done = pool.invokeAll(jobs, 25, TimeUnit.SECONDS);
            List<Depth.Book> books = new ArrayList<>();
            for (int i = 0; i < done.size(); i++) {
                Object x = null;
                try {
                    x = done.get(i).get();
                } catch (ExecutionException | CancellationException e) {
                    // One closed or blocked exchange must not hide the others. The screen names it as missing.
                }
                if (x instanceof Depth.Book) books.add((Depth.Book) x);
                else if (x instanceof Depth.Options) out.options = (Depth.Options) x;
                else out.missing.add(labels.get(i));
            }
            out.books.addAll(Depth.agree(books));
            for (Depth.Book b : books) if (!out.books.contains(b)) out.missing.add(b.venue + (b.futures ? " futures" : " spot"));
            out.time = System.currentTimeMillis();
            return out;
        } finally {
            pool.shutdownNow();
        }
    }

    private static Depth.Book book(int venue, boolean futures, String coin) throws Exception {
        String usdt = coin + "USDT", krakenCoin = coin.equals("BTC") ? "XBT" : coin, lower = coin.toLowerCase(Locale.ROOT);
        double unit = 1;        // coins per quoted size
        JSONObject j;
        switch (venue) {
            case 0:
                if (futures) return read(venue, true, object("https://futures.kraken.com/derivatives/api/v3/orderbook?symbol=PF_" + krakenCoin + "USD").getJSONObject("orderBook"), "bids", "asks", 1, -1);
                j = object("https://api.kraken.com/0/public/Depth?pair=" + krakenCoin + "USD&count=500").getJSONObject("result");
                return read(venue, false, j.getJSONObject(j.keys().next()), "bids", "asks", 1, -1);
            case 1:
                if (!futures) return read(venue, false, object("https://api.exchange.coinbase.com/products/" + coin + "-USD/book?level=2"), "bids", "asks", 1, 2);
                String product = (coin.equals("BTC") ? "BIP" : "ETP") + "-20DEC30-CDE", base = "https://api.coinbase.com/api/v3/brokerage/market/";
                unit = object(base + "products/" + product).getJSONObject("future_product_details").getDouble("contract_size");
                return read(venue, true, object(base + "product_book?product_id=" + product + "&limit=500").getJSONObject("pricebook"), "bids", "asks", unit, -1);
            case 2:
                return read(venue, futures, object(futures ? "https://fapi.binance.com/fapi/v1/depth?limit=1000&symbol=" + usdt
                    : "https://data-api.binance.vision/api/v3/depth?limit=5000&symbol=" + usdt), "bids", "asks", 1, -1);
            case 3:
                String id = coin + "-USDT" + (futures ? "-SWAP" : "");
                if (futures) {
                    j = object("https://www.okx.com/api/v5/public/instruments?instType=SWAP&instId=" + id).getJSONArray("data").getJSONObject(0);
                    if (!coin.equals(j.getString("ctValCcy"))) throw new JSONException("Unexpected contract unit");
                    unit = j.getDouble("ctVal") * j.getDouble("ctMult");
                }
                return read(venue, futures, object("https://www.okx.com/api/v5/market/books?sz=400&instId=" + id).getJSONArray("data").getJSONObject(0), "bids", "asks", unit, 3);
            case 4:
                return read(venue, futures, object("https://api.bybit.com/v5/market/orderbook?symbol=" + usdt + (futures ? "&category=linear&limit=500" : "&category=spot&limit=200")).getJSONObject("result"), "b", "a", 1, -1);
            case 5:
                JSONArray rows = new JSONArray(Market.get("https://api-pub.bitfinex.com/v2/book/t" + (futures ? coin + "F0:USTF0" : coin.length() > 3 ? coin + ":USD" : coin + "USD") + "/P0?len=250", 2_000_000));
                List<double[]> bids = new ArrayList<>(), asks = new ArrayList<>();
                for (int i = 0; i < rows.length(); i++) {
                    JSONArray x = rows.getJSONArray(i);
                    double size = x.getDouble(2);       // positive for bids, negative for asks
                    (size > 0 ? bids : asks).add(new double[]{x.getDouble(0), Math.abs(size), x.getDouble(1)});
                }
                return Depth.book(NAMES[venue], futures, bids, asks);
            case 6:
                if (!futures) return read(venue, false, object("https://api.kucoin.com/api/v1/market/orderbook/level2_100?symbol=" + coin + "-USDT").getJSONObject("data"), "bids", "asks", 1, -1);
                String contract = krakenCoin + "USDTM", kucoin = "https://api-futures.kucoin.com/api/v1/";
                j = object(kucoin + "contracts/" + contract).getJSONObject("data");
                if (j.getBoolean("isInverse")) throw new JSONException("Unexpected contract unit");
                return read(venue, true, object(kucoin + "level2/snapshot?symbol=" + contract).getJSONObject("data"), "bids", "asks", j.getDouble("multiplier"), -1);
            case 7:
                String gate = "https://api.gateio.ws/api/v4/";
                if (!futures) return read(venue, false, object(gate + "spot/order_book?limit=1000&currency_pair=" + coin + "_USDT"), "bids", "asks", 1, -1);
                unit = object(gate + "futures/usdt/contracts/" + coin + "_USDT").getDouble("quanto_multiplier");
                return read(venue, true, object(gate + "futures/usdt/order_book?limit=300&contract=" + coin + "_USDT"), "bids", "asks", unit, -1);
            default:
                return read(venue, futures, object("https://www.bitstamp.net/api/v2/order_book/" + lower + "usd" + (futures ? "-perp/" : "/")), "bids", "asks", 1, -1);
        }
    }

    private static Depth.Book read(int venue, boolean futures, JSONObject j, String bids, String asks, double unit, int orders) throws JSONException {
        if (!(unit > 0)) throw new JSONException("Invalid contract size");
        return Depth.book(NAMES[venue], futures, levels(j.getJSONArray(bids), unit, orders), levels(j.getJSONArray(asks), unit, orders));
    }

    /** Levels arrive as [price, size, …], {price, size} or {p, s}. */
    private static List<double[]> levels(JSONArray rows, double unit, int orders) throws JSONException {
        List<double[]> out = new ArrayList<>(rows.length());
        for (int i = 0; i < rows.length(); i++) {
            JSONArray x = rows.optJSONArray(i);
            if (x != null) out.add(new double[]{x.getDouble(0), x.getDouble(1) * unit, orders < 0 ? Double.NaN : x.getDouble(orders)});
            else {
                JSONObject o = rows.getJSONObject(i);
                boolean brief = o.has("p");
                out.add(new double[]{o.getDouble(brief ? "p" : "price"), o.getDouble(brief ? "s" : "size") * unit, Double.NaN});
            }
        }
        return out;
    }

    private static Depth.Options options(String coin) throws Exception {
        JSONArray rows = object("https://www.deribit.com/api/v2/public/get_book_summary_by_currency?kind=option&currency=" + coin).getJSONArray("result");
        DateTimeFormatter day = new DateTimeFormatterBuilder().parseCaseInsensitive().appendPattern("dMMMyy").toFormatter(Locale.US);
        List<double[]> out = new ArrayList<>();
        for (int i = 0; i < rows.length(); i++) {
            JSONObject x = rows.getJSONObject(i);
            String[] name = x.getString("instrument_name").split("-");      // BTC-29JAN27-90000-C
            // Deribit options expire at 08:00 UTC.
            double expiry = LocalDate.parse(name[1], day).atTime(8, 0).toInstant(ZoneOffset.UTC).toEpochMilli();
            out.add(new double[]{expiry, Double.parseDouble(name[2]), name[3].equals("C") ? 1 : 0, x.optDouble("open_interest", 0), x.optDouble("mark_iv", 0), x.getDouble("underlying_price")});
        }
        if (out.isEmpty()) throw new JSONException("No options returned");
        return Depth.options(out, System.currentTimeMillis());
    }

    private static JSONObject object(String address) throws Exception { return new JSONObject(Market.get(address, 3_000_000)); }
}

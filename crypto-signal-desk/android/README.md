# Quant Signal Desk for Android

The native Android 8.0+ app opens on four tabs. Each screen states the answer first and keeps the figures in rows that open when tapped.

- **Today** says whether the market is weak, mixed or strong, from a 0 to 100 score, and lists your coins first and then the rest of the eleven. TAO, HYPE and PUMP are tracked but do not enter the score.
- **Coins** starts with a plain verdict, then a candle chart for 4 hours, 1 day or 1 week with averages of 20, 50 and 200 candles, Bollinger bands, volume, RSI and MACD. Tap or drag to read one candle. The daily chart ends in a shaded area where the price normally stays over the next 7 days. Below are coin facts and rows for trend signals, risk numbers, futures, a costed replay of the 200-day trend rule and a position size.
- The verdict in Coins puts the second engine's call with the trend, and **Why, in the engine's words** gives each reason's actual value and how often coins at that level lagged in testing. It then lists supply, dilution, trading and on-chain value as untested facts. Figures come from CoinGecko and Coin Metrics.
- **Chart patterns** in Coins lists classic patterns from the last 7 days, what textbooks expect and what followed in our test, plus a 60-day volume profile. Patterns do not change the engine's call.
- **Chances in the next 24 hours** in Coins gives the tested chance that a coin touches a price 5% above or below the current one. It does not say which comes first or where the price ends.
- **What is normal** in Coins shows the range each coin should stay inside for 1 and 7 days, and how often that held for that coin. It does not predict direction.
- **Borrowing to trade** in Coins is for learning only. For 3x, 5x, 10x and 20x it shows the price that would wipe out the stake, and how often that happened to a position opened on each past day.
- **Orders waiting on exchanges** in Coins combines live order books from Kraken, Coinbase, Binance, OKX, Bybit, Bitfinex, KuCoin, Gate and Bitstamp, spot and perpetual futures, with Deribit options for BTC and ETH. It shows a heatmap, order walls, buy and sell balance, order counts where exchanges share them, and the price slip for an order size. Free feeds cover different distances from the price, so uncovered cells are marked as unknown. These readings are untested as predictors.
- **My money** takes your coin quantities, cash and the most you could accept losing. It shows how much coin risk fits that limit, what to reduce, warnings per coin, how new money could be spread, and then risk, stress tests and each coin's share of risk. Entries stay on the device.
- **Explore** scans CoinGecko's 1,000 most-traded coins and lists established ones that are up at least 1% in 24 hours. A coin needs a live Kraken USD market at a matching price with $100,000 daily volume, $50 million market value and $1 million total daily volume. The screen removes most throwaway tokens, but it cannot prove a project is honest and does not predict returns. Its **Weak today** view shows a daily call on which liquid coins look more likely to trail the middle coin, with the math and a live record. `../research` makes the call and `../../docs/CROSS_SECTIONAL.md` explains the study.
- **Paper forecasts**, opened from Explore, shows the older model described below. It did not pass its tests.

The first three tabs use up to 720 closed daily Kraken candles and Kraken Futures tickers. They refresh when opened if data is over 15 minutes old. Prices also update every minute while the app is open. Analysis needs one gap-free year for the coin and BTC. Risk figures replay past returns, so future losses can be larger.

The regime score ports the MIT-licensed [crypto-regime-analyzer](https://github.com/tradermonty/claude-trading-skills). Kraken has no BTC dominance series, so that 15% weight is redistributed. The score covers eight fixed coins instead of the top 20, uses Kraken funding instead of Binance, and has no validated predictive power. The stance counts trend evidence and is not a forecast.

## Forecast screen

The forecast screen shows Kraken's 4H candlesticks and 24H/72H paper forecasts. The chart refreshes every minute while open. Tap a closed candle to inspect OHLC, or tap **Refresh chart** for a new quote. The latest displayed price comes from Kraken's unfinished candle, while forecasts use complete synchronized asset and BTC candles. The app displays stale prices with timestamps and suppresses forecasts if current data is missing.

Pick a Kraken taker-fee scenario to see modeled net long and short returns. The native and web forecast math use the same frozen model. The Android widget opens its coin in the Coins tab, and opens widget settings from its gear.

The Android app needs only INTERNET permission. It does not connect to wallets or place orders.

Build: JRE 17+, Eclipse ECJ 3.40, Android SDK platform 35 and build tools 35.0.0, OpenSSL and zip. See build.sh and its variables. A personal signing key lives in .signing by default; do not share it or add it to this archive. Build outputs and cache are not source.

References:
- https://developer.android.com/develop/ui/views/appwidgets
- https://docs.kraken.com/api-reference/market-data/get-ohlc-data

## Tests (no Android SDK)

With JDK 17 installed, run `bash test/run.sh` from this directory.

The tests cover every calculation file. The signal test verifies the latest completed UTC bar, gaps, duplicates, invalid OHLC and warm-up requirements using synthetic data. It does not validate Android rendering, Kraken connectivity or APK signing. The widget's fixed starter rules remain separate from the dashboard ranking.

## Download

The [latest release](https://github.com/mdbinyameen/QuantSignalDesk/releases/latest) is the normal download. Every merge that changes the app creates one. Google Play internal testing gets a build only when the release workflow is started by hand with `play` switched on.

### CI-built test APK

Open the repository's **Actions** tab, select **Verify and build Android APK**, and download the `Quant-Signal-Desk-APK` artifact from a successful run. The ZIP contains an APK and SHA-256 checksum. It is intended for personal testing on Android 8.0+ and is not a Google Play release.

The CI build signs with a newly generated test key on every run. Android will not accept it as an in-place update of a build signed with another key. To retain upgrade compatibility, use the same private signing key with a local build script; never commit or share that key. Uninstalling an earlier incompatible build removes its local widget settings and saved holdings.

With a conventional Android SDK (platform 36, build tools 35.0.0), JDK 17+, OpenSSL and zip, run `bash build-standard.sh`. Local builds create a signing key in `.signing` once and reuse it, so later builds install as updates. Back up that directory. To build against another installed platform, set `PLATFORM` to its `android.jar`.

Set `BUNDLETOOL` to the path of [bundletool](https://github.com/google/bundletool/releases) to also build the signed App Bundle that Google Play requires.

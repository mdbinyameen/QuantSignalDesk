# Cross-sectional signal study

Which liquid coins do better than others over the next 4, 24 and 72 hours, and is the difference tradable? The study also measures what followed after a coin jumped 20% in a day, which is the figure shown on the Movers tab.

## Design

- **Data:** four-hour candles, dollar volume and funding for 674 Binance USDT perpetual contracts from January 2020 through November 2026. 164 of them stopped trading before the end and stay in the sample. Stocks, metals, indexes and stablecoins are excluded.
- **Universe at each moment:** the 100 most-traded contracts over the previous 30 days, with at least 60 days of history and $5 million average daily volume.
- **Signals:** nine, each ranked across coins at the same moment. They are 1, 7 and 30-day momentum, 4-hour reversal, volume surge, 3-day funding, low volatility, distance from the 90-day high and taker buying.
- **Timing:** signals use closed bars. Positions open at the next bar's open. A delisted coin exits at its last traded price.
- **Split:** rules were chosen on data before July 2024 and frozen. July 2024 through November 2026 was scored once.

## Hold-out results

| Horizon | Rank IC | t | Long-short per period after perpetual costs | Top fifth minus market after 38 bp spot fees |
|---|---:|---:|---:|---:|
| 4h | +0.049 | 20.8 | -0.15% | -0.41% |
| 24h | +0.063 | 11.3 | -0.35% | -0.55% |
| 72h | +0.067 | 9.1 | -0.66% | -0.65% |

The ranking is real but does not make money. The lowest-ranked fifth beat the median coin only 45% of the time over 24 hours, yet a few very large winners kept its average return level with the top fifth. Costs then turn the result negative.

A separate in-sample search over 80 portfolio designs found a best Sharpe ratio of 1.57. The best of that many worthless designs would be expected to show about 2.32, so none was promoted.

## After a sharp daily rise, hold-out period

| Rise over the previous 24h | Cases | Rose in next 24h | Median next 24h | Mean next 24h |
|---|---:|---:|---:|---:|
| 20% or more | 1,580 | 39% | -3.5% | -0.6% |
| 10% to 20% | 3,647 | 43% | -1.2% | +0.1% |
| All coins | 88,200 | 46% | -0.4% | -0.1% |

## Daily lag-risk call

`crypto-signal-desk/research/daily.py` applies the frozen 24-hour weights each day and saves the call to the `research-data` branch before its window opens. Binance's archive publishes candles hours late, so a score made at 00:00 UTC covers 16:00 UTC to 16:00 UTC the next day. That delay weakens it:

| Lowest-scoring fifth, after July 2024 | Lagged the median coin | t |
|---|---:|---:|
| Entry at once | 56.3% | 15.0 |
| Entry 16 hours later, as published | 54.0% | 10.1 |

The delayed version was checked on the already-used hold-out period, so it is a robustness check, not a fresh confirmation. The published probabilities were set on data before July 2024 with the same delay. The live scorecard is the independent test: it starts empty and is never backfilled.

## Second engine: machine learning and richer data

The plan was written before any result was seen: `crypto-signal-desk/research/PLAN_V2.md`. It covers 143,000 coin-days from January 2023 through November 2026, with the same 16-hour delay as the live call. LightGBM is retrained each quarter on days whose outcome was already known and tested on the next quarter. One fixed setting was used, with no tuning.

| Model, tested January 2024 to November 2026 | Rank IC | t | Lowest fifth lagged | Long-short per day after costs |
|---|---:|---:|---:|---:|
| V1, frozen weights | +0.045 | 8.9 | 54.2% | -0.51% |
| M1, LightGBM on prices, volume, funding and size | +0.099 | 20.0 | 56.6% | -0.17% |
| M2, plus open interest and trader positioning | +0.100 | 20.1 | 56.5% | -0.13% |
| M3, plus order-book depth | +0.101 | 20.2 | 56.4% | -0.17% |

- **The better model passed its rule.** It beat V1 with a paired t of 10.0 and was ahead in every test year.
- **The gain came from the model, not the new data.** Positioning (t 0.5) and order-book depth (t 1.2) added nothing that can be told apart from luck. Depth was read from about the first hour of each day, so faster uses remain untested.
- **It still does not make money.** Every long-short result is negative after costs.
- **Control:** the same model trained on shuffled outcomes scored an IC of -0.009.
- **Live version:** Binance publishes funding monthly, so a daily model must leave it out. M2 without funding scored +0.099, which is level with M1. This was checked after the main test.

July 2024 through November 2026 had already been used to test V1, so this is a comparison and not final proof. That needs days from December 2026 onward.

### Daily call from the second engine

`daily2.py` runs beside the first engine, from the same candles plus the day's positioning. It uses M2 without funding, trained once on outcomes through November 2026 (`fit.py`, `engine2.txt`). In walk-forward testing its lowest fifth lagged 56.3% of the time over 1,064 days. Published chances come from 2024 and 2025 and held up in 2026: 56.0% against 56.6% for the lowest fifth, 44.0% against 41.8% for the highest.

Each reason in the app shows the coin's value, where it stands among coins and how often coins at that level lagged from January 2024 to November 2026 (`tenths.py`). These rates describe one input at a time and come from the same period used to choose the model. Both engines keep separate live scorecards, and the app compares them on the same days.

### Technical indicators

The plan was written first: `PLAN_V3.md`. Sixteen indicators, including RSI, MACD, ADX, Bollinger position, ATR, moving-average distance, beta and illiquidity, raised the rank IC from 0.098 to 0.100. The gain is not distinguishable from luck (t 1.0, 2.4 needed), so they were left out.

## Classic chart patterns

Forty patterns in the style of Murphy, Nison, Bulkowski, Wyckoff and Grimes were tested on daily candles from 2020 to November 2026. The rules are our own simple versions, not text from the books. The plan is `PLAN_V4.md`.

| Result | Patterns |
|---|---|
| As textbooks say, 2 | Shooting star, RSI rising above 70. Both warn of a fall. |
| Opposite, 5 | Bullish engulfing, 20-day breakout on high volume, MACD crossing up, close above the 60-day value area, close above the Ichimoku cloud. Coins lagged after each. |
| No clear effect, 33 | All others, including head and shoulders, double tops and bottoms, golden and death crosses, hammers and Wyckoff springs. |

No bullish pattern was followed by measurably better results than the middle coin. The strongest effect was the high-volume breakout: 42% beat the middle coin the next day, over 4,821 cases.

Limits: a second check against coins of similar volatility was added after the first result, and it could only remove findings. The figures compare coins with each other and ignore costs. They do not show that trading a pattern makes money. The test used Binance prices and dollar volume, while the app draws patterns from Kraken candles with volume counted in coins, so a few high-volume labels can differ.

## Trend rule

`trend.py` tests a published long-or-cash rule with fixed settings (`PLAN_TREND.md`). From May 2025 through November 2026, at 0.43% per trade:

| | Yearly return | Sharpe | Worst fall |
|---|---:|---:|---:|
| Hold BTC | -25.0% | -0.50 | 53.0% |
| BTC trend rule | -9.4% | -0.90 | 20.8% |
| Hold the 20 most-traded coins | -56.0% | -0.63 | 85.3% |
| Trend rule on those 20 | -3.4% | -0.60 | 9.3% |

Falls were smaller mainly because the rule held little. Holding the same coins at the rule's average size lost 4.8% and 3.7% a year. The BTC version failed its pre-written test. The 20-coin version passed narrowly, but it still lost money.

## Limits

Binance perpetual prices stand in for Kraken spot. Cases on the same day are related, so 1,580 cases carry less information than 1,580 independent ones. The hold-out is now used, so any new rule needs later data to confirm it. No signal from this study is used to recommend a trade.

## Direction: up or down

The plan was written first: `PLAN_V5.md`. Two models tried to predict whether each coin would rise, from 1 January 2024 to November 2026. None passed, so the app shows no direction call from this work.

| Model | Hold | Right | Always saying "fall" | Brier gain, t | After costs, per trade |
|---|---|---|---|---|---|
| Logistic | 1 day | 53.5% | 53.6% | 1.5 | -0.09% |
| LightGBM | 1 day | 52.1% | 53.6% | -2.9 | -0.17% |
| Logistic | 7 days | 56.4% | 58.1% | 0.3 | +0.14% (t 0.3) |
| LightGBM | 7 days | 54.2% | 58.1% | -1.7 | -0.09% |

A t above 2.5 was needed. On BTC, ETH, SOL, TAO, HYPE and PUMP the one-day models were right 51% of the time. The shuffled control showed no skill.

### Again, with more data and techniques

`PLAN_V6.md` added options-implied volatility, futures premium, spot-market buying, on-chain activity, crowd mood, stocks, the dollar and bond yields, for 20 large coins. Five techniques were tested: logistic regression, LightGBM, extra trees, a neural network and their average. None passed. Right calls ranged from 49.5% to 51.7% over 1 day and from 49.0% to 52.7% over 7 days, against 50.5% and 52.9% for always saying "fall". The most confident tenth of calls was right 50% to 58% of the time.

## A 90% price range

How far prices move is easier to predict than which way. The rule combines the last day's, week's and month's high-low ranges, and was tested walk-forward on the same 20 coins from 2024 to November 2026. It counts the highest and lowest price during the hold, not only the close.

| Hold | Stayed inside | By year | BTC, ETH, SOL, TAO, HYPE, PUMP | Average size, each side |
|---|---|---|---|---|
| 1 day | 90.7% | 89.9% to 91.3% | 89.5% to 92.5% | 9.9% |
| 7 days | 91.5% | 90.6% to 93.0% | 90.3% to 93.9% | 32.0% |

It met the pass mark set beforehand and had the narrowest range of the three methods. Misses come in clusters, because coins fall together. The test used Binance futures prices, while the app uses Kraken prices and shows each coin's own hit rate there.

## Chance of reaching a price

`PLAN_V7.md` asked for the chance that a coin touches a level within 1 or 7 days. The volatility estimate of the price range scales past moves, and the chance is the share that went far enough. Tested walk-forward on 20 large coins from 2024 to November 2026, starting at every four-hour open.

| Level, 1 day | Stated and actual, by fifth of stated chance | Better than ignoring volatility, t | Result |
|---|---|---|---|
| Rise 5% | 5/6, 13/13, 19/18, 26/24, 39/38 | 12.2 | Passed |
| Fall 5% | 6/6, 13/14, 19/20, 26/26, 39/38 | 10.0 | Passed |
| Rise 10% | 1/1, 2/2, 4/4, 7/5, 15/13 | 5.4 | Passed, not shown |
| Fall 10% | 1/1, 2/2, 4/4, 6/5, 13/10 | 2.5 | Failed |

Over 7 days, rises of 5% and 10% passed. Rises of 20% and all falls failed, mostly because falls came more often than stated in some groups. The app shows only the 5% pair for one day, because rises without the matching falls would mislead. PUMP moved 5% more often than stated: 43% against 36% for rises and 42% against 37% for falls.

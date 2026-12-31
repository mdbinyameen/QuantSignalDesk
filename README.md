<img src="docs/quant-signal-desk.svg" width="48" height="48" alt="Quant Signal Desk icon">

# Quant Signal Desk

A crypto research app for Android, with a web dashboard. It explains the market in plain words, shows how much a coin normally moves, and helps you limit losses. It has no access to accounts or wallets and cannot trade.

- [Download the latest Android app](https://github.com/mdbinyameen/QuantSignalDesk/releases/latest) (Android 8.0 or newer)
- [Open the web dashboard](https://mdbinyameen.github.io/QuantSignalDesk/)
- [See the pretend $100 account](https://mdbinyameen.github.io/QuantSignalDesk/practice.html)
- [Read the privacy policy](docs/PRIVACY.md)

## What the app shows

| Tab | What it tells you |
| --- | --- |
| Today | Whether the market is weak, mixed or strong, and the price of eleven coins |
| Coins | A plain verdict, candle charts with technical indicators, the normal price range, the chance of a 5% move, and details that open when tapped |
| My money | What you could lose in a crash and how to stay within your limit. Your entries stay on the phone |
| Explore | Coins that already rose today, coins our daily call rates weak, and older tools |

Prices update every minute while the app is open. Trends and daily calls use daily closing prices.

## What works and what does not

Each idea was tested on past data. The app says so when one failed.

- **Works:** the 90% price range held about 91% of the time. The chance of a 5% move within a day was within 2 points of what happened, on average.
- **Works a little:** coins the daily call flagged as weak did worse than the middle coin 56% of the time. Trading on it lost money after fees.
- **Does not work:** predicting whether a price goes up or down. No method we tested beat a simple guess.

See the [study](docs/CROSS_SECTIONAL.md), the [four-hour backtest](docs/BACKTEST.md) and the [24 and 72-hour forecasts](docs/HOLDING_PERIODS.md).

## How it runs

GitHub's computers save a daily call before 16:00 UTC, mark earlier ones, and update a pretend $100 account that uses Hyperliquid's public prices. The phone app gets prices directly from public exchange feeds.

- [Android app](crypto-signal-desk/android/README.md)
- [Dashboard](crypto-signal-desk/dashboard/README.md)
- [Research and daily job](crypto-signal-desk/research/README.md)
- [Project guide for Claude Code](.claude/skills/quant-signal-desk/SKILL.md)

For research and learning, not financial advice. You can lose all the money you put into crypto.

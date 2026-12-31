---
name: quant-signal-desk
description: Everything needed to work on Quant Signal Desk, the Android crypto research app, its dashboard, daily engine and pretend $100 account. Use for any question about what the app does, whether a signal works, why a coin says wait, prices, predictions, leverage, releases, or any change to this repository.
---

# Quant Signal Desk

A crypto research product. It explains the market in plain words and never trades. Repository: `mdbinyameen/QuantSignalDesk`, public. Package: `app.signals.cryptodesk`.

This guide was written on 31 December 2026 at app version 0.17.0. Versions, live results and open pull requests change, so check them with the commands below instead of quoting this page.

## Parts

| Part | Where | Runs on |
|---|---|---|
| Android app and widget, plain Java, no libraries | `crypto-signal-desk/android` | The phone |
| Web dashboard and `practice.html` | `crypto-signal-desk/dashboard` | GitHub Pages: https://mdbinyameen.github.io/QuantSignalDesk/ |
| Daily call from two engines, and the pretend account | `crypto-signal-desk/research` | GitHub Actions, once a day |
| Saved calls, scores and pretend trades | branch `research-data` | Written only by the daily job |

No AI model picks coins. The second engine is a trained LightGBM model (`engine2.txt`) with fixed rules.

## The app

Eleven coins: BTC, ETH, SOL, XRP, ADA, LINK, DOGE, AVAX, TAO, HYPE, PUMP. The first eight make the market score.

- **Today**: market weak, mixed or strong, and each coin's price.
- **Coins**: verdict, candle chart (4 hours, 1 day, 1 week) with averages, bands, volume, RSI, MACD and a 7-day range, chances of a 5% move, normal range, then rows that open: leverage, chart patterns, size, trend, risk, order books, futures.
- **My money**: quantities and cash typed by the user, kept on the phone. Shows a plan that fits a loss limit.
- **Explore**: coins already rising, coins the daily call rates weak, paper forecasts, widget settings.

Prices come from Kraken when the app opens (if over 15 minutes old), every minute while it is open, and on **Update prices**. The widget asks Android for an update every 30 minutes. Trends, ranges and calls use daily closes.

Main files in `android/src/app/signals/cryptodesk/`: `DeskActivity` (all four tabs), `DeskScreen` (shared layout), `Market` (network and storage), `Research` (score and risk), `CandleChart` and `Indicators` (every price chart), `PriceRange` and `ChanceTable`, `LagRisk` (daily call), `Venues` and `Depth` (order books), `Plan`, `Movers`, `Leverage`, `Patterns`. `PatternStats` and `ChanceTable` are written by research scripts; do not edit them by hand.

## What was tested, and what it means

Be exact about these. Never present a failed idea as working. Details: `docs/CROSS_SECTIONAL.md` and `research/PLAN_*.md`.

| Idea | Result |
|---|---|
| Up or down over 1 or 7 days | **Failed.** The best model was right 53.5% of the time; always saying "fall" scored 53.6% |
| Daily call: which coins trail the middle coin over 24 hours | Works a little: flagged coins trailed 56.3% of the time over 1,064 past days. Trading on it lost money after fees |
| 90% price range | Works: held about 91% of the time |
| Chance of touching 5% up or down in 24 hours | Works: within 2 points of reality by group. PUMP moves more than stated |
| 40 chart patterns | 2 behaved as textbooks say, 5 did the opposite, 33 showed no clear effect |
| Waiting out falling trends | Made losses smaller. Did not make a profit |
| 24 and 72-hour paper forecasts | Failed after costs. Kept in Explore as an older model |
| Leverage | Learning only. 10x and 20x often lost the whole stake |

The hold-out data up to November 2026 has been used. A new idea needs a written plan with its pass mark before any result is seen, then a walk-forward test, and it is shown only if it passes.

## Pretend $100 account

`research/paper.py` follows the daily call on Hyperliquid's public prices, with real fees and funding. Rules: `research/PLAN_PAPER.md`. Started 31 December 2026. Judge it after 90 daily runs, not earlier. It has no key and cannot place an order. Changing a rule means starting a new record.

Results: https://mdbinyameen.github.io/QuantSignalDesk/practice.html and `data/paper.json` beside it.

## Daily job

`.github/workflows/daily-research.yml` has many start times from 04:08 to 15:38 UTC, because GitHub starts late or skips. `make_calls.sh` waits for Binance's archive, saves both calls before 16:00 UTC, then runs `paper.py`. Saved calls are never rewritten and missed days are never filled in. Nobody is alerted when a day is missed.

```sh
gh run list --workflow daily-research.yml -L 5
git fetch origin research-data && git log --oneline -5 origin/research-data
curl -s https://mdbinyameen.github.io/QuantSignalDesk/data/paper.json
gh release list -L 3 && gh pr list
```

If a day has no call and it is before 15:45 UTC: `gh workflow run daily-research.yml --ref main`.

## Test and build

```sh
cd crypto-signal-desk/android && bash test/run.sh      # JDK 17
bash build-standard.sh                                 # needs ANDROID_SDK_ROOT, platform 36, build tools 35.0.0
cd ../dashboard && npm test && npm run build && npm run validate   # Node 24
cd ../research && pip install -r requirements.txt && for t in test_*.py; do python -W ignore "$t"; done   # Python 3.12
```

Check screen changes on an emulator: light, dark and large text, with a crash count from `adb logcat`.

## Release

1. Raise `versionCode` and `versionName` in `android/AndroidManifest.xml`.
2. Open a pull request to `main` and wait for the three checks: android, dashboard, research.
3. Ask the owner before merging, each time. Say that merging releases the app.
4. A merge that changes `android/src`, `android/res` or the manifest starts `release-android.yml`. It creates the GitHub release only. Do not create a second release by hand.
5. Google Play is separate, and the owner said no to it on 31 December 2026. Only when they ask: `gh workflow run release-android.yml --ref main -f play=true`, which uploads to internal testing and makes another GitHub release.

Changes to documents, research or the dashboard do not release the app.

## Rules

- No wallet connection, private key, seed phrase or live order. If asked to trade real money, explain that nothing tested makes a profit after costs, and point to the pretend account.
- The repository is public. Never commit the owner's holdings, email addresses, keys, `.env` or `.signing`.
- The signing key exists as GitHub secrets in the `google-play` environment. Local builds use a different key, so they cannot update an app installed from Play.
- When the app contacts a new service or stores something new, update `docs/PRIVACY.md` in the same change.
- Write for a reader who does not know finance: answer first, short sentences, everyday words. Say what was not checked.

## Known gaps

- Not tested on a physical phone, a tablet or with a screen reader.
- The Google Play listing text and screenshots in `android/store` show the design before 0.14.0 and eight coins.
- No news, hacks or token-unlock data reach the engine.

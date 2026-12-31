# Research

Cross-sectional crypto study and the daily lag-risk call. Results and limits are in [docs/CROSS_SECTIONAL.md](../../docs/CROSS_SECTIONAL.md).

**Daily call.** `.github/workflows/daily-research.yml` runs `daily.py`, which scores about 100 liquid coins with the frozen weights in `rules.json`. It saves the call to the `research-data` branch before the 24-hour window opens at 16:00 UTC, then marks earlier calls. The dashboard workflow copies the result to GitHub Pages, where the app reads it. A saved call is never rewritten and missed days are never backfilled.

**Pretend account.** `paper.py` follows the second engine's call with a pretend $100 on Hyperliquid's public prices, by the rules in `PLAN_PAPER.md`. It holds no key and cannot place an order. The results are on the dashboard's `practice.html`. Check it with `python test_paper.py`.

**Study.** With Python 3.12 and `requirements.txt` installed, run in order: `download.py`, `regimes.py` (needs JDK 17), `engine.py research`, `design.py`, `engine.py holdout`, `delay.py`. The download holds 46,625 files and takes about 11 minutes. The hold-out period has been used, so new rules need data after November 2026.

**Second engine.** `flows.py` downloads open interest, positioning and order-book depth into `catalog/flows` (47 months took about 30 minutes). `model.py` then runs the comparison planned in `PLAN_V2.md`, `live_variant.py` checks a version that can run daily, and `trend.py` tests the rule in `PLAN_TREND.md`.

**Second engine, live.** The same workflow runs `daily2.py` after `daily.py`. `make_calls.sh` waits for Binance's archive, because GitHub starts scheduled jobs hours late or not at all. `fit.py` trained `engine2.txt`, `tenths.py` measured the evidence in `rules2.json`, and `technical.py` tested the indicators planned in `PLAN_V3.md`. `patterns.py` tested the chart patterns planned in `PLAN_V4.md` and writes the app's `PatternStats.java`. `direction.py` ran the up-or-down test planned in `PLAN_V5.md`. `extra.py` downloads the added data and `improve.py` ran the tests planned in `PLAN_V6.md`. `chances.py` ran the test planned in `PLAN_V7.md` and writes the app's `ChanceTable.java`. Do not retrain the model without starting a new live record.

**Checks.** `python test_daily.py`, `python test_model.py`, `python test_daily2.py`, `python test_technical.py`, `python test_patterns.py`, `python test_direction.py`, `python test_improve.py` and `python test_chances.py`.

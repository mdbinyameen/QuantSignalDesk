# Research

Cross-sectional crypto study and the daily lag-risk call. Results and limits are in [docs/CROSS_SECTIONAL.md](../../docs/CROSS_SECTIONAL.md).

**Daily call.** `.github/workflows/daily-research.yml` runs `daily.py`, which scores about 100 liquid coins with the frozen weights in `rules.json`. It saves the call to the `research-data` branch before the 24-hour window opens at 16:00 UTC, then marks earlier calls. The dashboard workflow copies the result to GitHub Pages, where the app reads it. A saved call is never rewritten and missed days are never backfilled.

**Study.** With Python 3.12 and `requirements.txt` installed, run in order: `download.py`, `regimes.py` (needs JDK 17), `engine.py research`, `design.py`, `engine.py holdout`, `delay.py`. The download holds 46,625 files and takes about 11 minutes. The hold-out period has been used, so new rules need data after November 2026.

**Checks.** `python test_daily.py` runs all of them.

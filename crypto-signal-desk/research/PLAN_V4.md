# Chart patterns: plan written before any result was seen (30 December 2026)

**Question.** Do classic chart patterns say anything about what a coin does next?

**Patterns, 40.** Sixteen candlestick patterns in the style of Nison, sixteen chart signals in the style of Murphy and Bulkowski: 20-day breakouts with and without high volume, 50/200-day crosses, RSI 30/70, MACD crosses, double tops and bottoms, head and shoulders, and RSI divergence, and eight more added before any result was seen: Wyckoff-style springs and upthrusts, 60-day volume-profile breaks, Ichimoku cloud breaks, and Grimes-style pullbacks. The exact rules are our own simple versions in `patterns.py`. The books were not used as a source text.

**Data.** Daily candles built from the study's four-hour candles, for coins eligible that day, 2020 through November 2026. Coins that stopped trading are included. A pattern counts at the close that completes it. Entry is the next open.

**Measure.** The share of cases that beat the middle eligible coin over the next 1 and 7 days, averaged by day, minus 50%. Overlapping days are handled with a Newey-West t.

**A pattern "worked"** only if the direction matches the textbook, the t is above 3.42 (0.05 split over 80 tests), and the direction is the same before and after July 2024. "Opposite" needs the same strength the other way. Everything else is "no clear effect". Patterns with fewer than 100 cases are "too few cases".

**Use.** The app shows the pattern with its measured rate, whatever the result. Patterns do not change the engine's score.

## Added after the first result

Almost every pattern, bullish or bearish, scored below 50%. Patterns appear mostly on jumpy coins, and those lag anyway. So a second check was added: each case is also compared with coins of similar 30-day volatility on the same day, and must pass the same t of 3.42 in the same direction. This check can only remove findings, never add one.

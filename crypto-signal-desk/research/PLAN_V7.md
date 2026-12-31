# Chance of reaching a price: plan written before any result was seen (31 December 2026)

**Question.** Can we state the chance that a coin touches a price 5%, 10% or 20% above or below the current one within 1 or 7 days?

**Data.** The twenty coins of `PLAN_V6.md`, four-hour candles, starting at every four-hour open, because the app is opened at any time of day.

**Method.** The volatility estimate of the 90% price range, known at the last daily close, scales each past move. The chance of touching a level is the share of past scaled moves that went at least that far. Rises and falls are counted separately. It is refreshed each quarter from outcomes already known. First test quarter is Q1 2024.

**Baseline.** The share of all past cases that touched the same level, without looking at volatility.

**Tests, 10.** Five levels up and down: 5% and 10% over 1 day, and 5%, 10% and 20% over 7 days.

**Added to the app only if**, for every level shown, the Brier score beats the baseline with a daily Newey-West t above 2.8, and the stated chance is honest: in each fifth of stated chances, the average stated and actual rate differ by at most 5 points overall, and for each of BTC, ETH, SOL, TAO, HYPE and PUMP the averages differ by at most 8 points. A level that fails is not shown.

**Not claimed.** Whether a rise or a fall comes first, or that trading on the chances makes money.

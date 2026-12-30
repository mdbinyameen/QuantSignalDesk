# Technical indicators: plan written before any result was seen (30 December 2026)

**Question.** Do classic technical indicators improve the live version of the second engine (M2 without funding)?

**Added inputs, 16, all from four-hour candles and ranked across coins.** RSI over 14 periods and 14 days, MACD histogram, distance from the 20-day and 50-day averages, Bollinger position, 14-day range position, ATR, ADX, trend direction (+DI minus -DI), 30-day skew, best day in 30 days, beta to the market, coin-specific volatility, illiquidity, and share of volume on rising bars. Nothing needs more than 90 days of history, because the live job holds 100.

**Test.** Same rows, delay, walk-forward quarters and fixed LightGBM setting as PLAN_V2.md. One run.

**Rule.** The technical version goes live only if its daily rank IC beats the version without them with a paired Newey-West t above 2.4, and in each of 2024, 2025 and 2026. Otherwise the simpler version goes live.

**Limit.** These years have now been used several times. The live record from the first published call is the real test.

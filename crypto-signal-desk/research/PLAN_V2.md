# Stronger engine: plan written before any result was seen (30 December 2026)

**Question.** Do order-book depth, open interest and trader positioning, or a machine-learning model, rank coins better than the frozen 24h rule (V1)?

**Rows.** Each eligible coin (same rule as V1) at each 00:00 UTC close, from January 2023 to November 2026. Entry is the 16:00 UTC open, because the data is published hours late. Hold is 24 hours.

**Target.** The coin's percentile rank of return among eligible coins that day.

**Models.** LightGBM with one fixed setting and no tuning.
- V1: frozen weights.
- M1: LightGBM on V1's own inputs, plus the coin's size and trend.
- M2: M1 plus open interest and positioning.
- M3: M2 plus order-book depth, read from the start of each day's file.

**Testing.** Walk forward: train only on days whose outcome was already known, retrain each quarter, first test quarter is Q1 2024.

**Rule for replacing V1.** The best of M1 to M3 must beat V1's daily rank IC with a paired Newey-West t above 2.4 (0.05 split over three models), and also beat it in each test year. Otherwise V1 stays.

**Money.** Also report the top-fifth minus bottom-fifth return after costs and funding. A profit claim needs a positive result with t above 2.4.

**Limit.** July 2024 to November 2026 was already used to test V1, so this is a comparison, not final proof. Final proof needs days from December 2026 onward, scored once.

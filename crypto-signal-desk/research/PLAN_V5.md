# Direction: plan written before any result was seen (30 December 2026)

**Question.** Can we say whether a coin will rise or fall, not only whether it will lag other coins?

**Rows.** Each eligible coin at each 00:00 UTC close, January 2021 to November 2026. Entry is the 16:00 UTC open, as for the live call. Holds are 1 day and 7 days.

**Inputs, 19.** The coin's own returns over 1, 3, 7, 30 and 90 days divided by its volatility, volatility, distance from its 90-day high and 200-day average, volume surge, funding, buyer-led share, open-interest change and trader positioning, plus Bitcoin's and the market's recent returns and volatility. Values are not ranked across coins, because ranks remove the market's direction. Positioning exists only from 2023.

**Models.** Logistic regression and LightGBM, one fixed setting each, no tuning. Walk forward: retrain each quarter on days whose outcome was already known. First test quarter is Q1 2024.

**Baseline.** The share of rises in the training days, which needs no skill.

**Added to the app only if** a model's Brier score beats the baseline with a daily Newey-West t above 2.5 (0.05 split over four tests), and beats it in 2024, 2025 and 2026. A claim of profit also needs a positive average return after 0.2% round-trip cost and funding, with t above 2.5.

**Control.** The same models on shuffled days must show no skill.

**Limit.** Coins move together, so 100 coins on one day are close to one observation. All statistics are therefore by day.

# More data, more techniques, and a 90% price range: plan written before any result was seen (30 December 2026)

## Part 1: direction again

**Coins.** Twenty large ones: BTC, ETH, SOL, XRP, BNB, DOGE, ADA, AVAX, LINK, LTC, DOT, TRX, BCH, NEAR, SUI, TAO, HYPE, PUMP, UNI, AAVE. They were chosen by size today, which favours coins that survived.

**New data.** Options-implied volatility for BTC and ETH (Deribit), futures premium over the index and spot-market buying (Binance), Bitcoin and Ether on-chain activity (Coin Metrics), crowd mood (alternative.me), and the S&P 500, Nasdaq, VIX, dollar and bond yields (FRED). Each value is used only after it would have been published: one day late for markets and on-chain data, eight days late for the dollar index.

**Techniques.** Logistic regression, LightGBM, extra trees, a small neural network, and the average of all four. Fixed settings, no tuning. Timing, walk-forward testing, costs and the baseline are as in `PLAN_V5.md`.

**Pass mark.** As in `PLAN_V5.md`, but t above 2.8 because ten tests are run (five techniques, 1 and 7 days). Accuracy on the most confident calls is reported, not used to pass.

## Part 2: a 90% price range

**Question.** Can we state a range that the price stays inside, at every moment, for the next 1 or 7 days, 90% of the time? The range starts at 00:00 UTC and is symmetric in log price.

**Methods.** A volatility estimate times a multiplier. Estimates: 30-day volatility; exponentially weighted volatility (decay 0.94) from daily high-low ranges; and an average of 1, 7 and 30-day ranges with fitted weights. The multiplier is the 90th percentile of past moves over the estimate, across the twenty coins, refreshed each quarter from days whose outcome was already known.

**Pass mark.** Coverage from 2024 to November 2026 must be 88% to 92% overall, 86% to 94% in each year, and 85% to 95% for each of BTC, ETH, SOL, TAO, HYPE and PUMP. Among methods that pass, the narrowest average range is used.

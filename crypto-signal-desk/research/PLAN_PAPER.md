# Pretend $100 account on Hyperliquid prices: rules written before the first trade (31 December 2026)

**Question.** Would trading the second engine's daily call with $100 have made money on Hyperliquid, after costs? The earlier test says trading on the score loses after fees, so a loss is the expected result.

**No real money.** The script reads public prices only. It holds no wallet or key and has no code that can place an order.

**Rules**
- Once a day, right after the day's call is saved, using the prices at that moment.
- Buy up to 3 coins from the best fifth of the call, highest score first. Bet against up to 3 coins from the worst fifth, lowest score first.
- Each new position is one sixth of the account. New positions never take the total above the account's value, so nothing is borrowed.
- Keep a position while its coin stays in the same fifth. Otherwise close it.
- Skip coins that Hyperliquid does not list, that traded under $1 million there in 24 hours, or whose price does not match the call's coin.
- Hyperliquid's smallest order is $10. If the account falls below $60, close everything and stop for good.

**Costs.** Every trade takes the prices in the live order book and pays the 0.045% taker fee. Funding is charged from Hyperliquid's published hourly rates, valued at the day's price.

**Compared with** $100 of BTC bought at the first run with the same fee and held, and with $100 left in cash.

**Judged** after 90 days, not earlier. It moves on to Hyperliquid's test network only if it beats both. A rule change starts a new record; this one is kept.

**Not covered.** Outages, orders that fail, and price moves between the daily runs that would have forced a real position closed.

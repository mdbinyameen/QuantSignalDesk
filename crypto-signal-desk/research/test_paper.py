"""The pretend account must follow PLAN_PAPER.md: costs charged, nothing borrowed, right coins, and a hard stop."""
from datetime import datetime, timedelta, timezone

import paper

now = datetime(2027, 1, 1, 12, tzinfo=timezone.utc)
spec = lambda price, **k: {"price": price, "volume": 5e6, "decimals": 3, "delisted": False, **k}
coin = lambda s, fifth, score, price=10, contract=None: {"contract": contract or s + "USDT", "symbol": s, "fifth": fifth, "score": score, "price": price}
market = {"BTC": spec(50_000, decimals=5), "A": spec(10), "B": spec(10), "kC": spec(10), "D": spec(10), "THIN": spec(10, volume=1e5), "SAME": spec(90),
          "X": spec(10), "Y": spec(10), "GONE": spec(10, delisted=True)}
coins = [coin("A", 5, .9), coin("THIN", 5, .8), coin("SAME", 5, .7), coin("GONE", 5, .65), coin("C", 5, .6, contract="1000CUSDT"), coin("B", 5, .5), coin("D", 5, .4), coin("X", 1, -.9), coin("Y", 1, -.8)]
# Buying costs 1% more than the listed price and selling gets 1% less.
book = lambda c: [[{"px": market[c]["price"] * .99, "sz": 1e6}], [{"px": market[c]["price"] * 1.01, "sz": 1e6}]]
none = lambda c, since: 0

assert abs(paper.fill([{"px": 10, "sz": 1}, {"px": 20, "sz": 5}], 2) - 15) < 1e-9
try:
    paper.fill([{"px": 10, "sz": 1}], 2)
    raise AssertionError("filled more than the book held")
except RuntimeError:
    pass
s = paper.trade(None, coins, market, book, none, now)
assert [(p["coin"], p["side"]) for p in s["positions"]] == [("A", 1), ("kC", 1), ("B", 1), ("X", -1), ("Y", -1)], s["positions"]
assert sum(p["size"] * 10 for p in s["positions"]) <= 100 and abs(s["positions"][0]["entry"] - 10.1) < 1e-9 and abs(s["positions"][3]["entry"] - 9.9) < 1e-9
spent = sum(p["size"] * (.1 + p["entry"] * paper.FEE) for p in s["positions"])
assert abs(s["days"][0]["account"] - (100 - spent)) < 1e-3 and abs(s["days"][0]["btc"] - 99.955) < 1e-9

# A leaves its group and is replaced by D. Funding of 1% costs buyers and pays sellers.
before, held = s["cash"], {p["coin"]: p["size"] for p in s["positions"]}
coins[0]["fifth"] = 4
s = paper.trade(s, coins, market, book, lambda c, since: .01, now + timedelta(days=1))
assert [p["coin"] for p in s["positions"]] == ["kC", "B", "X", "Y", "D"] and s["closed"][0]["coin"] == "A" and abs(s["closed"][0]["exit"] - 9.9) < 1e-9
assert abs(s["funding"] - .1 * (held["A"] + held["kC"] + held["B"] - held["X"] - held["Y"])) < 1e-9
assert abs(sum(c["result"] for c in s["closed"]) - (s["cash"] - 100 + sum(p["fee"] + p["funding"] for p in s["positions"]))) < 1e-3, "the trades must add up to the cash"

# A tripled short sinks the account: everything closes and it never trades again.
market["X"]["price"] = market["Y"]["price"] = 30
s = paper.trade(s, coins, market, book, none, now + timedelta(days=2))
assert s["ended"] == "2027-01-03" and not s["positions"] and abs(s["days"][-1]["account"] - s["cash"]) < 1e-3
assert len(paper.trade(s, coins, market, book, none, now + timedelta(days=3))["days"]) == 3
print("Pretend account checks passed.")

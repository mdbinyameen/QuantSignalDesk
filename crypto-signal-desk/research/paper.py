"""The pretend $100 account of PLAN_PAPER.md. Reads Hyperliquid's public prices. It has no key and cannot place an order.

  paper.py <store>

Run after daily2.py. Runs once a day; a second run on the same day does nothing.
"""
import json, math, re, sys, time, urllib.request
from datetime import datetime, timezone
from pathlib import Path

START, SLOTS, FEE, STOP, SMALLEST, MIN_VOLUME = 100, 3, .00045, 60, 10, 1e6


def ask(**body):
    request = urllib.request.Request("https://api.hyperliquid.xyz/info", json.dumps(body).encode(), {"Content-Type": "application/json"})
    for wait in (2, 10, None):
        try:
            with urllib.request.urlopen(request, timeout=20) as r:
                return json.load(r)
        except OSError:
            if wait is None:
                raise
            time.sleep(wait)


def fill(levels, size):
    """Average price for the whole size, taken from the order book."""
    left, paid = size, 0
    for level in levels:
        part = min(left, float(level["sz"]))
        left, paid = left - part, paid + part * float(level["px"])
        if left <= size * 1e-9:
            return paid / size
    raise RuntimeError("The order book is too thin to fill the order.")


def match(coin, market):
    """Hyperliquid's name for a coin of the call, or None. The price check stops two coins that share a ticker."""
    unit = {"1000000": 1e6, "1M": 1e6, "1000": 1e3}.get((re.match(r"(1000000|1000|1M)(?=[A-Z])", coin["contract"]) or [""])[0], 1)
    for name, per in ((coin["symbol"], 1), ("k" + coin["symbol"], 1e3)):
        m = market.get(name)
        if m and not m["delisted"] and m["volume"] >= MIN_VOLUME and .7 < m["price"] / per / (coin["price"] / unit) < 1.4:
            return name


def worth(state, market):
    return state["cash"] + sum(p["side"] * p["size"] * (market[p["coin"]]["price"] - p["entry"]) for p in state["positions"])


def trade(state, coins, market, book, funding, now):
    """One day. `book(coin)` gives [bids, asks]; `funding(coin, since)` gives the summed hourly rates."""
    today = now.date().isoformat()
    if not state:
        state = {"started": today, "cash": START, "fees": 0, "funding": 0, "btc_start": market["BTC"]["price"], "last_run": None, "ended": None, "positions": [], "closed": [], "days": []}
    if state["ended"]:
        return state
    fifth = {c["contract"]: c["fifth"] for c in coins}

    def pay(fee):
        state["cash"] -= fee
        state["fees"] += fee

    def close(p, why):
        m = market[p["coin"]]
        price = m["price"] if m["delisted"] else fill(book(p["coin"])[0 if p["side"] > 0 else 1], p["size"])
        gain, fee = p["side"] * p["size"] * (price - p["entry"]), FEE * p["size"] * price
        state["cash"] += gain
        pay(fee)
        state["positions"].remove(p)
        state["closed"].append({**p, "exit": price, "closed": today, "why": why, "result": round(gain - fee - p["fee"] - p["funding"], 4)})

    for p in list(state["positions"]):
        cost = p["side"] * p["size"] * market[p["coin"]]["price"] * funding(p["coin"], state["last_run"])
        state["cash"] -= cost
        state["funding"] += cost
        p["funding"] += cost
        if market[p["coin"]]["delisted"] or fifth.get(p["contract"]) != (5 if p["side"] > 0 else 1):
            close(p, "no longer in its group")
    if worth(state, market) < STOP:
        for p in list(state["positions"]):
            close(p, "account below $60")
        state["ended"] = today
    else:
        for side, group in ((1, 5), (-1, 1)):
            for c in sorted((c for c in coins if c["fifth"] == group), key=lambda c: -side * c["score"]):
                name = match(c, market)
                if sum(p["side"] == side for p in state["positions"]) == SLOTS:
                    break
                if not name or any(p["coin"] == name for p in state["positions"]):
                    continue
                total = worth(state, market)
                stake = min(total / (2 * SLOTS), total - sum(p["size"] * market[p["coin"]]["price"] for p in state["positions"]))
                step = 10 ** market[name]["decimals"]
                size = math.floor(stake / market[name]["price"] * step) / step
                if size * market[name]["price"] < SMALLEST:
                    continue
                price = fill(book(name)[1 if side > 0 else 0], size)
                fee = FEE * size * price
                pay(fee)
                state["positions"].append({"coin": name, "contract": c["contract"], "side": side, "size": size, "entry": price, "opened": today, "fee": fee, "funding": 0})
    for p in state["positions"]:
        p["price"] = market[p["coin"]]["price"]
    state["last_run"] = int(now.timestamp() * 1000)
    state["days"].append({"date": today, "at": now.isoformat(timespec="seconds"), "account": round(worth(state, market), 4), "btc": round(START * (1 - FEE) * market["BTC"]["price"] / state["btc_start"], 4)})
    return state


def main(store):
    store, now = Path(store), datetime.now(timezone.utc)
    path, call = store / "paper.json", store / "calls2" / f"{now:%Y-%m-%d}.json"
    state = json.loads(path.read_text()) if path.exists() else None
    if not call.exists():
        return print("No call for today yet, so the pretend account waits.")
    if state and (state["ended"] or state["days"][-1]["date"] == f"{now:%Y-%m-%d}"):
        return print("The pretend account is up to date.")
    meta, live = ask(type="metaAndAssetCtxs")
    market = {u["name"]: {"price": float(x["markPx"]), "volume": float(x["dayNtlVlm"]), "decimals": u["szDecimals"], "delisted": u.get("isDelisted", False)} for u, x in zip(meta["universe"], live)}
    # shortcut: one reply holds 500 hourly rates, page through them if the job can stop for over 20 days.
    funding = lambda coin, since: sum(float(r["fundingRate"]) for r in ask(type="fundingHistory", coin=coin, startTime=since))
    state = trade(state, json.loads(call.read_text())["coins"], market, lambda coin: ask(type="l2Book", coin=coin)["levels"], funding, now)
    new = path.with_suffix(".new")
    new.write_text(json.dumps(state))
    new.replace(path)
    print("Pretend account:", state["days"][-1], len(state["positions"]), "open,", len(state["closed"]), "closed")


if __name__ == "__main__":
    main(sys.argv[1])

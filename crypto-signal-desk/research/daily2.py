"""The second engine's daily call, made beside daily.py from the same candles plus open interest and trader positioning.

  daily2.py <store> <cache>

Run after daily.py. The model is fixed: engine2.txt was trained once, on outcomes through November 2026. A saved call is never rewritten.
"""
import json, sys
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path

import lightgbm as lgb
import numpy as np
import pandas as pd

import daily, engine as e, flows
from model import BOOK, FLOW, features

RULES = json.loads((daily.HERE / "rules2.json").read_text())
MARKET = ("market_7d", "market_vol")        # the same value for every coin
LABELS = {"momentum_1d": "24-hour return", "momentum_7d": "7-day return", "momentum_30d": "30-day return", "reversal_4h": "Fall in the last 4 hours",
          "volume_surge": "Volume against normal", "low_volatility": "Calm price", "near_90d_high": "Closeness to 90-day high", "taker_buying": "Share of buyer-led trades",
          "size": "Amount traded", "oi_turnover": "Open futures against trading", "oi_change": "Change in open futures", "top_ratio": "Large traders betting on a rise",
          "crowd_ratio": "Accounts betting on a rise", "crowd_change": "Change in accounts betting on a rise", "taker_ratio": "Futures buying against selling",
          "market_7d": "Market return this week", "market_vol": "Market swings"}


def facts(d, f, bar):
    """Each input in plain words, from its actual value."""
    raw = {k: x.loc[bar] for k, x in e.raw_signals(d).items()}
    f = f.set_index("contract")
    pct = lambda x: f"{100 * (np.exp(x) - 1):+.1f}%"
    traded = d["quote_volume"].iloc[-30 * e.DAY:].sum() / 30
    money = lambda x: f"${x / 1e9:.1f} billion" if x >= 1e9 else f"${x / 1e6:.0f} million"
    out = {}
    for n in f.index:
        r, p = {k: x[n] for k, x in raw.items()}, f.loc[n]
        out[n] = {"momentum_1d": f"Moved {pct(r['momentum_1d'])} in 24 hours", "momentum_7d": f"Moved {pct(r['momentum_7d'])} in 7 days",
                  "momentum_30d": f"Moved {pct(r['momentum_30d'])} in 30 days", "reversal_4h": f"Moved {pct(-r['reversal_4h'])} in the last 4 hours",
                  "volume_surge": f"Volume is {np.exp(r['volume_surge']):.1f} times normal", "low_volatility": f"Price swings of {-100 * r['low_volatility'] * np.sqrt(365 * e.DAY):.0f}% a year",
                  "near_90d_high": f"{100 * (1 - np.exp(r['near_90d_high'])):.0f}% below its 90-day high", "taker_buying": f"Buyers led {100 * (r['taker_buying'] + .5):.1f}% of trading",
                  "size": f"About {money(traded[n])} of futures traded a day", "oi_turnover": f"Open futures equal {p.oi_value / traded[n]:.1f} days of trading",
                  "oi_change": f"Open futures changed {100 * p.oi_change:+.1f}% in a day", "top_ratio": f"Large traders hold {p.top_ratio:.2f} of bets on a rise for each bet on a fall",
                  "crowd_ratio": f"{p.crowd_ratio:.2f} accounts bet on a rise for each one betting on a fall", "crowd_change": f"The ratio of accounts betting on a rise changed by {p.crowd_change:+.2f} in a day",
                  "taker_ratio": f"Futures buying was {p.taker_ratio:.2f} times selling"}
    return out


def place(k, tenth):
    """The coin's tenth in words. Two inputs are stored upside down."""
    if k in ("low_volatility", "reversal_4h"):
        tenth = 11 - tenth
    return "in the highest tenth of coins" if tenth == 10 else "in the lowest tenth of coins" if tenth == 1 else f"higher than about {10 * (tenth - 1)}% of coins"


def reason(k, fact, tenth, down):
    """The fact, where it stands, and what followed in testing. Says so when the input means little alone."""
    rate = RULES["lagged_by_tenth"][k][tenth - 1]
    alone = rate >= 51 if down else rate <= 49
    return f"{fact}, {place(k, tenth)}. " + (f"Coins at this level lagged {rate:.0f}% of the time in testing." if alone
        else f"Alone this says little ({rate:.0f}% lagged). The model counts it because of the other inputs.")


def positioning(names, day):
    """Yesterday's futures positioning, or None while Binance has published too little of it."""
    with ThreadPoolExecutor(16) as pool:
        f = pd.DataFrame(list(pool.map(lambda n: flows.row((day.tz_localize(None), n), book=False), names)))
    if "oi_value" not in f or f.oi_value.notna().mean() < .95:
        return None
    return f


def call(d, f, day, now, model):
    bar = day + pd.Timedelta(hours=20)
    start = bar + daily.ENTRY * e.BAR
    if now >= start:
        raise SystemExit("Too late: the outcome window has opened. No call for this day.")
    f = f.reindex(columns=["day", "contract", "oi_value"] + FLOW[1:] + ["bid1", "ask1", "bid5", "ask5"])     # the model does not use depth
    columns = model.feature_name()
    ranks = features(d, f)
    x = pd.DataFrame({k: ranks[k].loc[bar] for k in columns})
    x = x[ranks["size"].loc[bar].notna()]
    if len(x) < e.MIN_COINS:
        raise SystemExit(f"Only {len(x)} coins qualify. Refusing to publish.")
    # One share of the score per input, plus a constant. They add up to the score exactly.
    share = pd.DataFrame(model.predict(x, pred_contrib=True), x.index, columns + ["base"])
    score = share.sum(axis=1).sort_values()
    fifth = np.ceil(score.rank(pct=True) * 5).astype(int)
    told = facts(d, f, bar)
    def reasons(n, down):
        order = sorted((k for k in columns if k not in MARKET and (share[k][n] < -.0005 if down else share[k][n] > .0005) and not np.isnan(x[k][n])), key=lambda k: -abs(share[k][n]))
        return [reason(k, told[n][k], int(min(10, max(1, np.ceil((x[k][n] + .5) * 10 - 1e-9)))), down) for k in order[:4]]
    coins = [{"contract": n, "symbol": daily.re.sub(r"^(1000000|1000|1M)(?=[A-Z])", "", n[:-4]), "fifth": int(fifth[n]),
              "lag": RULES["lag_probability"][fifth[n] - 1], "score": round(float(score[n]), 5), "price": float(d["close"][n].loc[bar]),
              "down": reasons(n, True), "up": reasons(n, False),
              "part": [round(100 * float(share[k][n]), 3) for k in columns]} for n in score.index]
    return {"date": start.strftime("%Y-%m-%d"), "made_at": now.isoformat(timespec="seconds"), "from": start.isoformat(), "to": (start + 6 * e.BAR).isoformat(),
            "labels": [LABELS[k] for k in columns], "base": round(100 * float(share.base.iloc[0]), 3), "coins": coins}


def main(store, cache, now=None):
    store, now = Path(store), now or pd.Timestamp.now(tz="UTC")
    day = now.normalize() - pd.Timedelta(days=1)
    path = store / "calls2" / f"{now:%Y-%m-%d}.json"
    if path.exists():
        return print("Today's second call is already saved.")
    candles = Path(cache) / "candles.parquet"
    d = daily.wide(pd.read_parquet(candles)) if candles.exists() else None
    if d is None or d["close"].index[-1] != day + pd.Timedelta(hours=20):
        return print("Yesterday's candles are not ready.")
    read = lambda name: json.loads((store / name).read_text()) if (store / name).exists() else []
    scores = read("scores2.json")
    done = {s["date"] for s in scores}
    for old in sorted((store / "calls2").glob("*.json")):
        result = None if old.stem in done else daily.mark(d, json.loads(old.read_text()))
        if result:
            scores.append(result)
    daily.save(store / "scores2.json", scores)
    ok = e.eligible(d).iloc[-1]
    f = positioning(list(ok.index[ok]), day)
    if f is None:
        return print("Binance has not finished publishing yesterday's positioning.")
    made = call(d, f, day, now, lgb.Booster(model_file=str(daily.HERE / "engine2.txt")))
    daily.save(path, made)
    # Compare the two engines only on days that both have marked.
    first = [s for s in read("scores.json") if s["date"] in {x["date"] for x in scores}]
    daily.save(store / "engine2.json", {**made, "tested": RULES["tested"], "scorecard": daily.scorecard(scores), "first_engine": daily.scorecard(first)})
    print("Saved second call", path.name, len(made["coins"]), "coins;", len(scores), "days marked")


if __name__ == "__main__":
    main(*sys.argv[1:])

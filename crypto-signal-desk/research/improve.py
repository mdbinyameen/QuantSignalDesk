"""Direction with more data and techniques, and a 90% price range. Planned in PLAN_V6.md.

  improve.py direction    improve.py range
"""
import json, sys

import numpy as np
import pandas as pd
from sklearn.ensemble import ExtraTreesClassifier
from sklearn.neural_network import MLPClassifier
from sklearn.pipeline import make_pipeline
from sklearn.preprocessing import StandardScaler

import direction as t
import engine as e

COINS = [c + "USDT" for c in "BTC ETH SOL XRP BNB DOGE ADA AVAX LINK LTC DOT TRX BCH NEAR SUI TAO HYPE PUMP UNI AAVE".split()]
EXTRA, NEED = e.DATA / "extra", 2.8
FRED = {"VIXCLS": 1, "SP500": 1, "NASDAQCOM": 1, "DGS10": 1, "DGS2": 1, "DTWEXBGS": 8}      # days until published
TOP = .9


def daily(s, days, late=0):
    """Last value published by each day's close. `late` is the publishing delay in days."""
    s = s[~s.index.duplicated()].sort_index()
    s.index = s.index + pd.Timedelta(days=late)
    return s.reindex(days, method="ffill", limit=10)


def shared():
    """Market-wide inputs by UTC day."""
    days = pd.date_range("2020-10-01", "2026-12-15", freq="D", tz="UTC")
    out = {}
    m = {}
    for k, late in FRED.items():
        s = pd.read_csv(EXTRA / f"fred_{k}.csv", na_values=".")
        m[k] = daily(pd.Series(s.iloc[:, 1].to_numpy(float), pd.to_datetime(s.iloc[:, 0], utc=True)).dropna(), days, late)
    for k in ("SP500", "NASDAQCOM", "DTWEXBGS"):
        for n in (1, 7, 30):
            out[f"{k}_{n}d"] = np.log(m[k]).diff(n)
    out.update(vix=m["VIXCLS"], vix_7d=m["VIXCLS"].diff(7), bond_7d=m["DGS10"].diff(7), curve=m["DGS10"] - m["DGS2"])
    mood = pd.DataFrame(json.loads((EXTRA / "fng.json").read_text())["data"])
    mood = daily(pd.Series(mood.value.to_numpy(float), pd.to_datetime(mood.timestamp.astype(int), unit="s", utc=True)), days)
    out.update(mood=mood, mood_7d=mood.diff(7))
    for c in ("BTC", "ETH"):
        v = pd.read_parquet(EXTRA / f"dvol_{c}.parquet")
        v = daily(pd.Series(v.close.to_numpy(float), pd.to_datetime(v.time, unit="ms", utc=True)), days)
        out.update({f"dvol_{c}": v, f"dvol_{c}_7d": np.log(v).diff(7)})
        q = pd.read_parquet(EXTRA / f"chain_{c}.parquet")
        q.index = pd.to_datetime(q.time, utc=True).dt.floor("D")
        q = {k: daily(q[k].astype(float).dropna(), days, 1) for k in ("CapMVRVCur", "AdrActCnt", "TxCnt", "FlowInExUSD", "FlowOutExUSD")}
        week = {k: x.rolling(7).mean() for k, x in q.items()}
        out.update({f"mvrv_{c}": q["CapMVRVCur"], f"addresses_{c}": np.log(week["AdrActCnt"] / q["AdrActCnt"].rolling(60).mean()), f"transfers_{c}": np.log(week["TxCnt"] / q["TxCnt"].rolling(60).mean()),
                    f"exchange_flow_{c}": (week["FlowInExUSD"] - week["FlowOutExUSD"]) / (week["FlowInExUSD"] + week["FlowOutExUSD"])})
    return pd.DataFrame(out)


def own(d):
    """Premium over the index and spot-market buying, by coin."""
    out = {k: {} for k in ("premium_1d", "premium_7d", "spot_buyers", "spot_share")}
    for c in COINS:
        p, s = (pd.read_parquet(EXTRA / f"{k}_{c[:-4]}.parquet").set_index("open_time") for k in ("premium", "spot"))
        p.index, s.index = (pd.to_datetime(x.index, unit="ms", utc=True) for x in (p, s))
        p, s = p.reindex(d["close"].index), s.reindex(d["close"].index)
        out["premium_1d"][c], out["premium_7d"][c] = 100 * p.close.rolling(6).mean(), 100 * p.close.rolling(42).mean()
        out["spot_buyers"][c] = s.taker_quote.rolling(6).sum() / s.quote_volume.rolling(6).sum() - .5
        out["spot_share"][c] = np.log(s.quote_volume.rolling(42).sum() / d["quote_volume"][c].rolling(42).sum())
    return {k: pd.DataFrame(v) for k, v in out.items()}


def trees():
    return ExtraTreesClassifier(300, min_samples_leaf=100, max_features=.4, random_state=7, n_jobs=6)


def net():
    return make_pipeline(StandardScaler(), MLPClassifier((32, 16), alpha=1, early_stopping=True, random_state=7))


def confident(p, ret):
    """The tenth of rows furthest from 50%."""
    far = (p - .5).abs()
    top = far >= far.quantile(.9)
    return {"rows": int(top.sum()), "days": int(p[top].index.get_level_values(0).nunique()), "right_pct": round(100 * float(((p > .5) == (ret > 0))[top].mean()), 1), "always_fall_pct": round(100 * float((ret[top] <= 0).mean()), 1)}


def direction():
    d = {k: v[COINS] for k, v in e.load().items()}
    flows = pd.concat([pd.read_parquet(p) for p in sorted((e.DATA / "flows").glob("*.parquet"))])
    x = t.table(d, flows[flows.contract.isin(COINS)])
    days = x.index.get_level_values(0)
    for k, v in own(d).items():
        x[k] = v.stack(future_stack=True).reindex(x.index)
    s = shared()
    x = pd.concat([x, s.reindex(days.floor("D")).set_axis(x.index)], axis=1)
    x = x[days >= "2021-04-10"].replace([np.inf, -np.inf], np.nan)
    print("rows", len(x), "inputs", x.shape[1], "missing", x.isna().mean()[lambda q: q > .02].round(2).to_dict(), flush=True)
    x, report = x.fillna(0), {}
    for name, hold in t.HOLDS.items():
        ret, paid = (q.stack(future_stack=True).reindex(x.index) for q in t.outcome(d, hold))
        good = ret.notna().to_numpy()
        a, r, c = x[good], ret[good], paid[good]
        up, chances = (r > 0).astype(int).to_numpy(), {}
        for kind, make in (("logistic", t.line), ("lightgbm", t.tree), ("extra_trees", trees), ("neural_net", net)):
            chances[kind], base = t.walk(a, up, hold, make)
        chances["average"] = sum(chances.values()) / 4
        for kind, p in chances.items():
            q = t.score(p, base, r, c, hold)
            q["passes"] = bool(q["passes"] and q["gain_t"] > NEED)
            q["most_confident_tenth"] = confident(p.dropna(), r[p.notna()])
            report[f"{kind}_{name}"] = q
            print(kind, name, {k: q[k] for k in ("right_pct", "always_fall_right_pct", "gain_t", "net_pct_per_trade", "net_t", "most_confident_tenth", "passes")}, flush=True)
    (e.OUT / "direction_more.json").write_text(json.dumps(report, indent=1))


def moves(d):
    """Daily log range as volatility, and the furthest move from the open over each hold, by UTC day of the start."""
    day = d["close"].index.floor("D")
    full = d["close"].groupby(day).count() == 6
    o, h, l = d["open"].groupby(day).first().where(full), d["high"].groupby(day).max().where(full), d["low"].groupby(day).min().where(full)
    far = {}
    for n in (1, 7):
        top, low = h.rolling(n).max().shift(1 - n), l.rolling(n).min().shift(1 - n)
        far[n] = np.maximum(np.log(top / o), np.log(o / low))
    c = np.log(d["close"].groupby(day).last().where(full))
    return np.log(h / l) ** 2 / (4 * np.log(2)), c.diff(), far


def estimates(var, ret):
    """Volatility known when the day starts."""
    v = {"range_1d": var, "range_7d": var.rolling(7).mean(), "range_30d": var.rolling(30).mean()}
    return {k: np.sqrt(x).shift(1) for k, x in {"month": ret.rolling(30).var(), "weighted": var.ewm(alpha=.06, min_periods=30).mean(), **v}.items()}


def ranges(d):
    var, ret, far = moves(d)
    est = estimates(var, ret)
    out, rules = {}, {}
    for n, target in far.items():
        x = pd.concat({**{k: np.log(v).stack(future_stack=True) for k, v in est.items()}, "y": np.log(target).stack(future_stack=True)}, axis=1).replace([np.inf, -np.inf], np.nan).dropna()
        days = x.index.get_level_values(0)
        width = {k: pd.Series(np.nan, x.index) for k in ("month", "weighted", "mixed")}
        starts = pd.date_range(t.FIRST_TEST, days.max() + pd.Timedelta(days=92), freq="QS")
        for start, stop in zip(starts, starts[1:]):
            train, test = days + pd.Timedelta(days=n) <= start, (days >= start) & (days < stop)
            parts = ["range_1d", "range_7d", "range_30d"]
            one = lambda q: np.c_[np.ones(len(q)), q[parts].to_numpy()]
            w = np.linalg.lstsq(one(x[train]), x.y[train].to_numpy(), rcond=None)[0]
            for k in width:
                fit = (lambda q: one(q) @ w) if k == "mixed" else (lambda q, k=k: q[k].to_numpy())
                extra = np.quantile(x.y[train].to_numpy() - fit(x[train]), TOP)
                width[k][test] = fit(x[test]) + extra
                rules[f"{k}_{n}d"] = {"multiplier": float(np.exp(extra)), **({"weights": w.tolist()} if k == "mixed" else {})}
        for k, q in width.items():
            q = q.dropna()
            inside = (x.y.reindex(q.index) <= q).astype(float)
            by = lambda g: {str(a): round(100 * float(b), 1) for a, b in inside.groupby(g).mean().items()}
            year, coin = by(q.index.get_level_values(0).year), by(q.index.get_level_values(1))
            total = 100 * inside.mean()
            ok = 88 <= total <= 92 and all(86 <= v <= 94 for v in year.values()) and all(85 <= coin[c] <= 95 for c in t.OURS)
            out[f"{k}_{n}d"] = {"cases": len(q), "inside_pct": round(float(total), 1), "average_range_pct": round(100 * float(np.expm1(np.exp(q)).mean()), 2), "by_year": year, "your_coins": {c: coin[c] for c in t.OURS}, "passes": bool(ok)}
    return out, rules


if __name__ == "__main__":
    if sys.argv[1:] == ["direction"]:
        direction()
    else:
        out, rules = ranges({k: v[COINS] for k, v in e.load().items()})
        (e.OUT / "ranges.json").write_text(json.dumps({"results": out, "rules": rules}, indent=1))
        for k, v in out.items():
            print(k, json.dumps(v))
        print(json.dumps(rules))

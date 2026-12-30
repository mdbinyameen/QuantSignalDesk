"""Can we predict whether a coin rises? Planned in PLAN_V5.md."""
import json, sys

import lightgbm as lgb
import numpy as np
import pandas as pd
from sklearn.linear_model import LogisticRegression
from sklearn.pipeline import make_pipeline
from sklearn.preprocessing import StandardScaler

import engine as e

LATE, HOLDS = 4, {"1d": 6, "7d": 42}
FIRST_TEST, YEARS = pd.Timestamp("2024-01-01", tz="UTC"), (2024, 2025, 2026)
FLOW = ["oi_change", "top_ratio", "crowd_ratio", "crowd_change", "taker_ratio"]
OURS = ["BTCUSDT", "ETHUSDT", "SOLUSDT", "TAOUSDT", "HYPEUSDT", "PUMPUSDT"]


def tree():
    return lgb.LGBMClassifier(learning_rate=.03, num_leaves=15, min_child_samples=2000, subsample=.7, subsample_freq=1, colsample_bytree=.7,
                              reg_lambda=10, n_estimators=150, random_state=7, n_jobs=6, verbose=-1, deterministic=True, force_row_wise=True)


def line():
    return make_pipeline(StandardScaler(), LogisticRegression(C=.01, max_iter=300))


def features(d, flows):
    at = d["close"].index.hour == 20
    ok, c = e.eligible(d), np.log(d["close"])
    vol = c.diff().rolling(30 * e.DAY, min_periods=20 * e.DAY).std()
    raw, f = e.raw_signals(d), {}
    for n in (1, 3, 7, 30, 90):
        f[f"return_{n}d"] = c.diff(n * e.DAY) / (vol * np.sqrt(n * e.DAY))
    f.update(volatility=np.log(vol), near_high=raw["near_90d_high"], average_200d=c - np.log(d["close"].rolling(200 * e.DAY, min_periods=150 * e.DAY).mean()),
             volume=raw["volume_surge"], funding=raw["funding_3d"], buyers=raw["taker_buying"])
    f = {k: x[at].where(ok[at]) for k, x in f.items()}
    market = c.diff().where(ok).mean(axis=1)
    btc = c["BTCUSDT"]
    state = {"btc_7d": btc.diff(7 * e.DAY), "market_7d": market.rolling(7 * e.DAY).sum(), "market_vol": market.rolling(30 * e.DAY).std()}
    for k, s in state.items():
        f[k] = pd.DataFrame(np.repeat(s[at].to_numpy()[:, None], ok.shape[1], 1), ok.index[at], ok.columns).where(ok[at])
    g = flows.copy()
    g["day"] = pd.to_datetime(g.day).dt.tz_localize("UTC") + pd.Timedelta(hours=20)
    g = g.set_index(["day", "contract"])
    for k in FLOW:
        f[k] = g[k].unstack().reindex(index=ok.index[at], columns=ok.columns).where(ok[at])
    return f, ok[at]


def outcome(d, hold):
    """Return from the 16:00 UTC open, and funding paid by a long. A delisted coin exits at its last price."""
    price = d["close"].ffill().shift(-hold - LATE) / d["open"].shift(-1 - LATE) - 1
    price.iloc[-(hold + LATE + 1):] = np.nan
    return price, d["funding"].fillna(0).rolling(hold - 1).sum().shift(-hold - LATE).where(price.notna())


def walk(x, up, hold, make):
    """Chance of a rise, and the baseline, for each test row."""
    days = x.index.get_level_values(0)
    out, base = np.full(len(x), np.nan), np.full(len(x), np.nan)
    known = days + pd.Timedelta(hours=20 + 4 * hold)
    starts = pd.date_range(FIRST_TEST, days.max() + pd.Timedelta(days=92), freq="QS")
    for start, stop in zip(starts, starts[1:]):
        train, test = known <= start, (days + pd.Timedelta(hours=4) >= start) & (days + pd.Timedelta(hours=4) < stop)
        if test.any():
            out[test] = make().fit(x[train], up[train]).predict_proba(x[test])[:, 1]
            base[test] = up[train].mean()
    return pd.Series(out, x.index), pd.Series(base, x.index)


def score(p, base, ret, paid, hold):
    s = pd.DataFrame({"p": p, "base": base, "ret": ret, "paid": paid}).dropna()
    up, day = (s.ret > 0).astype(float), s.index.get_level_values(0)
    gain = ((s.base - up) ** 2 - (s.p - up) ** 2).groupby(day).mean()
    side = np.sign(s.p - .5)
    net = side * (s.ret - s.paid) - 2 * e.COSTS["perp"]
    right = (side > 0) == (up > 0)
    sure = (s.p - .5).abs() >= .1
    by_year = {str(y): float(v.mean()) for y, v in gain.groupby(gain.index.year)}
    stat = e.summary(gain)
    ours = s.index.get_level_values(1).isin(OURS)
    pct = lambda q: None if not len(q) else round(100 * float(q.groupby(q.index.get_level_values(0)).mean().mean()), 1)
    return {"rows": len(s), "rose_pct": pct(up), "right_pct": pct(right.astype(float)), "always_fall_right_pct": round(100 - pct(up), 1), "sure_rows": int(sure.sum()), "sure_right_pct": pct(right[sure].astype(float)),
            "your_coins_right_pct": pct(right[ours].astype(float)), "your_coins_rose_pct": pct(up[ours]),
            "brier": round(float(((s.p - up) ** 2).mean()), 4), "baseline_brier": round(float(((s.base - up) ** 2).mean()), 4), "gain_t": stat["t"], "gain_by_year": by_year,
            "net_pct_per_trade": round(100 * float(net.groupby(day).mean().mean()), 3), "net_t": e.summary(net.groupby(day).mean())["t"],
            "passes": bool(stat["t"] > 2.5 and all(by_year.get(str(y), -1) > 0 for y in YEARS))}


def table(d, flows):
    f, ok = features(d, flows)
    x = pd.concat({k: v.stack(future_stack=True) for k, v in f.items()}, axis=1).replace([np.inf, -np.inf], np.nan)
    keep = ok.stack(future_stack=True).reindex(x.index) & (x.index.get_level_values(0) >= "2021-01-01")
    return x[keep.to_numpy()].fillna({k: 1. if "ratio" in k else 0. for k in x}).clip(-50, 50)


def main():
    d = e.load()
    flows = pd.concat([pd.read_parquet(p) for p in sorted((e.DATA / "flows").glob("*.parquet"))])
    x, report = table(d, flows), {}
    order = np.random.default_rng(5)
    for name, hold in HOLDS.items():
        ret, paid = (q.stack(future_stack=True).reindex(x.index) for q in outcome(d, hold))
        good = ret.notna().to_numpy()
        a, r, c = x[good], ret[good], paid[good]
        for kind, make in (("logistic", line), ("lightgbm", tree)):
            report[f"{kind}_{name}"] = score(*walk(a, (r > 0).astype(int).to_numpy(), hold, make), r, c, hold)
            print(kind, name, json.dumps(report[f"{kind}_{name}"]), flush=True)
        # Control: give every day the outcome of another day, keeping coins together.
        days = a.index.get_level_values(0)
        blocks = days.unique()
        swap = dict(zip(blocks, order.permutation(blocks)))
        fake = r.reindex(pd.MultiIndex.from_arrays([days.map(swap), a.index.get_level_values(1)]))
        fake.index = a.index
        k = fake.notna().to_numpy()
        report["control_" + name] = score(*walk(a[k], (fake[k] > 0).astype(int).to_numpy(), hold, tree), fake[k], c[k], hold)
        print("control", name, json.dumps(report["control_" + name]), flush=True)
    (e.OUT / "direction.json").write_text(json.dumps(report, indent=1))


if __name__ == "__main__":
    main()

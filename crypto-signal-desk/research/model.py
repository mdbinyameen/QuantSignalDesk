"""Walk-forward comparison of the frozen 24h rule (V1) with LightGBM on richer data. The plan was written first: PLAN_V2.md.

Features are known at 00:00 UTC. Entry is the 16:00 UTC open and exit 24 hours later, as for the live daily call.
Models use one fixed setting. Nothing here is tuned on test results.
"""
import json, sys

import lightgbm as lgb
import numpy as np
import pandas as pd

import engine as e

LATE, HOLD = 4, 6           # bars between signal and entry, and bars held
FIRST_TEST = pd.Timestamp("2024-01-01", tz="UTC")
FLOW = ["oi_turnover", "oi_change", "top_ratio", "crowd_ratio", "crowd_change", "taker_ratio"]
BOOK = ["balance1", "balance5", "depth_turnover", "depth_shape"]
SETTINGS = dict(objective="regression", learning_rate=.03, num_leaves=15, min_child_samples=500, subsample=.7, subsample_freq=1,
                colsample_bytree=.7, reg_lambda=10, n_estimators=300, random_state=7, n_jobs=8, verbose=-1, deterministic=True, force_row_wise=True)


def outcome(d):
    """Price return and funding of a long entered LATE bars after the next open. A delisted coin exits at its last price."""
    price = d["close"].ffill().shift(-HOLD - LATE) / d["open"].shift(-1 - LATE) - 1
    price.iloc[-(HOLD + LATE + 1):] = np.nan
    paid = d["funding"].fillna(0)
    # Payments stamped at bars entry+1 .. entry+HOLD-1 fall while the position is open.
    held = paid.rolling(HOLD - 1).sum().shift(-HOLD - LATE)
    return price, held.where(price.notna())


def features(d, flows):
    """Percentile ranks among eligible coins at each midnight, one row per day and coin."""
    midnight = d["close"].index.hour == 20
    base = {k: x[midnight] for k, x in e.signals(d).items()}
    ok = e.eligible(d)[midnight]
    turnover = (d["quote_volume"].rolling(30 * e.DAY, min_periods=30 * e.DAY).sum() / 30)[midnight]
    rank = lambda x: (x.where(ok).rank(axis=1, pct=True) - .5)
    base["size"] = rank(turnover)
    f = flows.copy()
    f["day"] = pd.to_datetime(f.day).dt.tz_localize("UTC") + pd.Timedelta(hours=20)
    f = f.set_index(["day", "contract"])
    wide = {c: f[c].unstack().reindex(index=ok.index, columns=ok.columns) for c in f.columns if c != "depth_time"}
    near, far = wide["bid1"] + wide["ask1"], wide["bid5"] + wide["ask5"]
    extra = {"oi_turnover": wide["oi_value"] / turnover, **{k: wide[k] for k in FLOW[1:]},
             "balance1": (wide["bid1"] - wide["ask1"]) / near, "balance5": (wide["bid5"] - wide["ask5"]) / far,
             "depth_turnover": near / turnover, "depth_shape": near / far}
    base.update({k: rank(x.replace([np.inf, -np.inf], np.nan)) for k, x in extra.items()})
    # The market's state is the same for every coin that day. It lets the trees weigh the ranks differently.
    c = np.log(d["close"])
    market = c.diff(e.DAY).where(e.eligible(d)).mean(axis=1)
    state = {"market_7d": market.rolling(7 * e.DAY).mean()[midnight], "market_vol": market.rolling(30 * e.DAY).std()[midnight]}
    for k, s in state.items():
        base[k] = pd.DataFrame(np.repeat(s.to_numpy()[:, None], ok.shape[1], 1), ok.index, ok.columns).where(ok)
    return {k: x for k, x in base.items()}


def walk(x, y, days, columns):
    """Predict each quarter from days whose outcome was known before it began."""
    out = pd.Series(np.nan, index=x.index)
    importance = pd.Series(0.0, index=columns)
    starts = pd.date_range(FIRST_TEST, days.max() + pd.Timedelta(days=92), freq="QS")
    for start, stop in zip(starts, starts[1:]):
        # A row stamped 20:00 on day D is decided at midnight and closes 40 hours later.
        train = (days + pd.Timedelta(hours=4 + 40) <= start) & y.notna()
        test = (days + pd.Timedelta(hours=4) >= start) & (days + pd.Timedelta(hours=4) < stop)
        if test.any():
            m = lgb.LGBMRegressor(**SETTINGS).fit(x.loc[train, columns], y[train])
            out[test] = m.predict(x.loc[test, columns])
            importance += m.booster_.feature_importance("gain")
    return out, (importance / importance.sum()).sort_values(ascending=False)


def score(rank, price, paid):
    """IC per day, share of the bottom fifth that lagged, and the long-short return after costs."""
    rank, both = rank.where(price.notna()), price.where(rank.notna())
    ic = e.ics(rank, both)
    fifth = np.ceil(rank.rank(axis=1, pct=True) * 5)
    lag = both.lt(both.median(axis=1), axis=0).where(both.notna()).astype(float)
    top, bottom = both.where(fifth == 5).mean(axis=1), both.where(fifth == 1).mean(axis=1)
    carry = paid.where(fifth == 5).mean(axis=1) - paid.where(fifth == 1).mean(axis=1)
    weight = [(fifth == k).astype(float).div((fifth == k).sum(axis=1), axis=0).fillna(0) for k in (1, 5)]
    turn = sum(w.diff().abs().sum(axis=1) for w in weight)
    return ic, lag.where(fifth == 1).mean(axis=1), top - bottom, top - bottom - carry - e.COSTS["perp"] * turn


def main():
    flows = pd.concat([pd.read_parquet(p) for p in sorted((e.DATA / "flows").glob("*.parquet"))])
    d = e.load()
    f, (price, paid) = features(d, flows), outcome(d)
    midnight = f["size"].index
    price, paid = price.reindex(midnight).where(f["size"].notna()), paid.reindex(midnight)
    x = pd.concat({k: v.stack(future_stack=True) for k, v in f.items()}, axis=1)
    x = x[x["size"].notna() & (x.index.get_level_values(0) >= "2023-01-01")]
    days = pd.Series(x.index.get_level_values(0), index=x.index)
    y = (price.rank(axis=1, pct=True) - .5).stack(future_stack=True).reindex(x.index)
    simple = [k for k in f if k not in FLOW + BOOK]
    sets = {"M1_prices": simple, "M2_positioning": simple + FLOW, "M3_order_book": simple + FLOW + BOOK}
    weights = json.loads((e.OUT / "frozen.json").read_text())["rules"]["24h"]
    ranks, report = {"V1_frozen": e.blend({k: f[k] for k in weights}, weights)}, {"rows": len(x), "coverage": x[FLOW + BOOK].notna().mean().round(3).to_dict(), "models": {}}
    for name, columns in sets.items():
        p, importance = walk(x, y, days, columns)
        ranks[name] = p.unstack().reindex(index=midnight, columns=price.columns)
        report["models"][name] = {"importance": importance.round(3).to_dict()}
    window = midnight + pd.Timedelta(hours=4) >= FIRST_TEST
    daily = {}
    for name, r in ranks.items():
        ic, lag, gross, net = (s[window] for s in score(r, price, paid))
        daily[name] = ic
        report["models"].setdefault(name, {}).update(
            ic=e.summary(ic), ic_by_year={str(k): float(v.mean()) for k, v in ic.dropna().groupby(ic.dropna().index.year)},
            bottom_fifth_lagged_pct=float(100 * lag.mean()), gross_pct=e.summary(100 * gross), net_pct=e.summary(100 * net))
    for name in sets:
        gap = (daily[name] - daily["V1_frozen"]).dropna()
        report["models"][name]["gain_over_v1"] = {**e.summary(gap), "by_year": {str(k): float(v.mean()) for k, v in gap.groupby(gap.index.year)}}
    for a, b in (("M2_positioning", "M1_prices"), ("M3_order_book", "M2_positioning")):
        report["models"][a]["gain_over_" + b] = e.summary((daily[a] - daily[b]).dropna())
    best = max(sets, key=lambda k: report["models"][k]["ic"]["mean"])
    gain = report["models"][best]["gain_over_v1"]
    report["best"], report["replace_v1"] = best, bool(gain["t"] > 2.4 and min(gain["by_year"].values()) > 0)
    (e.OUT / "model_v2.json").write_text(json.dumps(report, indent=1))
    print(json.dumps(report, indent=1))


if __name__ == "__main__":
    main()

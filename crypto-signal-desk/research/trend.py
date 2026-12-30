"""Long-or-cash trend rule from published settings, tested on our own data. The plan was written first: PLAN_TREND.md."""
import json

import numpy as np
import pandas as pd

import engine as e

LOOKBACKS = (5, 10, 20, 30, 60, 90, 150, 250, 360)
TARGET, COINS = .25, 20


def held(close, n):
    """1 while a breakout position is open. Enter on an n-day high close, leave below a stop that only rises."""
    c = close.to_numpy()
    high, low = close.rolling(n).max().to_numpy(), close.rolling(n).min().to_numpy()
    out, stop, on = np.zeros(len(c)), 0.0, False
    for i in range(len(c)):
        if np.isnan(c[i]) or np.isnan(high[i]):
            on = False
            continue
        middle = (high[i] + low[i]) / 2
        if on:
            stop = max(stop, middle)
            on = c[i] >= stop
        elif c[i] >= high[i]:
            on, stop = True, middle
        out[i] = on
    return pd.Series(out, close.index)


def exposure(close):
    trend = sum(held(close, n) for n in LOOKBACKS) / len(LOOKBACKS)
    vol = close.pct_change(fill_method=None).rolling(90, min_periods=60).std() * np.sqrt(365)
    return (trend * (TARGET / vol).clip(upper=1)).fillna(0)


def stats(r):
    curve = (1 + r).cumprod()
    peak = curve.cummax().clip(lower=1)
    return {"yearly_pct": round(100 * float(curve.iloc[-1] ** (365 / len(r)) - 1), 1), "volatility_pct": round(100 * float(r.std() * 365 ** .5), 1),
            "sharpe": round(float(r.mean() / r.std() * 365 ** .5), 2), "worst_fall_pct": round(100 * float((1 - curve / peak).max()), 1)}


def run(weight, ret, cost):
    # The weight decided at close t is in place from close t+1, so it earns the return of day t+2.
    w = weight.shift(2).fillna(0)
    return (w * ret.fillna(0)).sum(axis=1) - cost * w.diff().abs().sum(axis=1)


def main():
    d = e.load()
    midnight = d["close"].index.hour == 20
    close, ok = d["close"][midnight], e.eligible(d)[midnight]
    volume = (d["quote_volume"].rolling(30 * e.DAY, min_periods=30 * e.DAY).sum() / 30)[midnight]
    ret = close.pct_change(fill_method=None)
    top = (volume.where(ok).rank(axis=1, ascending=False) <= COINS).astype(float)
    used = top.columns[top.any()]
    exposures = pd.DataFrame({c: exposure(close[c]) for c in used}).reindex(columns=close.columns).fillna(0)
    share = top.div(top.sum(axis=1).clip(lower=1), axis=0)
    btc = pd.DataFrame(0.0, close.index, close.columns); btc["BTCUSDT"] = 1.0
    portfolios = {"btc": btc, "top20": share}
    first = close["BTCUSDT"].index[360]
    windows = {"before_july_2024": (first, e.SPLIT), "july_2024_on": (e.SPLIT, None), "after_paper_may_2025_on": (pd.Timestamp("2025-05-01", tz="UTC"), None)}
    out = {}
    for name, w in portfolios.items():
        series = {"hold": run(w, ret, .0043), "trend_15bp": run(w * exposures, ret, .0015), "trend_43bp": run(w * exposures, ret, .0043)}
        # A fairer benchmark: hold with the trend rule's own average exposure, so less risk alone earns no credit.
        for k, (a, b) in windows.items():
            cut = {n: r.loc[a:b] for n, r in series.items()}
            mean = float((w * exposures).sum(axis=1).loc[a:b].mean())
            cut["hold_same_average_size"] = run(w * mean, ret, .0043).loc[a:b]
            out[f"{name}/{k}"] = {"days": len(cut["hold"]), "average_invested_pct": round(100 * mean, 1), **{n: stats(r) for n, r in cut.items()}}
    now = exposures["BTCUSDT"]
    out["btc_invested_pct_recent"] = {str(k.date()): round(100 * v) for k, v in now.iloc[-150::15].items()}
    (e.OUT / "trend.json").write_text(json.dumps(out, indent=1))
    for k, v in out.items():
        print(k, json.dumps(v))


if __name__ == "__main__":
    # A planted path: rises, then collapses. The rule must be in for the rise, out after the fall, and never see tomorrow.
    p = pd.Series(np.r_[np.linspace(100, 200, 100), np.linspace(198, 80, 60)], pd.date_range("2020-01-01", periods=160))
    h = held(p, 20)
    assert h.iloc[25:100].all() and not h.iloc[115:].any() and h.iloc[:120].equals(held(p.iloc[:120], 20))
    one = run(pd.DataFrame({"x": [1.0, 0, 0, 0, 0]}), pd.DataFrame({"x": [.1, .2, .3, .4, .5]}), 0)
    assert one.tolist() == [0, 0, .3, 0, 0]
    main()

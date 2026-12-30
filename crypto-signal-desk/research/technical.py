"""Classic technical indicators on four-hour candles, comparable across coins. Tested as planned in PLAN_V3.md.

  technical.py      Runs the planned comparison once.
"""
import json

import numpy as np
import pandas as pd

import engine as e

D = e.DAY


def raw(d):
    c, high, low, v = d["close"], d["high"], d["low"], d["quote_volume"]
    ret, before = np.log(c).diff(), c.shift(1)
    wilder = lambda x, n: x.ewm(alpha=1 / n, min_periods=n).mean()
    ema = lambda x, n: x.ewm(span=n, min_periods=n).mean()
    mean = lambda x, days: x.rolling(days * D, min_periods=days * D * 2 // 3).mean()
    std = lambda x, days: x.rolling(days * D, min_periods=days * D * 2 // 3).std()
    move = c.diff()
    rsi = lambda n: 100 * wilder(move.clip(lower=0), n) / (wilder(move.clip(lower=0), n) + wilder(-move.clip(upper=0), n))
    true = np.maximum(high - low, np.maximum((high - before).abs(), (low - before).abs()))
    up, down = high.diff(), -low.diff()
    atr = wilder(true, 14 * D)
    plus = 100 * wilder(up.where((up > down) & (up > 0), 0).where(c.notna()), 14 * D) / atr
    minus = 100 * wilder(down.where((down > up) & (down > 0), 0).where(c.notna()), 14 * D) / atr
    macd = ema(c, 12 * D) - ema(c, 26 * D)
    top, bottom = high.rolling(14 * D, min_periods=10 * D).max(), low.rolling(14 * D, min_periods=10 * D).min()
    market = ret.where(e.eligible(d)).mean(axis=1)
    # E[xy] - E[x]E[y] needs 30 days. Averaging already-centred returns would need 60, more than the live job has.
    beta = (mean(ret.mul(market, axis=0), 30) - mean(ret, 30).mul(mean(market, 30), axis=0)).div(std(market, 30) ** 2, axis=0)
    own = np.sqrt((std(ret, 30) ** 2).sub((beta ** 2).mul(std(market, 30) ** 2, axis=0)).clip(lower=0))
    return {"rsi_14_bars": rsi(14), "rsi_14_days": rsi(14 * D), "macd": (macd - macd.ewm(span=9 * D, min_periods=9 * D).mean()) / c,
            "above_20d": c / mean(c, 20) - 1, "above_50d": c / mean(c, 50) - 1, "bollinger": (c - mean(c, 20)) / (2 * std(c, 20)),
            "range_14d": (c - bottom) / (top - bottom), "atr": atr / c, "adx": wilder(100 * (plus - minus).abs() / (plus + minus), 14 * D),
            "direction": plus - minus, "skew_30d": ret.rolling(30 * D, min_periods=20 * D).skew(), "best_day_30d": np.log(c).diff(D).rolling(30 * D, min_periods=20 * D).max(),
            "beta": beta, "own_volatility": own, "illiquidity": mean(ret.abs() / v, 30),
            "up_volume": v.where(ret > 0, 0).where(c.notna()).rolling(14 * D, min_periods=10 * D).sum() / v.rolling(14 * D, min_periods=10 * D).sum()}


def ranks(d):
    ok = e.eligible(d)
    midnight = ok.index.hour == 20
    return {k: (x.replace([np.inf, -np.inf], np.nan).where(ok).rank(axis=1, pct=True) - .5)[midnight] for k, x in raw(d).items()}


def main():
    import model as m
    flows = pd.concat([pd.read_parquet(p) for p in sorted((e.DATA / "flows").glob("*.parquet"))])
    d = e.load()
    f, (price, paid) = m.features(d, flows), m.outcome(d)
    tech = ranks(d)
    simple = [k for k in f if k not in m.BOOK + ["funding_3d"]]
    f.update(tech)
    mid = f["size"].index
    price, paid = price.reindex(mid).where(f["size"].notna()), paid.reindex(mid)
    x = pd.concat({k: v.stack(future_stack=True) for k, v in f.items()}, axis=1)
    x = x[x["size"].notna() & (x.index.get_level_values(0) >= "2023-01-01")]
    days = pd.Series(x.index.get_level_values(0), index=x.index)
    y = (price.rank(axis=1, pct=True) - .5).stack(future_stack=True).reindex(x.index)
    window, ic, out = mid + pd.Timedelta(hours=4) >= m.FIRST_TEST, {}, {}
    for name, columns in {"without": simple, "with_technicals": simple + list(tech)}.items():
        p, importance = m.walk(x, y, days, columns)
        ic[name], lag, gross, net = (s[window] for s in m.score(p.unstack().reindex(index=mid, columns=price.columns), price, paid))
        out[name] = {"ic": e.summary(ic[name]), "bottom_fifth_lagged_pct": 100 * float(lag.mean()), "gross_pct": e.summary(100 * gross), "net_pct": e.summary(100 * net),
                     "importance": importance.round(3).head(14).to_dict()}
    gap = (ic["with_technicals"] - ic["without"]).dropna()
    # The first test day is stamped 31 December 2023 and belongs to 2024.
    year = {str(k): float(v.mean()) for k, v in gap.groupby((gap.index + pd.Timedelta(hours=4)).year)}
    out["gain"] = {**e.summary(gap), "by_year": year}
    out["coverage"] = x[list(tech)].notna().mean().round(3).to_dict()
    out["go_live"] = bool(out["gain"]["t"] > 2.4 and min(year.values()) > 0)
    (e.OUT / "technical.json").write_text(json.dumps(out, indent=1))
    print(json.dumps(out, indent=1))


if __name__ == "__main__":
    main()

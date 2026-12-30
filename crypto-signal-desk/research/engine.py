"""Cross-sectional signal research on Binance USDT perpetuals, delisted contracts included.

  engine.py research   Score every signal on in-sample data only, then freeze the rules in frozen.json.
  engine.py holdout    Score the frozen rules once on the untouched period. Refuses to run twice.

Timing: a signal uses bars closed by time t. Positions open at the next bar's open and close `hold` bars later.
"""
import hashlib, json, re, sys
from pathlib import Path

import numpy as np
import pandas as pd
from scipy import stats

HERE, DATA, OUT = Path(__file__).parent, Path(__file__).parents[1] / "catalog", Path(__file__).parents[1] / "results"
BAR = pd.Timedelta(hours=4)
DAY = 6
SPLIT = pd.Timestamp("2024-07-01", tz="UTC")
HORIZONS = {"4h": 1, "24h": 6, "72h": 18}
UNIVERSE, MIN_TURNOVER, MIN_COINS, QUANTILES = 100, 5e6, 30, 5
# One-way cost as a fraction of notional: taker fee plus slippage.
COSTS = {"perp": .0005 + .0005, "spot_38bp": .0038 + .0005, "spot_80bp": .0080 + .0005}
STABLE = {"USDC", "BUSD", "TUSD", "USDP", "FDUSD", "DAI", "USTC", "UST", "USDE", "USD1", "RLUSD", "PYUSD", "XUSD", "EUR", "GBP", "AUD", "PAXG", "XAUT"}


def load():
    """Return wide frames indexed by bar open time, one column per contract."""
    skip = set(json.loads((HERE / "not_coins.json").read_text()))
    columns = {k: {} for k in ("open", "close", "high", "low", "quote_volume", "taker_quote", "funding")}
    for path in sorted((DATA / "bars").glob("*.parquet")):
        name = path.stem
        live = re.sub(r"(SETTLED)+$", "", name)
        if live in skip or live[:-4] in STABLE:
            continue
        bars = pd.read_parquet(path)
        bars.index = pd.to_datetime(bars.open_time, unit="ms", utc=True)
        # Binance prints flat zero-volume bars after a contract stops trading.
        bars = bars[bars.quote_volume > 0]
        if len(bars) < 60 * DAY:
            continue
        for k in ("open", "close", "high", "low", "quote_volume", "taker_quote"):
            columns[k][name] = bars[k]
        funding = pd.read_parquet(DATA / "funding" / path.name)
        # A payment stamped 08:00:00.003 belongs to the bar that opens at 08:00.
        when = pd.to_datetime(funding.time, unit="ms", utc=True).dt.floor("4h")
        columns["funding"][name] = funding.rate.groupby(when.values).sum()
    index = pd.date_range(min(s.index[0] for s in columns["close"].values()), max(s.index[-1] for s in columns["close"].values()), freq=BAR)
    out = {}
    for k, series in columns.items():
        frame = pd.DataFrame(series)
        frame.index = pd.DatetimeIndex(frame.index)
        frame.index = frame.index.tz_localize("UTC") if frame.index.tz is None else frame.index
        out[k] = frame.reindex(index)
    return out


def eligible(d):
    """Liquid coins as known at each close. Coins that later died stay in while they traded."""
    turnover = d["quote_volume"].rolling(30 * DAY, min_periods=30 * DAY).sum() / 30
    age = d["close"].notna().cumsum()
    ok = d["close"].notna() & (age >= 60 * DAY) & (turnover >= MIN_TURNOVER)
    return ok & (turnover.where(ok).rank(axis=1, ascending=False) <= UNIVERSE)


def raw_signals(d):
    c, v = np.log(d["close"]), d["quote_volume"]
    ret = c.diff()
    vol = ret.rolling(30 * DAY, min_periods=20 * DAY).std()
    paid = d["funding"].where(d["funding"].notna() | d["close"].isna(), 0)
    return {
        "momentum_1d": c.diff(DAY), "momentum_7d": c.diff(7 * DAY), "momentum_30d": c.diff(30 * DAY),
        "reversal_4h": -ret,
        "volume_surge": np.log(v.rolling(DAY).mean() / v.rolling(30 * DAY, min_periods=30 * DAY).mean()),
        "funding_3d": paid.rolling(3 * DAY).sum(),
        "low_volatility": -vol,
        "near_90d_high": c - np.log(d["high"].rolling(90 * DAY, min_periods=60 * DAY).max()),
        "taker_buying": d["taker_quote"].rolling(DAY).sum() / v.rolling(DAY).sum() - .5,
    }


def signals(d):
    ok = eligible(d)
    enough = ok.sum(axis=1) >= MIN_COINS
    # Percentile rank among eligible coins at the same moment, centred on zero.
    return {k: (x.where(ok).rank(axis=1, pct=True) - .5).where(enough, axis=0) for k, x in raw_signals(d).items()}


def forward(d, hold):
    """Price return and funding paid by a long from the next open, held `hold` bars. A delisted coin exits at its last price."""
    enter = d["open"].shift(-1)
    last = d["close"].ffill()
    price = last.shift(-hold) / enter - 1
    paid = d["funding"].fillna(0).rolling(hold).sum().shift(-hold)
    # The payment at the entry bar's open is due before the position exists.
    paid = paid - d["funding"].fillna(0).shift(-1)
    price.iloc[-hold:] = np.nan
    return price, paid.where(price.notna())


def ics(score, future):
    """Spearman correlation across coins at each time."""
    both = score.notna() & future.notna()
    a, b = score.where(both).rank(axis=1), future.where(both).rank(axis=1)
    a, b = a.sub(a.mean(axis=1), axis=0), b.sub(b.mean(axis=1), axis=0)
    out = (a * b).sum(axis=1) / np.sqrt((a ** 2).sum(axis=1) * (b ** 2).sum(axis=1))
    return out.where(both.sum(axis=1) >= MIN_COINS)


def summary(x):
    x = x.dropna()
    if len(x) < 30 or x.std() == 0:
        return {"n": len(x), "mean": None, "ir": None, "t": None}
    # Newey-West t-statistic: neighbouring periods are not independent.
    e, lags = (x - x.mean()).to_numpy(), int(4 * (len(x) / 100) ** (2 / 9)) + 1
    var = e @ e / len(e) + 2 * sum((1 - l / (lags + 1)) * (e[l:] @ e[:-l]) / len(e) for l in range(1, lags + 1))
    return {"n": len(x), "mean": float(x.mean()), "ir": float(x.mean() / x.std()), "t": float(x.mean() / np.sqrt(var / len(x)))}


def buckets(score, price, paid, hold):
    """Equal-weight quantile portfolios on non-overlapping periods, with turnover-based costs."""
    q = np.ceil(score.rank(axis=1, pct=True) * QUANTILES)
    gross = pd.DataFrame({k: price.where(q == k).mean(axis=1) for k in range(1, QUANTILES + 1)})
    carry = {k: paid.where(q == k).mean(axis=1) for k in (1, QUANTILES)}
    weight = {k: (q == k).astype(float).div((q == k).sum(axis=1), axis=0).fillna(0) for k in (1, QUANTILES)}
    turn = {k: w.diff().abs().sum(axis=1) for k, w in weight.items()}
    keep = gross.notna().all(axis=1)
    top, bottom, market = gross[QUANTILES], gross[1], price.where(score.notna()).mean(axis=1)
    per_year = 365 * DAY / hold
    long_short = (top - bottom) - (carry[QUANTILES] - carry[1]) - COSTS["perp"] * (turn[1] + turn[QUANTILES])
    out = {"bucket_mean_pct": [float(100 * x) for x in gross[keep].mean()],
           "monotonicity": float(stats.spearmanr(range(QUANTILES), gross[keep].mean())[0]),
           "turnover_top": float(turn[QUANTILES][keep].mean()),
           "long_short_perp": line(long_short[keep], per_year)}
    for k in ("spot_38bp", "spot_80bp"):
        out["long_only_" + k] = line((top - COSTS[k] * turn[QUANTILES])[keep], per_year)
    out["market"] = line(market[keep], per_year)
    out["excess_38bp"] = line((top - COSTS["spot_38bp"] * turn[QUANTILES] - market)[keep], per_year)
    return out, long_short[keep], (top - COSTS["spot_38bp"] * turn[QUANTILES])[keep], market[keep]


def beats(price, group, field):
    """Share of the group's coin-periods that beat the median eligible coin over the same period, averaged over time."""
    edge = price.where(field).sub(price.where(field).median(axis=1), axis=0).where(group)
    count = edge.notna().sum(axis=1)
    share = ((edge > 0).sum(axis=1) / count)[count > 0]
    pooled = edge.stack().dropna()
    return {"coin_periods": int(len(pooled)), "beat_median_pct": float(100 * share.mean()), "t_vs_50": summary(share - .5)["t"],
            "median_gap_pct": float(100 * pooled.median()), "mean_gap_pct": float(100 * pooled.mean()),
            "raw_median_pct": float(100 * price.where(group).stack().median()), "raw_mean_pct": float(100 * price.where(group).stack().mean()),
            "rose_pct": float(100 * (price.where(group).stack().dropna() > 0).mean())}


def after_jumps(d, start, end):
    """What followed after an eligible coin rose sharply in 24 hours."""
    field, rise, out = eligible(d), d["close"].pct_change(DAY, fill_method=None), {}
    for name in ("24h", "72h"):
        price = forward(d, HORIZONS[name])[0]
        rows = np.flatnonzero((price.index >= start) & (price.index + BAR * (HORIZONS[name] + 1) <= end))[::HORIZONS[name]]
        p, f, up = price.iloc[rows], field.iloc[rows], rise.iloc[rows]
        out[name] = {"up_20_or_more": beats(p, f & (up >= .2), f), "up_10_to_20": beats(p, f & (up >= .1) & (up < .2), f), "all": beats(p, f, f)}
    return out


def line(r, per_year):
    curve = (1 + r).cumprod()
    peak = curve.cummax().clip(lower=1)
    return {"mean_pct": float(100 * r.mean()), "sharpe": float(r.mean() / r.std() * np.sqrt(per_year)), "t": summary(r)["t"],
            "total_pct": float(100 * (curve.iloc[-1] - 1)), "max_drawdown_pct": float(100 * (1 - curve / peak).max())}


def regimes(index):
    path = OUT / "regimes.csv"
    if not path.exists():
        return None
    r = pd.read_csv(path)
    # A day's label exists only after that day closes. The row is stamped with the close.
    label = pd.Series(r.zone.values, index=pd.to_datetime(r.known_at, unit="s", utc=True))
    # Bar t closes at t + 4h.
    return label.reindex(index + BAR, method="ffill", limit=DAY).set_axis(index)


def evaluate(score, d, name, start, end, regime):
    hold = HORIZONS[name]
    price, paid = forward(d, hold)
    # Every return must finish inside the period, so no label crosses the split.
    window = (score.index >= start) & (score.index + BAR * (hold + 1) <= end)
    score, price, paid = score[window], price[window], paid[window]
    pick = np.arange(0, len(score), hold)
    score, price, paid = score.iloc[pick], price.iloc[pick], paid.iloc[pick]
    ic = ics(score, price)
    out = {"ic": summary(ic)}
    table, long_short, long_only, market = buckets(score, price, paid, hold)
    out.update(table)
    place = score.rank(axis=1, pct=True)
    out["top_fifth"] = beats(price, place > 1 - 1 / QUANTILES, score.notna())
    out["bottom_fifth"] = beats(price, place <= 1 / QUANTILES, score.notna())
    if regime is not None:
        zone = regime.reindex(ic.index)
        out["by_regime"] = {z: {"ic": summary(ic[zone == z]), "long_short_mean_pct": float(100 * long_short[zone.reindex(long_short.index) == z].mean())}
                            for z in ("Risk-on", "Neutral", "Risk-off") if (zone == z).sum() >= 30}
    out["ic_by_year"] = {str(y): float(x.mean()) for y, x in ic.dropna().groupby(ic.dropna().index.year)}
    return out, {"long_short": long_short, "long_only": long_only, "market": market}


def blend(sig, weights):
    total = sum(w * sig[k] for k, w in weights.items())
    return total.rank(axis=1, pct=True) - .5


def digest():
    h = hashlib.sha256()
    for p in sorted((DATA / "bars").glob("*.parquet")) + sorted((DATA / "funding").glob("*.parquet")):
        h.update(p.name.encode() + p.read_bytes())
    return h.hexdigest()


def research():
    if (OUT / "holdout.json").exists():
        sys.exit("The hold-out has been used. New rules need new, later data to confirm them.")
    d = load()
    # Drop the hold-out before computing anything, so it cannot leak into a choice.
    d = {k: x[x.index + BAR <= SPLIT] for k, x in d.items()}
    sig, regime = signals(d), regimes(d["close"].index)
    start = d["close"].index[0]
    report = {"period": [str(start), str(SPLIT)], "contracts": d["close"].shape[1], "singles": {}, "blends": {}}
    frozen = {"split": str(SPLIT), "rules": {}}
    for h in HORIZONS:
        report["singles"][h] = {k: evaluate(s, d, h, start, SPLIT, regime)[0] for k, s in sig.items()}
        # Bonferroni across every signal and horizon tested.
        bar = stats.norm.isf(.025 / (len(sig) * len(HORIZONS)))
        chosen = {k: r["ic"] for k, r in report["singles"][h].items() if r["ic"]["t"] and abs(r["ic"]["t"]) > bar}
        if chosen:
            size = sum(abs(r["ir"]) for r in chosen.values())
            weights = {k: round(r["ir"] / size, 4) for k, r in chosen.items()}
            frozen["rules"][h] = weights
            report["blends"][h] = evaluate(blend(sig, weights), d, h, start, SPLIT, regime)[0]
    report["after_jumps"] = after_jumps(d, start, SPLIT)
    OUT.mkdir(exist_ok=True)
    (OUT / "insample.json").write_text(json.dumps(report, indent=1))
    frozen["data_sha256"] = digest()
    (OUT / "frozen.json").write_text(json.dumps(frozen, indent=1))
    print(json.dumps(frozen, indent=1))


def holdout():
    if (OUT / "holdout.json").exists():
        sys.exit("The hold-out has already been used.")
    frozen = json.loads((OUT / "frozen.json").read_text())
    if frozen["data_sha256"] != digest():
        sys.exit("The data changed after the rules were frozen.")
    d = load()
    sig, regime, end = signals(d), regimes(d["close"].index), d["close"].index[-1] + BAR
    report, curves = {"period": [str(SPLIT), str(end)], "rules": {}}, {}
    for h, weights in frozen["rules"].items():
        report["rules"][h], curves[h] = evaluate(blend(sig, weights), d, h, SPLIT, end, regime)
    report["after_jumps"] = after_jumps(d, SPLIT, end)
    (OUT / "holdout.json").write_text(json.dumps(report, indent=1))
    pd.concat({(h, k): s for h, c in curves.items() for k, s in c.items()}, axis=1).to_parquet(OUT / "holdout_curves.parquet")
    print("Hold-out scored. Results saved.")


if __name__ == "__main__":
    {"research": research, "holdout": holdout}[sys.argv[1]]()

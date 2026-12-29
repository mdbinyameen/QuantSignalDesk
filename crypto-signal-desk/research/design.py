"""In-sample comparison of portfolio designs. The hold-out is cut away before anything is computed.

Every variant is listed in the output, and the best one is judged against the luck expected from trying them all.
Rules: positions are proportional to centred rank, optionally divided by trailing volatility, so extreme jumps in
single coins matter less. Overlapping sleeves rebalance one slice per day, which removes dependence on the start day.
"""
import json
import numpy as np, pandas as pd
from scipy import stats
import engine as e

HOLD_DAYS, START = (1, 3, 7, 14), pd.Timestamp("2021-01-01", tz="UTC")


def positions(score, vol, scaled, hold):
    w = score.sub(score.mean(axis=1), axis=0)
    if scaled:
        w = w / vol
        w = w.sub(w.mean(axis=1), axis=0)
    w = w.div(w.abs().sum(axis=1), axis=0)          # one unit of gross exposure
    w = w.fillna(0)
    return w.rolling(hold, min_periods=1).mean()    # one sleeve replaced each day


def daily(d):
    """Daily returns from the first 4h open after each 00:00 UTC decision to the same open a day later, and funding paid."""
    mark = d["open"].shift(-1).where(d["close"].shift(-1).notna(), d["close"].ffill())
    decide = d["close"].index.hour == 20            # the bar that closes at 00:00 UTC
    price = mark[decide]
    ret = (price.shift(-1) / price - 1).where(d["close"][decide].notna())
    paid = d["funding"].fillna(0).rolling(e.DAY).sum().shift(-e.DAY - 1)[decide]
    return decide, ret, paid


def run(w, ret, paid, cost):
    held = w.where(ret.notna(), 0)
    gross = (held * ret.fillna(0)).sum(axis=1)
    carry = (held * paid.fillna(0)).sum(axis=1)
    turn = held.diff().abs().sum(axis=1)
    return gross - carry - cost * turn, gross, turn


def sharpe(x):
    return float(x.mean() / x.std() * np.sqrt(365))


if __name__ == "__main__":
    d = {k: x[x.index + e.BAR <= e.SPLIT] for k, x in e.load().items()}
    sig = e.signals(d)
    decide, ret, paid = daily(d)
    vol = np.log(d["close"]).diff().rolling(30 * e.DAY, min_periods=20 * e.DAY).std()[decide]
    keep = (ret.index >= START) & (ret.index < ret.index[-2])
    sig = {k: s[decide] for k, s in sig.items()}
    sig["blend_all"] = e.blend(sig, json.loads((e.OUT / "frozen.json").read_text())["rules"]["72h"])
    rows, series = [], {}
    for name, s in sig.items():
        for hold in HOLD_DAYS:
            for scaled in (False, True):
                net, gross, turn = (x[keep] for x in run(positions(s, vol, scaled, hold), ret, paid, e.COSTS["perp"]))
                sign = 1 if gross.mean() > 0 else -1
                if sign < 0:
                    net, gross, turn = (x[keep] for x in run(-positions(s, vol, scaled, hold), ret, paid, e.COSTS["perp"]))
                label = f"{'-' if sign < 0 else '+'}{name}|{hold}d|{'vol' if scaled else 'rank'}"
                series[label] = net
                half = len(net) // 2
                curve = (1 + net).cumprod()
                rows.append({"variant": label, "sharpe": sharpe(net), "gross_sharpe": sharpe(gross), "t": e.summary(net)["t"], "first_half": sharpe(net[:half]),
                             "second_half": sharpe(net[half:]), "turnover": float(turn.mean()), "annual_pct": float(net.mean() * 36500),
                             "drawdown_pct": float(100 * (1 - curve / curve.cummax()).max())})
    t = pd.DataFrame(rows).sort_values("sharpe", ascending=False)
    # Expected best Sharpe from this many unrelated, worthless variants (Bailey and Lopez de Prado). Signs were chosen too.
    n, spread = 2 * len(t), t.sharpe.std()
    luck = spread * ((1 - np.euler_gamma) * stats.norm.ppf(1 - 1 / n) + np.euler_gamma * stats.norm.ppf(1 - 1 / (n * np.e)))
    x = series[t.variant.iloc[0]]
    daily_sr, bar = x.mean() / x.std(), luck / np.sqrt(365)
    z = (daily_sr - bar) * np.sqrt(len(x) - 1) / np.sqrt(1 - x.skew() * daily_sr + (x.kurt() + 2) / 4 * daily_sr ** 2)
    print(t.head(22).round(2).to_string(index=False)); print("days", len(x), "variants", len(t), "luck Sharpe", round(luck, 2), "deflated probability", round(float(stats.norm.cdf(z)), 3))
    t.to_csv(e.OUT / "designs.csv", index=False)
    (e.OUT / "designs.json").write_text(json.dumps({"variants": len(t), "days": len(x), "luck_sharpe": float(luck), "deflated_probability": float(stats.norm.cdf(z)), "best": t.iloc[0].to_dict()}, indent=1))

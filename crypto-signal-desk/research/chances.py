"""Chance that a coin touches a price above or below the current one. Planned in PLAN_V7.md.

  chances.py             Runs the planned test once and saves the tables.
  chances.py java FILE   Writes the tables as the app's ChanceTable.java.
"""
import json, sys
from pathlib import Path

import numpy as np
import pandas as pd

import direction as t
import engine as e
import improve as m

LEVELS, NEED, GRID = {1: (.05, .10), 7: (.05, .10, .20)}, 2.8, np.linspace(0, 1, 101)
WEIGHTS = {1: [-0.3234771918821169, 0.26978881146851025, 0.36095370360550777, 0.24052202725921892], 7: [0.27757992221562405, 0.165388368336466, 0.13513441068205304, 0.4355112766658463]}


def table(d, days):
    """Per start and coin: the three volatility inputs, and the furthest rise and fall in log price."""
    bars, o = days * 6, d["open"]
    top, low = d["high"].rolling(bars).max().shift(1 - bars), d["low"].rolling(bars).min().shift(1 - bars)
    var, ret, _ = m.moves(d)
    est = m.estimates(var, ret)
    x = {k: np.log(est[k].reindex(o.index.floor("D")).set_axis(o.index)) for k in ("range_1d", "range_7d", "range_30d")}
    x.update(up=np.log(top / o), down=np.log(o / low))
    return pd.concat({k: v.stack(future_stack=True) for k, v in x.items()}, axis=1).replace([np.inf, -np.inf], np.nan).dropna()


def size(x, weights):
    return np.exp(weights[0] + x[["range_1d", "range_7d", "range_30d"]].to_numpy() @ np.array(weights[1:]))


def chance(scaled, need):
    """Share of past scaled moves at least as large. `scaled` is sorted."""
    return 1 - np.searchsorted(scaled, need, side="left") / len(scaled)


def test(d):
    out = {}
    for days, levels in LEVELS.items():
        x = table(d, days)
        when = x.index.get_level_values(0)
        found = {(side, v): [] for side in ("up", "down") for v in levels}
        starts = pd.date_range(t.FIRST_TEST, when.max() + pd.Timedelta(days=92), freq="QS")
        for start, stop in zip(starts, starts[1:]):
            train, rows = x[when + pd.Timedelta(days=days) <= start], x[(when >= start) & (when < stop)]
            if not len(rows):
                continue
            y = np.log(np.maximum(train.up, train.down).clip(lower=1e-6))
            a = np.c_[np.ones(len(train)), train[["range_1d", "range_7d", "range_30d"]]]
            w = np.linalg.lstsq(a, y, rcond=None)[0]
            for (side, v), parts in found.items():
                need = np.log(1 + v) if side == "up" else -np.log(1 - v)
                past = np.sort(train[side].to_numpy() / size(train, w))
                parts.append(pd.DataFrame({"p": chance(past, need / size(rows, w)), "base": (train[side] >= need).mean(), "hit": (rows[side] >= need).astype(float)}, rows.index))
        for (side, v), parts in found.items():
            s = pd.concat(parts)
            gain = ((s.base - s.hit) ** 2 - (s.p - s.hit) ** 2).groupby(s.index.get_level_values(0).floor("D")).mean()
            fifth = np.ceil(s.p.rank(method="first", pct=True) * 5)
            bins = [[round(100 * float(g.p.mean()), 1), round(100 * float(g.hit.mean()), 1)] for _, g in s.groupby(fifth)]
            coins = {c: [round(100 * float(g.p.mean()), 1), round(100 * float(g.hit.mean()), 1)] for c, g in s.groupby(s.index.get_level_values(1)) if c in t.OURS}
            stat = e.summary(gain)["t"]
            ok = stat > NEED and all(abs(a - b) <= 5 for a, b in bins) and all(abs(a - b) <= 8 for a, b in coins.values())
            out[f"{days}d_{side}_{round(100 * v)}"] = {"cases": len(s), "stated_and_actual_by_fifth": bins, "your_coins": coins, "brier": round(float(((s.p - s.hit) ** 2).mean()), 4),
                                                      "baseline": round(float(((s.base - s.hit) ** 2).mean()), 4), "gain_t": round(stat, 1), "passes": bool(ok)}
    return out


def tables(d):
    """Percentiles of scaled moves over all data, using the weights the app already has."""
    out = {}
    for days in LEVELS:
        x = table(d, days)
        for side in ("up", "down"):
            out[f"{side}_{days}"] = [round(float(q), 4) for q in np.quantile(x[side] / size(x, WEIGHTS[days]), GRID)]
    return out


def java(path):
    """Only the one-day tables: the seven-day falls failed the test, and rises alone would mislead."""
    rows = json.loads((e.OUT / "chances.json").read_text())["tables"]
    body = "".join(f"    static final double[] {k.upper()} = {{{', '.join(map(str, v))}}};\n" for k, v in rows.items() if k.endswith("_1"))
    path.write_text("package app.signals.cryptodesk;\n\n/** Written by research/chances.py. Percentiles 0 to 100 of past moves divided by the volatility estimate. */\nfinal class ChanceTable {\n" + body + "}\n")


if __name__ == "__main__":
    if sys.argv[1:2] == ["java"]:
        java(Path(sys.argv[2]))
    else:
        d = {k: v[m.COINS] for k, v in e.load().items()}
        out = test(d)
        (e.OUT / "chances.json").write_text(json.dumps({"results": out, "tables": tables(d)}, indent=1))
        for k, v in out.items():
            print(k, json.dumps(v))

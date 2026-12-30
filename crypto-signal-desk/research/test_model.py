"""Checks on synthetic data: timing, no look-ahead, and that only real signal is found."""
import numpy as np
import pandas as pd

import engine as e
import model as m
from test_engine import fake

d = fake(n=6 * 1000, coins=40)
days = d["close"].index[d["close"].index.hour == 20]
rng = np.random.default_rng(3)
flows = pd.DataFrame([(t.tz_localize(None).normalize(), c) for t in days for c in d["close"].columns], columns=["day", "contract"])
for k in ("oi_value", "oi_change", "top_ratio", "crowd_ratio", "crowd_change", "taker_ratio", "bid1", "ask1", "bid5", "ask5"):
    flows[k] = rng.uniform(1, 2, len(flows))

price, paid = m.outcome(d)
c, t = "C3USDT", 605
assert d["close"].index[t].hour == 20
assert d["open"].index[t + 5].hour == 16 and np.isclose(price[c].iloc[t], d["close"][c].iloc[t + 10] / d["open"][c].iloc[t + 5] - 1)
assert np.isclose(paid[c].iloc[t], d["funding"][c].iloc[t + 6:t + 11].sum())

full = m.features(d, flows)
cut = 6 * 600
part = m.features({k: v.iloc[:cut] for k, v in d.items()}, flows)
for k in full:
    pd.testing.assert_frame_equal(full[k].iloc[:600], part[k], obj=f"{k} uses future data")


def run(f, price, only=None):
    x = pd.concat({k: v.stack(future_stack=True) for k, v in f.items()}, axis=1)
    x = x[x["size"].notna()]
    y = (price.reindex(f["size"].index).rank(axis=1, pct=True) - .5).stack(future_stack=True).reindex(x.index)
    if only is not None:
        y = y.where(x.index.get_level_values(0) < only, rng.normal(size=len(y)))
    p, _ = m.walk(x, y, pd.Series(x.index.get_level_values(0), index=x.index), list(f))
    return p


noise = run(full, price)
ic = e.ics(noise.unstack().reindex(columns=price.columns), price.reindex(full["size"].index))
assert abs(e.summary(ic)["t"]) < 3, e.summary(ic)
# Outcomes that finish after a quarter starts must not change that quarter's predictions.
q2 = pd.Timestamp("2024-04-01", tz="UTC")
changed = run(full, price, only=q2 - pd.Timedelta(hours=44) + pd.Timedelta(seconds=1))
when = noise.index.get_level_values(0) + pd.Timedelta(hours=4)
early = (when >= m.FIRST_TEST) & (when < q2 + pd.Timedelta(days=91))
pd.testing.assert_series_equal(noise[early], changed[early])
assert not noise[when >= q2 + pd.Timedelta(days=91)].equals(changed[when >= q2 + pd.Timedelta(days=91)])
planted = price + .02 * full["balance1"].reindex(price.index)
found = e.ics(run(full, planted).unstack().reindex(columns=price.columns), planted.reindex(full["size"].index))
assert e.summary(found)["t"] > 10, e.summary(found)
print("Model checks passed.")

"""Indicators must match simple cases, never use later data, and agree when only 100 days are available, as in the live job."""
import numpy as np
import pandas as pd

import engine as e
import technical as t
from test_engine import fake

d = fake(n=1500, coins=40)
full, part = t.raw(d), t.raw({k: x.iloc[:1200] for k, x in d.items()})
assert len(full) == 16
for k in full:
    pd.testing.assert_frame_equal(full[k].iloc[:1200], part[k], obj=f"{k} uses future data")
live = t.ranks({k: x.iloc[-600:] for k, x in d.items()})
study = t.ranks(d)
for k in full:
    a, b = study[k].iloc[-1], live[k].iloc[-1]
    assert a.notna().all() and b.notna().all() and (a - b).abs().max() <= .051, (k, (a - b).abs().max())
assert full["rsi_14_bars"].stack().between(0, 100).all() and full["range_14d"].stack().between(-1e-9, 1 + 1e-9).all()
up = {k: x.copy() for k, x in d.items()}
ramp = pd.Series(np.linspace(100, 300, 1500), d["close"].index)
for k, m in (("open", 1), ("close", 1), ("high", 1.001), ("low", .999)):
    up[k]["C0USDT"] = ramp * m
r = t.raw(up)
last = {k: float(x["C0USDT"].iloc[-1]) for k, x in r.items()}
assert np.isclose(last["rsi_14_bars"], 100) and last["direction"] > 0 and np.isclose(last["up_volume"], 1) and last["adx"] > 95, last
market = np.log(d["close"]).diff().where(e.eligible(d)).mean(axis=1)
x = np.log(d["close"])["C1USDT"].diff().iloc[-180:]
assert np.isclose(full["beta"]["C1USDT"].iloc[-1], np.cov(x, market.iloc[-180:])[0, 1] / market.iloc[-180:].var(), rtol=.01)
print("Technical indicator checks passed.")

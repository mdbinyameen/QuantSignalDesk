"""The live call must equal the study's score, be refused once its window opens, and be marked on the right bars."""
import numpy as np
import pandas as pd

import daily, engine as e
from test_engine import fake

d = fake(n=600, coins=40)       # starts at 00:00 UTC, so row 599 opens at 20:00
day = d["close"].index[-1].normalize()
now = day + pd.Timedelta(hours=36)
made = daily.call(d, day, now)
study = e.blend(e.signals(d), daily.RULES["weights"]).iloc[-1]
assert len(made["coins"]) == 40 and all(abs(c["score"] - study[c["contract"]]) < 1e-3 for c in made["coins"])
assert sum(c["fifth"] == 1 for c in made["coins"]) == 8 and made["coins"][0]["lag"] == max(daily.RULES["lag_probability"])
assert made["from"].startswith(f"{day + pd.Timedelta(days=1):%Y-%m-%d}T16:00")
try:
    daily.call(d, day, day + pd.Timedelta(hours=40))
    raise AssertionError("a late call was accepted")
except SystemExit:
    pass

cut = {k: x.iloc[:588] for k, x in d.items()}       # call two days earlier, then mark it with later data
early = cut["close"].index[-1].normalize()
made = daily.call(cut, early, early + pd.Timedelta(hours=36))
assert daily.mark({k: x.iloc[:597] for k, x in d.items()}, made) is None, "marked before the window closed"
got = daily.mark({k: x.iloc[:598] for k, x in d.items()}, made)
true = d["close"].iloc[597] / d["open"].iloc[592] - 1
flagged = [c["contract"] for c in made["coins"] if c["fifth"] == 1]
assert np.isclose(got["flagged_lagged"], (true[flagged] < true.median()).mean()) and got["coins"] == 40
assert not daily.complete_enough(605, 646, 11) and daily.complete_enough(605, 646, 13) and not daily.complete_enough(500, 646, 14)
assert daily.scorecard([])["days"] == 0 and daily.scorecard([got])["days"] == 1
print("Daily call and scorecard checks passed.")

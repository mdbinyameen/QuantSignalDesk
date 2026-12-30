"""The second call must equal the model's own prediction, explain itself exactly, and be refused once its window opens."""
import lightgbm as lgb
import numpy as np
import pandas as pd

import daily, daily2
from model import features
from test_engine import fake

d = fake(n=600, coins=40)
day, names = d["close"].index[-1].normalize(), list(d["close"].columns)
now, rng = day + pd.Timedelta(hours=36), np.random.default_rng(5)
f = pd.DataFrame({"day": day.tz_localize(None), "contract": names, **{k: rng.uniform(1, 2, 40) for k in ["oi_value", *daily2.FLOW[1:]]}})
model = lgb.Booster(model_file=str(daily.HERE / "engine2.txt"))
assert set(model.feature_name()) == set(daily2.LABELS) and not set(model.feature_name()) & {*daily2.BOOK, "funding_3d"}
made = daily2.call(d, f, day, now, model)
ranks = features(d, f.assign(bid1=np.nan, ask1=np.nan, bid5=np.nan, ask5=np.nan))
own = pd.Series(model.predict(pd.DataFrame({k: ranks[k].iloc[-1] for k in model.feature_name()})), names)
for c in made["coins"]:
    assert abs(c["score"] - own[c["contract"]]) < 1e-4
    assert abs(made["base"] + sum(c["part"]) - 100 * c["score"]) < .02
assert len(made["coins"]) == 40 and sum(c["fifth"] == 1 for c in made["coins"]) == 8 and made["coins"][0]["lag"] == .56
last = np.log(d["close"].iloc[-1] / d["close"].iloc[-1 - 42])
for c in made["coins"]:
    for text in c["down"] + c["up"]:
        assert "nan" not in text and "testing" in text or "Alone" in text, text
        if text.startswith("Moved") and "7 days" in text:
            assert f"{100 * (np.exp(last[c['contract']]) - 1):+.1f}%" in text, text
assert daily2.place("low_volatility", 1) == "in the highest tenth of coins" and daily2.place("momentum_7d", 8) == "higher than about 70% of coins"
assert "56%" in daily2.reason("momentum_7d", "x", 10, True) and "Alone" in daily2.reason("momentum_7d", "x", 10, False)
try:
    daily2.call(d, f, day, day + pd.Timedelta(hours=40), model)
    raise AssertionError("a late call was accepted")
except SystemExit:
    pass
print("Second engine call checks passed.")

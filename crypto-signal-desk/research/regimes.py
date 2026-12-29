"""Build results/regimes.csv by running the Android app's Research.java over Binance daily bars."""
import subprocess, tempfile
from pathlib import Path

import pandas as pd

HERE = Path(__file__).parent
APP = HERE.parent / "android/src/app/signals/cryptodesk"
JDK = Path("/opt/homebrew/opt/openjdk@17/bin")
rows = []
for i, coin in enumerate(["BTC", "ETH", "SOL", "XRP", "ADA", "LINK", "DOGE", "AVAX"]):
    b = pd.read_parquet(HERE.parent / f"catalog/bars/{coin}USDT.parquet")
    f = pd.read_parquet(HERE.parent / f"catalog/funding/{coin}USDT.parquet")
    b["day"], f["day"] = b.open_time // 86_400_000 * 86_400, f.time // 86_400_000 * 86_400
    g = b.groupby("day")
    day = g.agg(open=("open", "first"), high=("high", "max"), low=("low", "min"), close=("close", "last"), volume=("quote_volume", "sum"))[g.size() == 6]
    day["funding"] = f.groupby("day").apply(lambda x: x.rate.iloc[-1] / x.hours.iloc[-1], include_groups=False)
    day.insert(0, "coin", i)
    rows.append(day.reset_index())
with tempfile.TemporaryDirectory() as tmp:
    pd.concat(rows).to_csv(f"{tmp}/in.csv", index=False, header=False)
    subprocess.run([JDK / "javac", "-d", tmp, APP / "SignalMath.java", APP / "Research.java", HERE / "java/RegimeHistory.java"], check=True)
    out = subprocess.run([JDK / "java", "-cp", tmp, "app.signals.cryptodesk.RegimeHistory", f"{tmp}/in.csv"], check=True, capture_output=True, text=True).stdout
(HERE.parent / "results/regimes.csv").write_text(out)
r = pd.read_csv(HERE.parent / "results/regimes.csv")
print(len(r), "days from", pd.to_datetime(r.known_at.iloc[0], unit="s").date(), r.zone.value_counts().to_dict())

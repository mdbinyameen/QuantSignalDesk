"""Download 4h USDT-perpetual candles and funding from Binance's public archive, delisted contracts included.

Usage: download.py [last month, YYYY-MM]. Safe to rerun: finished files are kept.
"""
import io, re, sys, time, urllib.parse, urllib.request, zipfile
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path

import pandas as pd

S3 = "https://s3-ap-northeast-1.amazonaws.com/data.binance.vision"
FILES = "https://data.binance.vision/"
OUT = Path(__file__).parents[1] / "catalog"
LAST = sys.argv[1] if len(sys.argv) > 1 else "2026-11"
COLUMNS = ["open_time", "open", "high", "low", "close", "volume", "close_time", "quote_volume", "count", "taker_base", "taker_quote", "ignore"]


def get(url):
    for attempt in range(5):
        try:
            with urllib.request.urlopen(url, timeout=30) as r:
                return r.read()
        except Exception as error:
            if attempt == 4 or getattr(error, "code", None) == 404:
                raise
            time.sleep(2 ** attempt)


def listing(prefix, folders):
    out, marker = [], ""
    while True:
        page = get(f"{S3}?prefix={prefix}&delimiter={'/' if folders else ''}&marker={urllib.parse.quote(marker)}").decode()
        found = re.findall(r"<CommonPrefixes><Prefix>([^<]+)</Prefix>" if folders else r"<Key>([^<]+)</Key>", page)
        out += found
        if "<IsTruncated>true" not in page:
            return out
        marker = (re.findall(r"<NextMarker>([^<]+)", page) or found[-1:])[0]


def table(key, names):
    with zipfile.ZipFile(io.BytesIO(get(FILES + key))) as z:
        raw = z.read(z.namelist()[0])
    # Older files have no header row.
    header = 0 if raw[:1].isalpha() else None
    frame = pd.read_csv(io.BytesIO(raw), header=header)
    frame.columns = names
    return frame


def symbol(name):
    bars_file, funding_file = OUT / "bars" / f"{name}.parquet", OUT / "funding" / f"{name}.parquet"
    if bars_file.exists() and funding_file.exists():
        return 0
    months = lambda prefix: [k for k in listing(prefix, False) if k.endswith(".zip") and k[-11:-4] <= LAST]
    keys = months(f"data/futures/um/monthly/klines/{name}/4h/")
    if not keys:
        return 0
    bars = pd.concat([table(k, COLUMNS) for k in keys])
    bars = bars[["open_time", "open", "high", "low", "close", "quote_volume", "taker_quote"]].drop_duplicates("open_time").sort_values("open_time")
    fund_keys = months(f"data/futures/um/monthly/fundingRate/{name}/")
    names = ["time", "hours", "rate"]
    funding = pd.concat([table(k, names) for k in fund_keys]) if fund_keys else pd.DataFrame(columns=names, dtype=float)
    funding.sort_values("time").to_parquet(funding_file, index=False)
    bars.to_parquet(bars_file, index=False)
    return len(keys) + len(fund_keys)


if __name__ == "__main__":
    for d in ("bars", "funding"):
        (OUT / d).mkdir(parents=True, exist_ok=True)
    names = [p.split("/")[-2] for p in listing("data/futures/um/monthly/klines/", True)]
    # SETTLED suffixes mark contracts that Binance closed and later relisted under the same name.
    names = [n for n in names if re.fullmatch(r"[A-Z0-9]+USDT(SETTLED)*", n)]
    print(len(names), "contracts", flush=True)
    failed, files, start = [], 0, time.time()
    with ThreadPoolExecutor(32) as pool:
        for i, (name, job) in enumerate([(n, pool.submit(symbol, n)) for n in names], 1):
            try:
                files += job.result()
            except Exception as error:
                failed.append(f"{name}: {error!r}")
            if i % 100 == 0:
                print(i, "done", files, "files", round(time.time() - start), "s", flush=True)
    print("finished", files, "files", round(time.time() - start), "s; failed:", failed or "none")
    sys.exit(bool(failed))

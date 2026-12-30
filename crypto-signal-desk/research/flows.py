"""Download one row per eligible coin and day: open interest and trader positioning, and order-book depth.

Depth files are large, so only the first PART bytes are read. They hold about an hour of snapshots.
Safe to rerun: finished months are kept.
"""
import http.client, io, re, struct, sys, threading, time, zipfile, zlib
from concurrent.futures import ThreadPoolExecutor

import numpy as np
import pandas as pd

import engine as e

PART = 20_000
OUT = e.DATA / "flows"
local = threading.local()


def get(path, size=None):
    """Return the body, or None if Binance has no such file."""
    for attempt in range(6):
        try:
            if getattr(local, "link", None) is None:
                local.link = http.client.HTTPSConnection("data.binance.vision", timeout=30)
            local.link.request("GET", path, headers={"Range": f"bytes=0-{size - 1}"} if size else {})
            r = local.link.getresponse()
            body = r.read()
            if r.status == 404:
                return None
            if r.status in (200, 206):
                return body
            raise OSError(f"HTTP {r.status}")
        except (OSError, http.client.HTTPException):
            local.link = None
            if attempt == 5:
                raise
            time.sleep(2 ** attempt)


def positioning(raw, day):
    with zipfile.ZipFile(io.BytesIO(raw)) as z:
        m = pd.read_csv(z.open(z.namelist()[0]))
    m["create_time"] = pd.to_datetime(m.create_time)
    # The day's file must describe that day only. Rows are not always in time order.
    m = m[(m.create_time >= day) & (m.create_time < day + pd.Timedelta(days=1))].sort_values("create_time")
    if len(m) < 100:
        return {}
    first, last = m.iloc[:12], m.iloc[-12:]
    oi = lambda x: x.sum_open_interest.median()
    return {"oi_value": last.sum_open_interest_value.median(), "oi_change": oi(last) / oi(first) - 1 if oi(first) > 0 else np.nan,
            "top_ratio": last.sum_toptrader_long_short_ratio.median(), "crowd_ratio": last.count_long_short_ratio.median(),
            "crowd_change": last.count_long_short_ratio.median() - first.count_long_short_ratio.median(),
            "taker_ratio": m.sum_taker_long_short_vol_ratio.median()}


def depth(raw, day):
    name, extra = struct.unpack("<HH", raw[26:30])
    text = zlib.decompressobj(-15).decompress(raw[30 + name + extra:]).decode()
    # The last line is cut wherever the download stopped.
    b = pd.read_csv(io.StringIO(text[:text.rfind("\n") + 1]))
    b["timestamp"] = pd.to_datetime(b.timestamp)
    b = b[(b.timestamp >= day) & (b.timestamp < day + pd.Timedelta(days=1))]
    side = b.groupby("percentage").notional.median()
    if not {-5, -1, 1, 5} <= set(side.index):
        return {}
    return {"bid1": side[-1], "ask1": side[1], "bid5": side[-5], "ask5": side[5], "depth_time": b.timestamp.median().hour}


def row(job, book=True):
    day, contract = job
    name, date = re.sub(r"(SETTLED)+$", "", contract), day.strftime("%Y-%m-%d")
    base = "/data/futures/um/daily/"
    m = get(f"{base}metrics/{name}/{name}-metrics-{date}.zip")
    b = get(f"{base}bookDepth/{name}/{name}-bookDepth-{date}.zip", PART) if book else None
    return {"day": day, "contract": contract, **(positioning(m, day) if m else {}), **(depth(b, day) if b else {})}


if __name__ == "__main__":
    OUT.mkdir(exist_ok=True)
    ok = e.eligible(e.load())
    ok = ok[(ok.index.hour == 20) & (ok.index >= "2023-01-01")]
    ok.index = ok.index.normalize().tz_localize(None)
    months = sorted({t.strftime("%Y-%m") for t in ok.index})
    if len(sys.argv) > 1:
        months = [m for m in months if m in sys.argv[1:]]
    start = time.time()
    with ThreadPoolExecutor(20) as pool:
        for month in months:
            path = OUT / f"{month}.parquet"
            if path.exists():
                continue
            block = ok[ok.index.strftime("%Y-%m") == month]
            jobs = [(day, c) for day, r in block.iterrows() for c in r.index[r]]
            t = pd.DataFrame(list(pool.map(row, jobs)))
            t.to_parquet(path, index=False)
            print(month, len(t), "rows", f"positioning {t.oi_value.notna().mean():.1%} depth {t.bid1.notna().mean():.1%}", round(time.time() - start), "s", flush=True)

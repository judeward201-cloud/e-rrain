"""How often the mod's own weather brings enough water in six hours for a mudflow (volcano.run.SavedMud.Rain), if ash lay everywhere.
Reads the weather that flood.watch.FloodYears keeps in build/flood-weather, little by little, with some 50 MB of memory.
  python tools/testq.py run --mem 0.2 -- python tools/mudrain.py <years> <file> ..."""
import sys, zlib
import numpy as np

N, YEAR = 32, 96
ROW = N * N * 9
KIND = np.dtype([("p", ">i2"), ("t", ">i2"), ("s", ">u2"), ("w", ">i2"), ("k", "i1")])


def rows(path, hours):
    d, have = zlib.decompressobj(), b""
    with open(path, "rb") as f:
        skip = 8
        while hours > 0:
            part = f.read(1 << 18)
            if not part:
                return
            have += d.decompress(part)
            if skip:
                have, skip = have[8:], 0
            while len(have) >= ROW and hours > 0:
                yield np.frombuffer(have[:ROW], KIND)
                have, hours = have[ROW:], hours - 1


years = float(sys.argv[1])
for path in sys.argv[2:]:
    ring, snow, day = np.zeros((6, N * N)), None, 0
    top, needs = np.zeros(N * N), (16, 10, 6)
    last, count = np.full((3, N * N), -99.0), np.zeros((3, N * N))
    for h, r in enumerate(rows(path, int(years * YEAR * 24))):
        rain = np.where((r["k"] == 0) | (r["k"] == 2), 0, 2 * r["p"] / 10000.0)
        now, t = r["s"] / 20.0, r["t"] / 100.0
        melt = 0 if snow is None else np.where(t <= 0, 0, np.maximum(0, np.minimum(snow - now, 0.3 * t + 2)))
        snow = now
        ring[h % 6] = rain + melt
        w = ring.sum(0)
        top = np.maximum(top, w)
        for k, n in enumerate(needs):
            go = (w >= n) & (h - last[k] >= 12)
            count[k] += go
            last[k][go] = h
    q = np.percentile(top, (10, 50, 90, 100))
    print(path.split("/")[-1], "most mm in six hours, 10/50/90/100 % of places: " + " ".join("%.1f" % v for v in q),
          "| times a year with 16/10/6 mm: " + " ".join("%.2f" % v for v in count.mean(1) / years),
          "| places that get 10 mm at all: %.0f %%" % (100 * (count[1] > 0).mean()), flush=True)

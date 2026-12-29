"""Blizzard wind: a loop of 12 s without a seam, noise through slowly wandering bands (the howl) over a low rush. Writes
src/main/resources/assets/earth_terrain/sounds/blizzard.ogg (mono). Needs numpy and ffmpeg.
Run from the repository root: python tools/sounds/blizzard.py"""
import os, subprocess, tempfile, wave
import numpy as np

RATE, LENGTH = 32000, 12
n = RATE * LENGTH
rng = np.random.default_rng(7)
f = np.fft.rfftfreq(n, 1 / RATE)
t = np.arange(n) / RATE


def noise(shape):
    """Noise with this spectrum; made by an inverse transform of the whole length, so its end meets its start."""
    return np.fft.irfft(shape * np.exp(2j * np.pi * rng.random(len(f))), n)


def slow(lo, hi, waves):
    """A curve that wanders between lo and hi and also repeats after the loop."""
    s = sum(np.sin(2 * np.pi * (k * t / LENGTH + rng.random())) / k ** 0.5 for k in range(1, waves + 1))
    s = (s - s.min()) / (s.max() - s.min())
    return lo + (hi - lo) * s


sig = 0.5 * (lambda x: x / x.std())(noise(np.where(f > 30, 1 / (1 + (f / 220) ** 1.6), 0))) * slow(0.6, 1, 5)
for centre, width, loud in ((420, 60, 0.45), (690, 80, 0.35), (1050, 120, 0.2), (2600, 1400, 0.12)):
    band = noise(np.exp(-((f - centre) / width) ** 2))
    sig += loud * band / band.std() * slow(0.05, 1, 9) ** 1.5
pcm = (0.75 * sig / np.max(np.abs(sig)) * 32767).astype(np.int16)
out = os.path.join("src", "main", "resources", "assets", "earth_terrain", "sounds", "blizzard.ogg")
with tempfile.TemporaryDirectory() as d:
    w = os.path.join(d, "blizzard.wav")
    with wave.open(w, "wb") as g:
        g.setnchannels(1); g.setsampwidth(2); g.setframerate(RATE); g.writeframes(pcm.tobytes())
    subprocess.run(["ffmpeg", "-y", "-loglevel", "error", "-i", w, "-map_metadata", "-1", "-c:a", "libvorbis", "-q:a", "4", out], check=True)
print("wrote", out, os.path.getsize(out), "bytes")

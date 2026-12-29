"""Hail sounds: three clips of 1.3 s, a patter of short hard clicks (ice on ground and roofs) that fades in and out so clips overlap. Writes
src/main/resources/assets/earth_terrain/sounds/hail1.ogg to hail3.ogg (mono). Needs numpy and ffmpeg.
Run from the repository root: python tools/sounds/hail.py"""
import os, subprocess, tempfile, wave
import numpy as np

RATE, LENGTH = 32000, 1.3
n = int(RATE * LENGTH)
for clip in range(1, 4):
    rng = np.random.default_rng(clip)
    sig = np.zeros(n)
    for _ in range(75):
        at = rng.integers(0, n - 1600)
        t = np.arange(1600) / RATE
        loud = rng.uniform(0.15, 1) ** 2
        ring = rng.uniform(1400, 5200)  # a small hard stone: a high ring that dies within a few ms, and a dull knock below it
        click = np.sin(2 * np.pi * ring * t) * np.exp(-t * rng.uniform(350, 700))
        click += 0.6 * np.sin(2 * np.pi * rng.uniform(280, 600) * t) * np.exp(-t * 220)
        click += 0.5 * rng.normal(size=1600) * np.exp(-t * 1200)
        sig[at:at + 1600] += loud * click
    t = np.arange(n) / RATE
    sig *= np.clip(t / 0.15, 0, 1) * np.clip((LENGTH - t) / 0.3, 0, 1)
    pcm = (0.8 * sig / np.max(np.abs(sig)) * 32767).astype(np.int16)
    out = os.path.join("src", "main", "resources", "assets", "earth_terrain", "sounds", f"hail{clip}.ogg")
    with tempfile.TemporaryDirectory() as d:
        w = os.path.join(d, "hail.wav")
        with wave.open(w, "wb") as f:
            f.setnchannels(1); f.setsampwidth(2); f.setframerate(RATE); f.writeframes(pcm.tobytes())
        subprocess.run(["ffmpeg", "-y", "-loglevel", "error", "-i", w, "-map_metadata", "-1", "-c:a", "libvorbis", "-q:a", "4", out], check=True)
    print("wrote", out, os.path.getsize(out), "bytes")

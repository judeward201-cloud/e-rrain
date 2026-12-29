"""Storm siren sound: one 6-second wail (pitch rises, holds, falls). Writes
src/main/resources/assets/earth_terrain/sounds/storm_siren.ogg (mono, for positional sound). Needs numpy and ffmpeg.
Run from the repository root: python tools/sounds/siren.py"""
import subprocess, wave, tempfile, os
import numpy as np

RATE, LENGTH = 22050, 6.0
t = np.arange(int(RATE * LENGTH)) / RATE
# Pitch: 300 Hz rising to 780 Hz over 2.2 s, holding, falling back from 4 s.
rise = np.clip(t / 2.2, 0, 1)
fall = np.clip((LENGTH - t) / 2.0, 0, 1)
env_pitch = np.minimum(rise, fall)
freq = 300 + 480 * (1 - (1 - env_pitch) ** 2)
phase = 2 * np.pi * np.cumsum(freq) / RATE
# A motor siren: odd harmonics (rotor chopping), a little vibrato from the rotor.
phase += 0.04 * np.sin(2 * np.pi * 7 * t)
sig = np.sin(phase) + 0.45 * np.sin(3 * phase) + 0.2 * np.sin(5 * phase) + 0.08 * np.sin(7 * phase)
amp = np.clip(t / 0.4, 0, 1) * np.clip((LENGTH - t) / 0.6, 0, 1) * (0.55 + 0.45 * env_pitch)
sig = sig * amp
sig = 0.85 * sig / np.max(np.abs(sig))
pcm = (sig * 32767).astype(np.int16)

out = os.path.join("src", "main", "resources", "assets", "earth_terrain", "sounds", "storm_siren.ogg")
with tempfile.TemporaryDirectory() as d:
    w = os.path.join(d, "siren.wav")
    with wave.open(w, "wb") as f:
        f.setnchannels(1); f.setsampwidth(2); f.setframerate(RATE); f.writeframes(pcm.tobytes())
    subprocess.run(["ffmpeg", "-y", "-loglevel", "error", "-i", w, "-c:a", "libvorbis", "-q:a", "4", out], check=True)
print("wrote", out, os.path.getsize(out), "bytes")

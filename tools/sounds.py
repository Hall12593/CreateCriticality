"""Synthesises the mod's explosion and alarm sounds as mono Ogg Vorbis files.

Everything is made from sine waves and filtered noise, so there is nothing to license. The
alarms are exact whole cycles so they loop without a click. Needs numpy, scipy and ffmpeg.
"""
import os
import subprocess
import tempfile

import numpy as np
from scipy.io import wavfile
from scipy.signal import butter, sosfilt

RATE = 44100
OUT = 'src/main/resources/assets/createnuclearindustrys/sounds/'
rng = np.random.default_rng(1986)


def t_of(seconds):
    return np.arange(int(seconds * RATE)) / RATE


def lowpass(x, hz, order=4):
    return sosfilt(butter(order, hz, 'low', fs=RATE, output='sos'), x)


def highpass(x, hz, order=4):
    return sosfilt(butter(order, hz, 'high', fs=RATE, output='sos'), x)


def bandpass(x, lo, hi, order=2):
    return sosfilt(butter(order, [lo, hi], 'band', fs=RATE, output='sos'), x)


def noise(seconds):
    return rng.standard_normal(int(seconds * RATE))


def sweep(t, f0, f1, curve=1.0):
    """A sine whose pitch glides from f0 to f1 over t, returned with its phase continuous."""
    f = f0 + (f1 - f0) * (t / t[-1]) ** curve
    return np.sin(2 * np.pi * np.cumsum(f) / RATE)


def loud(x, drive=1.0, peak=0.97):
    """Soft-clips for loudness, then normalises."""
    x = x / (np.max(np.abs(x)) + 1e-9)
    x = np.tanh(x * drive) / np.tanh(drive)
    return x * peak / (np.max(np.abs(x)) + 1e-9)


def fade(x, inn=0.002, out=0.002):
    n_in, n_out = int(inn * RATE), int(out * RATE)
    if n_in: x[:n_in] *= np.linspace(0, 1, n_in)
    if n_out: x[-n_out:] *= np.linspace(1, 0, n_out)
    return x


def save(name, x):
    os.makedirs(OUT, exist_ok=True)
    with tempfile.NamedTemporaryFile(suffix='.wav', delete=False) as f:
        wav = f.name
    wavfile.write(wav, RATE, (np.clip(x, -1, 1) * 32767).astype(np.int16))
    subprocess.run(['ffmpeg', '-v', 'error', '-y', '-i', wav, '-ac', '1', '-c:a', 'libvorbis', '-q:a', '6',
                    OUT + name + '.ogg'], check=True)
    os.remove(wav)
    print(name, f'{len(x) / RATE:.2f}s')


# ── Explosions ────────────────────────────────────────────────────────────────

def reactor_explosion():
    """The core going up: a sharp crack, a sub-bass thump that drops in pitch, then a long rolling
    rumble with a few after-booms as the building comes down."""
    length = 9.0
    t = t_of(length)
    crack = highpass(noise(length), 1500) * np.exp(-t / 0.035)
    thump = sweep(t, 55, 18, 0.5) * np.exp(-t / 1.1) * 1.6
    body = lowpass(noise(length), 180) * np.exp(-t / 0.6) * 3.0
    rumble = lowpass(noise(length), 90, 2) * (np.exp(-t / 3.2)) * (1 + 0.4 * np.sin(2 * np.pi * 0.7 * t)) * 4.0
    rolls = np.zeros_like(t)
    for start, size in ((0.9, 0.7), (1.8, 0.5), (3.1, 0.35)):
        s = np.clip(t - start, 0, None)
        rolls += lowpass(noise(length), 120) * np.exp(-s / 0.5) * (t >= start) * size * 3
    debris = bandpass(noise(length), 600, 3000) * np.exp(-np.clip(t - 0.4, 0, None) / 1.5) * (t > 0.4) * 0.15
    x = crack * 0.6 + thump + body + rumble + rolls + debris
    return fade(loud(lowpass(x, 6000, 2), drive=2.2), 0.0005, 1.0)


def reactor_rupture():
    """The vessel bursting on its steam: a boom, a roaring jet of steam, and the metal groaning."""
    length = 6.0
    t = t_of(length)
    boom = sweep(t, 70, 25, 0.5) * np.exp(-t / 0.5) + lowpass(noise(length), 220) * np.exp(-t / 0.35) * 2.5
    crack = highpass(noise(length), 2000) * np.exp(-t / 0.02) * 0.7
    jet = bandpass(noise(length), 900, 7000) * (1 - np.exp(-t / 0.03)) * np.exp(-t / 2.2) * 0.9
    roar = lowpass(noise(length), 400) * np.exp(-t / 2.5) * 1.5
    groan = np.zeros_like(t)
    for start, f0, f1 in ((0.6, 260, 120), (1.6, 190, 90)):
        s = (t >= start)
        tt = np.where(s, t - start, 0) + 1e-6
        tone = np.sin(2 * np.pi * np.cumsum(np.where(s, f0 + (f1 - f0) * np.minimum(tt / 1.2, 1), 0)) / RATE)
        groan += tone * s * np.exp(-tt / 0.6) * (0.5 + 0.5 * np.sin(2 * np.pi * 9 * tt)) * 0.35
    x = boom * 1.4 + crack + jet + roar + groan
    return fade(loud(x, drive=2.0), 0.0005, 0.8)


# ── Alarms (each one exact loop) ──────────────────────────────────────────────

def klaxon():
    """An old horn: a buzzy tone that swoops up, then a short gap. 1.5 s."""
    t = t_of(1.5)
    on = t < 1.05
    f = np.where(on, 330 + 160 * np.minimum(t / 0.25, 1) ** 0.6, 0)
    phase = 2 * np.pi * np.cumsum(f) / RATE
    tone = sum(np.sign(np.sin(k * phase)) / k for k in (1, 2, 3)) * on
    env = np.minimum(t / 0.02, 1) * np.where(t < 0.95, 1, np.clip((1.05 - t) / 0.1, 0, 1))
    return fade(loud(lowpass(tone * env, 3500), drive=1.5) * 0.9)


def siren():
    """An air-raid siren rising and falling. 4 s."""
    t = t_of(4.0)
    f = 380 + 520 * (0.5 - 0.5 * np.cos(2 * np.pi * t / 4.0))
    phase = 2 * np.pi * np.cumsum(f) / RATE
    tone = np.sin(phase) + 0.35 * np.sin(2 * phase) + 0.15 * np.sin(3 * phase)
    return loud(tone, drive=1.3) * 0.9


def buzzer():
    """A harsh control-room buzzer, on and off. 1 s."""
    t = t_of(1.0)
    on = t < 0.5
    phase = 2 * np.pi * 180 * t
    tone = (np.sign(np.sin(phase)) + 0.5 * np.sign(np.sin(3 * phase))) * (1 + 0.5 * np.sign(np.sin(2 * np.pi * 50 * t)))
    env = on * np.minimum(t / 0.005, 1) * np.clip((0.5 - t) / 0.005, 0, 1)
    return fade(loud(lowpass(tone * env, 4000), drive=1.2) * 0.85)


def bell():
    """A fire bell rung fast. 1 s, 12 strikes."""
    t = t_of(1.0)
    x = np.zeros_like(t)
    partials = ((1.0, 1.0), (2.76, 0.5), (5.4, 0.25), (8.93, 0.12))
    period = 1.0 / 12
    for i in range(12):
        s = t - i * period
        on = s >= 0
        for ratio, amp in partials:
            x += on * np.sin(2 * np.pi * 920 * ratio * np.clip(s, 0, None)) * amp * np.exp(-np.clip(s, 0, None) / (0.25 / ratio))
    # The tail of the last strikes wraps round to the start so the loop has no seam
    tail = np.zeros_like(t)
    for i in range(12):
        s = t + 1.0 - i * period
        for ratio, amp in partials:
            tail += np.sin(2 * np.pi * 920 * ratio * s) * amp * np.exp(-s / (0.25 / ratio))
    return loud(x + tail, drive=1.4) * 0.8


def whoop():
    """A rising whoop, then a gap. 1 s."""
    t = t_of(1.0)
    on = t < 0.8
    f = np.where(on, 450 + 900 * (t / 0.8) ** 1.3, 0)
    phase = 2 * np.pi * np.cumsum(f) / RATE
    tone = (np.sin(phase) + 0.3 * np.sin(2 * phase)) * on
    env = np.minimum(t / 0.01, 1) * np.clip((0.8 - t) / 0.02, 0, 1)
    return fade(loud(tone * env, drive=1.3) * 0.9)


def locator_beep():
    """The black box locator's ping: a short, clean electronic beep. 0.09 s."""
    t = t_of(0.09)
    tone = np.sin(2 * np.pi * 1760 * t) + 0.25 * np.sin(2 * np.pi * 3520 * t)
    env = np.minimum(t / 0.004, 1) * np.exp(-t / 0.05)
    return fade(tone * env / np.max(np.abs(tone * env)) * 0.8, out=0.01)


if __name__ == '__main__':
    save('reactor_explosion', reactor_explosion())
    save('reactor_rupture', reactor_rupture())
    save('alarm_klaxon', klaxon())
    save('alarm_siren', siren())
    save('alarm_buzzer', buzzer())
    save('alarm_bell', bell())
    save('alarm_whoop', whoop())
    save('locator_beep', locator_beep())

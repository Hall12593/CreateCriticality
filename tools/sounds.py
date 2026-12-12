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


# ── Alarms (each one exact loop, through the old loudspeaker and room below) ────

def klaxon():
    """An old horn: a buzzy tone that swoops up, then a short gap. 1.5 s."""
    t = t_of(1.5)
    on = t < 1.05
    f = np.where(on, 330 + 160 * np.minimum(t / 0.25, 1) ** 0.6, 0)
    phase = 2 * np.pi * np.cumsum(f) / RATE
    tone = sum(np.sign(np.sin(k * phase)) / k for k in (1, 2, 3)) * on
    env = np.minimum(t / 0.02, 1) * np.where(t < 0.95, 1, np.clip((1.05 - t) / 0.1, 0, 1))
    return alarm(lowpass(tone * env, 3500), 1.5)


def siren():
    """An air-raid siren rising and falling. 4 s."""
    t = t_of(4.0)
    f = 380 + 520 * (0.5 - 0.5 * np.cos(2 * np.pi * t / 4.0))
    phase = 2 * np.pi * np.cumsum(f) / RATE
    tone = np.sin(phase) + 0.35 * np.sin(2 * phase) + 0.15 * np.sin(3 * phase)
    return alarm(tone, 4.0)


def buzzer():
    """A harsh control-room buzzer, on and off. 1 s."""
    t = t_of(1.0)
    on = t < 0.5
    phase = 2 * np.pi * 180 * t
    tone = (np.sign(np.sin(phase)) + 0.5 * np.sign(np.sin(3 * phase))) * (1 + 0.5 * np.sign(np.sin(2 * np.pi * 50 * t)))
    env = on * np.minimum(t / 0.005, 1) * np.clip((0.5 - t) / 0.005, 0, 1)
    return alarm(lowpass(tone * env, 4000), 1.0)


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
    return alarm(x + tail, 1.0)


def whoop():
    """A rising whoop, then a gap. 1 s."""
    t = t_of(1.0)
    on = t < 0.8
    f = np.where(on, 450 + 900 * (t / 0.8) ** 1.3, 0)
    phase = 2 * np.pi * np.cumsum(f) / RATE
    tone = (np.sin(phase) + 0.3 * np.sin(2 * phase)) * on
    env = np.minimum(t / 0.01, 1) * np.clip((0.8 - t) / 0.02, 0, 1)
    return alarm(tone * env, 1.0)


def locator_beep():
    """The black box locator's ping: a short, clean electronic beep. 0.09 s."""
    t = t_of(0.09)
    tone = np.sin(2 * np.pi * 1760 * t) + 0.25 * np.sin(2 * np.pi * 3520 * t)
    env = np.minimum(t / 0.004, 1) * np.exp(-t / 0.05)
    return fade(tone * env / np.max(np.abs(tone * env)) * 0.8, out=0.01)


# ── Annunciator tones ─────────────────────────────────────────────────────────
#
# Modelled on how real control-room alarms are made, not on any recording: an electric bell, a
# buzzer, electromechanical horns and plain tone generators, played through an old loudspeaker
# into a hard room. Each is an exact loop: what rings past the end folds back onto the start.

def wrap(x, n):
    """Folds everything past n samples back onto the start, so the loop has no seam."""
    out = x[:n].copy()
    rest = x[n:]
    while len(rest):
        k = min(n, len(rest))
        out[:k] += rest[:k]
        rest = rest[k:]
    return out


def room(x, wet=0.22, t60=0.45):
    """A hard control room: a short, bright reverb tail added under the sound."""
    n = int(t60 * RATE)
    ir = rng.standard_normal(n) * np.exp(-6.9 * np.arange(n) / n)
    ir = lowpass(ir, 5000)
    tail = np.concatenate([np.convolve(x, ir), [0.0]])[:len(x) + n]
    dry = np.concatenate([x, np.zeros(n)])
    return dry + wet * tail / (np.max(np.abs(tail)) + 1e-9) * np.max(np.abs(x))


def speaker(x):
    """
    A small, old horn loudspeaker: a narrow band, the honk of its cone near 1.8 kHz, an amplifier
    driven hard into distortion and a little rattle that follows the loudness.
    """
    y = bandpass(x, 450, 3800)
    y = y + 0.8 * bandpass(y, 1500, 2200)
    y = np.tanh(y / (np.max(np.abs(y)) + 1e-9) * 4.0)
    y = y + 0.08 * bandpass(noise(len(y) / RATE + 1)[:len(y)], 2000, 5000) * np.abs(y)
    return bandpass(y, 400, 4200)


def alarm(x, seconds, wet=0.35, t60=0.7):
    """Speaker, room, then folded to an exact loop and made loud."""
    y = room(speaker(x), wet, t60)
    return loud(wrap(y, int(seconds * RATE)), drive=1.2) * 0.9


def gate(t, spans, attack=0.005, release=0.01):
    """1 inside each (start, length) span, with soft edges."""
    g = np.zeros_like(t)
    for start, length in spans:
        s = t - start
        g = np.maximum(g, np.clip(s / attack, 0, 1) * np.clip((length - s) / release, 0, 1) * (s >= 0))
    return g


def bell_ring(t, strikes, decay=0.06):
    """An electric bell: a clapper striking a gong about strikes times a second while powered."""
    x = np.zeros_like(t)
    partials = ((1110, 1.0), (1505, 0.7), (3330, 0.55), (3460, 0.45), (5610, 0.2))
    period = 1.0 / strikes
    phase = (t % period)
    env = np.exp(-phase / decay)
    for f, a in partials:
        x += a * np.sin(2 * np.pi * f * t + 0.3 * np.sin(2 * np.pi * strikes * t)) * env
    # The clapper's rattle
    x += 0.35 * bandpass(noise(t[-1] + 1 / RATE)[:len(t)], 1500, 4500) * np.exp(-phase / 0.008)
    return x


def ann_scram():
    """AZ-5 / SCRAM: an electric bell, 0.8 s ringing and 0.7 s ringing out. 1.5 s."""
    t = t_of(1.5)
    x = bell_ring(t, 65) * gate(t, [(0, 0.8)], release=0.02)
    # The gong rings on after the clapper stops, into the room
    s = np.clip(t - 0.8, 0, None)
    x += (t >= 0.8) * np.exp(-s / 0.25) * (np.sin(2 * np.pi * 1110 * t) + 0.6 * np.sin(2 * np.pi * 3330 * t)) * 0.5
    return alarm(x, 1.5, wet=0.45, t60=0.9)


def ann_breach():
    """Vessel breach: the bell again, ringing without a break. 1 s."""
    t = t_of(1.0)
    return alarm(bell_ring(t, 65) * (0.85 + 0.15 * np.sin(2 * np.pi * 3 * t)), 1.0)


def buzz(t, f=120):
    """A mains buzzer: a rasping square through a resonant plate."""
    ph = 2 * np.pi * f * t
    x = np.sign(np.sin(ph)) + 0.6 * np.sign(np.sin(3 * ph + 0.4))
    return bandpass(x, 800, 4200) + 0.3 * bandpass(noise(t[-1] + 1 / RATE)[:len(t)], 900, 3800) * (np.sin(ph) > 0)


def ann_pump():
    """Main coolant pump trip: a buzzer in threes over a thin steady whine. 2.77 s."""
    t = t_of(2.77)
    spans = [(0, 0.32), (0.86, 0.32), (1.72, 0.32)]
    x = buzz(t) * gate(t, spans)
    x += 0.06 * (np.sin(2 * np.pi * 1800 * t) + 0.7 * np.sin(2 * np.pi * 3270 * t))
    return alarm(x, 2.77)


def horn(t, f, formants, flutter=0.0, flutter_hz=5.5):
    """An electromechanical horn: a buzzing diaphragm on a fundamental, shaped by its trumpet."""
    ph = 2 * np.pi * f * t + flutter * np.sin(2 * np.pi * flutter_hz * t)
    x = sum(np.sin(k * ph) / k ** 0.7 for k in range(1, 40) if k * f < 9000)
    y = 0.25 * x
    for centre, width, gain in formants:
        y += gain * bandpass(x, centre - width, centre + width)
    return y


def ann_surge():
    """Period short: a low electromechanical horn with mains hum, wavering. 1.4 s."""
    t = t_of(1.4)
    x = horn(t, 120, [(480, 60, 1.0), (720, 70, 0.8), (1080, 90, 0.6), (2300, 150, 0.5)], flutter=0.6)
    x *= 0.75 + 0.25 * np.cos(2 * np.pi * t / 1.4) ** 2
    x += 0.15 * (np.sin(2 * np.pi * 60 * t) + 0.5 * np.sin(2 * np.pi * 120 * t))
    return alarm(x, 1.4)


def ann_water():
    """Water low: a continuous whoop rising from about 730 to 880 Hz once a second. 1 s."""
    t = t_of(1.0)
    f = 730 + 150 * t
    ph = 2 * np.pi * np.cumsum(f) / RATE
    x = sum(np.sin(k * ph) / k for k in range(1, 9))  # sawtooth-ish
    x *= np.clip(t / 0.003, 0, 1) * np.clip((1.0 - t) / 0.003, 0, 1)
    return alarm(x, 1.0)


def ann_heat():
    """Fuel temperature: a steady 684 Hz horn, 2.2 s on and 1.5 s ringing out in the room. 3.7 s."""
    t = t_of(3.7)
    x = horn(t, 684, [(1370, 120, 0.6), (2740, 200, 0.4)])
    x *= (1 + 0.08 * np.sin(2 * np.pi * 0.45 * t)) * gate(t, [(0, 2.2)], attack=0.01, release=0.04)
    return alarm(x, 3.7)


def ann_pressure():
    """Pressure high: a raspy 479 Hz horn, 1.3 s full then 1.1 s at half, fading. 2.4 s."""
    t = t_of(2.4)
    ph = 2 * np.pi * 479 * t
    x = np.sign(np.sin(ph)) * 0.8 + 0.4 * bandpass(noise(2.4)[:len(t)], 2150, 2450)
    level = np.where(t < 1.3, 1.0, 0.45 * np.exp(-(t - 1.3) / 0.9))
    x *= level * gate(t, [(0, 2.38)], attack=0.008)
    return alarm(x, 2.4)


def ann_chime():
    """A status window: a plain tone generator, about 1 kHz, 0.57 s on and 0.43 s off. 1 s."""
    t = t_of(1.0)
    x = np.sin(2 * np.pi * 1006 * t) * (0.6 + 0.4 * np.sin(2 * np.pi * 129 * t))
    x *= gate(t, [(0, 0.57)], attack=0.004, release=0.006)
    return alarm(x, 1.0) * 0.7

if __name__ == '__main__':
    save('reactor_explosion', reactor_explosion())
    save('reactor_rupture', reactor_rupture())
    save('alarm_klaxon', klaxon())
    save('alarm_siren', siren())
    save('alarm_buzzer', buzzer())
    save('alarm_bell', bell())
    save('alarm_whoop', whoop())
    save('locator_beep', locator_beep())

    for name in ('scram', 'breach', 'heat', 'pressure', 'water', 'pump', 'surge', 'chime'):
        save('annunciator_' + name, globals()['ann_' + name]())

"""Synthesises the mod's explosion and alarm sounds as mono Ogg Vorbis files.

Everything is made from sine waves and filtered noise, so there is nothing to license. The
alarms are exact whole cycles so they loop without a click. Needs numpy, scipy and ffmpeg.
"""
import os
import subprocess
import tempfile

import numpy as np
from scipy.io import wavfile
from scipy.signal import butter, fftconvolve, sosfilt

RATE = 44100
OUT = 'src/main/resources/assets/criticality/sounds/'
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

# The reactor blast has its own noise source, so the alarms below come out the same as before
brng = np.random.default_rng(1986_04_26)


def bnoise(seconds):
    return brng.standard_normal(int(seconds * RATE))


def env(t, attack, decay, start=0.0):
    """Rises over attack seconds from start, then dies away with time constant decay."""
    s = np.clip(t - start, 0, None)
    return (t >= start) * (1 - np.exp(-s / max(attack, 1e-4))) * np.exp(-s / decay)


def wobble(length, hz, depth):
    """A slow random swell, for rumble that rolls instead of holding still."""
    w = lowpass(bnoise(length), hz, 2)
    return 1 + depth * w / (np.max(np.abs(w)) + 1e-9)


def blast_core(length, crack=1.0, booms=((1.2, 0.8), (2.3, 0.6), (3.8, 0.45), (5.6, 0.3)), body_size=4.0,
               sub_size=9.0, sub_decay=5.0):
    t = t_of(length)
    crack_ = highpass(bnoise(length), 1200) * env(t, 0.0005, 0.03) * crack
    slam = bandpass(bnoise(length), 150, 900) * env(t, 0.001, 0.12) * 1.5 * crack
    body = lowpass(bnoise(length), 160) * env(t, 0.004, 1.4) * body_size
    thump = sweep(t, 62, 22, 0.5) * env(t, 0.002, 1.6) * 1.8
    sub = lowpass(bnoise(length), 55, 2) * env(t, 0.35, sub_decay) * wobble(length, 1.2, 0.6) * sub_size
    after = np.zeros_like(t)
    for start, size in booms:
        after += lowpass(bnoise(length), 110) * env(t, 0.03, 0.55, start) * size * 4.0
    return t, crack_ + slam + body + thump + sub + after


def reactor_explosion():
    """The core going up, close by: a slam, a heavy body that dies over a second or two, and under
    it a sub-bass roll that keeps going for several seconds with after-booms, as the building and
    the ground answer. What comes down after is heavy: dull thuds, no bright crackle."""
    length = 11.0
    # The core going: a hit, a second one bigger still as the hall comes apart, then bumps down a long decay
    t, x = blast_core(length, crack=0.6, body_size=5.5,
                      booms=((0.3, 1.1), (0.9, 1.6), (1.7, 0.8), (2.9, 0.6), (4.3, 0.45), (5.9, 0.3), (8.2, 0.35)))
    falls = np.zeros_like(t)
    for _ in range(45):
        at = 0.6 + brng.exponential(1.8)
        if at > length - 0.5: continue
        falls += lowpass(bnoise(length), 140 + brng.random() * 160) * env(t, 0.004, 0.06 + brng.random() * 0.12, at) * brng.random()
    x += falls * 1.2
    x = x + 0.25 * highpass(np.tanh(lowpass(x, 120) * 3), 70)  # overtones, so small speakers carry the bass
    return fade(loud(lowpass(x, 2500, 4), drive=6.3), 0.0005, 1.5)


def reactor_explosion_small():
    """A small reactor going up: still a slam, but tighter and brighter, less ground under it, and it
    is over in a few seconds, with only a couple of after-booms."""
    length = 6.5
    t, x = blast_core(length, crack=0.8, body_size=3.2, sub_size=5.0, sub_decay=2.4,
                      booms=((0.25, 0.9), (0.75, 1.0), (1.5, 0.45), (2.6, 0.25)))
    falls = np.zeros_like(t)
    for _ in range(20):
        at = 0.4 + brng.exponential(1.0)
        if at > length - 0.5: continue
        falls += lowpass(bnoise(length), 200 + brng.random() * 200) * env(t, 0.003, 0.05 + brng.random() * 0.08, at) * brng.random()
    x += falls
    x = x + 0.3 * highpass(np.tanh(lowpass(x, 160) * 3), 90)
    return fade(loud(lowpass(x, 3500, 4), drive=5.5), 0.0005, 1.2)


def reactor_explosion_large():
    """A big reactor going up: a deeper slam, a body that takes longer to die, the ground rolling on
    for most of fifteen seconds and booming back again and again as the hall and the land give."""
    length = 15.0
    t, x = blast_core(length, crack=0.5, body_size=7.5, sub_size=12.0, sub_decay=7.5,
                      booms=((0.3, 1.2), (1.0, 1.9), (1.9, 1.2), (3.1, 0.9), (4.6, 0.7), (6.3, 0.55),
                             (8.4, 0.5), (10.8, 0.4), (12.6, 0.25)))
    deep = sweep(t, 45, 16, 0.8) * env(t, 0.01, 2.5) * 2.5
    falls = np.zeros_like(t)
    for _ in range(70):
        at = 0.6 + brng.exponential(2.6)
        if at > length - 0.5: continue
        falls += lowpass(bnoise(length), 110 + brng.random() * 140) * env(t, 0.005, 0.08 + brng.random() * 0.15, at) * brng.random()
    x += deep + falls * 1.3
    x = x + 0.22 * highpass(np.tanh(lowpass(x, 100) * 3), 60)
    return fade(loud(lowpass(x, 1900, 4), drive=6.3), 0.0005, 2.0)


# The far blast was approved as first made, after reactor_explosion's first version had drawn from
# brng; regenerating it now gives the same sound from different noise.
def reactor_explosion_far():
    """The same blast heard from hundreds of blocks off: the crack is gone, the attack is soft,
    and what is left is a dark rolling thunder that comes back off the land a few times."""
    length = 13.0
    t, x = blast_core(length, crack=0.0)
    x = lowpass(x, 220, 2)
    out = x.copy()
    for delay, gain, cut in ((0.45, 0.55, 180), (1.3, 0.42, 150), (2.4, 0.3, 120), (3.7, 0.2, 100)):
        n = int(delay * RATE)
        out[n:] += lowpass(x[:-n], cut, 2) * gain
    out *= np.clip(t / 0.06, 0, 1)
    out = out + 0.3 * highpass(np.tanh(out / (np.max(np.abs(out)) + 1e-9) * 4), 60)
    return fade(loud(lowpass(out, 900, 2), drive=2.0), 0.0005, 2.0)


def reactor_prelude():
    """The three seconds before, all noise and no tones: the ground rumbling louder, the steam
    roaring up, and the vessel's steel knocking and creaking, faster and harder until it gives."""
    length = 3.1
    t = t_of(length)
    grow = (t / length) ** 2
    rumble = lowpass(bnoise(length), 60, 2) * wobble(length, 4, 0.7) * (0.2 + grow) * 7.0
    roar = bandpass(bnoise(length), 120, 1400) * wobble(length, 6, 0.4) * grow ** 1.5 * 0.9
    knocks = np.zeros_like(t)
    at = 0.25
    while at < length - 0.08:
        k = at / length
        knocks += lowpass(bnoise(length), 180) * env(t, 0.002, 0.05 + 0.05 * brng.random(), at) * (0.4 + 1.2 * k) * 3
        at += (0.55 - 0.45 * k) * (0.6 + 0.8 * brng.random())
    creaks = np.zeros_like(t)
    for _ in range(9):
        at = brng.random() * (length - 0.4)
        f = brng.choice([210, 260, 330, 410])
        creaks += bandpass(bnoise(length), f * 0.9, f * 1.1) * env(t, 0.05, 0.12 + 0.2 * brng.random(), at) * (0.3 + grow) * 2.5
    x = rumble + roar + knocks + creaks
    return fade(loud(lowpass(x, 3000, 4), drive=1.8) * 0.9, 0.25, 0.04)


def reactor_steam_burst(size=1.0):
    """A meltdown's first explosion and what follows it, up to the core going (1.4 s, the blast lands
    at its end): the steam bursting the vessel at once, out of the prelude's rumble with no gap; it
    dies away with a smaller second bump into a low quiet; then a fifth of a second of air drawn in,
    a rising uuuUUP, cut off by the blast itself."""
    length = 1.4
    t = t_of(length)
    # size: 1 for a middling reactor; smaller is higher, tighter and lighter, bigger deeper and longer
    thump = sweep(t, 95 / size ** 0.5, 32 / size ** 0.5, 0.5) * env(t, 0.002, 0.13 * size ** 0.5) * 2.2 * size ** 0.5
    body = lowpass(bnoise(length), 500 / size ** 0.5) * env(t, 0.002, 0.11 * size ** 0.5) * 3.0
    steam = bandpass(bnoise(length), 700, 3500) * env(t, 0.004, 0.25 * size) * 0.6
    bump = lowpass(bnoise(length), 300 / size ** 0.5) * env(t, 0.02, 0.1 * size ** 0.5, 0.3) * 6.0 * min(1.2, size)
    floor = lowpass(bnoise(length), 90, 2) * 0.6 * size * np.exp(-t / (0.9 * size ** 0.3))
    # The rush brightens as it rises, its cutoff swept up through four bands: uuuUUP, without a tone
    c = np.clip((t - 1.05) / 0.35, 0, 1)
    bands = [lowpass(bnoise(length), hz) for hz in (120, 250, 500, 1000)]
    pos = c * 3
    charge = sum(b * np.clip(1 - np.abs(pos - k), 0, 1) for k, b in enumerate(bands)) * c ** 2 * 5.0 * size ** 0.3
    x = thump + body + steam + bump + floor + charge
    return fade(loud(lowpass(x, 4000, 2), drive=2.2), 0.001, 0.002)


def reactor_rupture(length=6.0, size=1.0):
    """The vessel bursting on its steam: a boom, a roaring jet of steam, and the metal groaning."""
    t = t_of(length)
    s = size ** 0.5
    boom = sweep(t, 70 / s, 25 / s, 0.5) * np.exp(-t / (0.5 * s)) + lowpass(noise(length), 220 / s) * np.exp(-t / (0.35 * s)) * 2.5
    crack = highpass(noise(length), 2000) * np.exp(-t / 0.02) * 0.7
    jet = bandpass(noise(length), 900, 7000) * (1 - np.exp(-t / 0.03)) * np.exp(-t / (2.2 * size)) * 0.9
    roar = lowpass(noise(length), 400 / s) * np.exp(-t / (2.5 * size)) * 1.5
    groan = np.zeros_like(t)
    for start, f0, f1 in ((0.6 * size, 260 / s, 120 / s), (1.6 * size, 190 / s, 90 / s)):
        s = (t >= start)
        tt = np.where(s, t - start, 0) + 1e-6
        tone = np.sin(2 * np.pi * np.cumsum(np.where(s, f0 + (f1 - f0) * np.minimum(tt / 1.2, 1), 0)) / RATE)
        groan += tone * s * np.exp(-tt / 0.6) * (0.5 + 0.5 * np.sin(2 * np.pi * 9 * tt)) * 0.35
    x = boom * 1.4 + crack + jet + roar + groan
    return fade(loud(x, drive=2.0), 0.0005, 0.8)


def reactor_steam_burst_small(): return reactor_steam_burst(0.55)
def reactor_steam_burst_large(): return reactor_steam_burst(1.7)
def reactor_rupture_small(): return reactor_rupture(4.0, 0.6)
def reactor_rupture_large(): return reactor_rupture(8.5, 1.6)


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
    tail = np.concatenate([fftconvolve(x, ir), [0.0]])[:len(x) + n]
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


# ── Annunciator tones, second set: the hardware itself ─────────────────────────
#
# What stands in a real control room: vibrating horns, buzzers, electric bells and plain tone
# modules, told apart by pitch and rhythm. The horns and buzzers are a steel diaphragm pulled by a
# coil on the mains and slamming into its stop, worked out step by step; the bells a clapper striking
# all the modes of a gong. They go through the same old loudspeaker as the first eight.

MAINS = 60


def diaphragm(seconds, natural, gap, damping, bias=0.0, wobble=0.004):
    """The acceleration of a diaphragm pulled twice every cycle of the mains, hitting its stop at gap."""
    step, n = 1 / (2 * RATE), int(seconds * RATE) * 2
    drift = 1 + wobble * lowpass(rng.standard_normal(n), 6, 2) * 40
    pull = np.sin(np.pi * 2 * MAINS * np.arange(n) * step) ** 2 * drift + bias * np.sin(2 * np.pi * MAINS * np.arange(n) * step)
    w2, c, stop = (2 * np.pi * natural) ** 2, 2 * damping * 2 * np.pi * natural, (2 * np.pi * 2600) ** 2
    x = v = 0.0
    out = np.empty(n)
    for i in range(n):
        a = w2 * (pull[i] - x) - c * v
        if x > gap: a -= stop * (x - gap) + 2500 * v
        v += a * step
        x += v * step
        out[i] = a
    return lowpass(out / np.std(out), 12000)[::2]


def modes(x, partials, seconds):
    """x through a body that rings: (Hz, strength, seconds to die down) each, split in two as no casting is even."""
    t = t_of(seconds)
    ir = np.zeros_like(t)
    for f, a, d in partials:
        for g, half in ((f * 0.9988, 0.6), (f * 1.0011, 0.4)):
            ir += half * a * np.exp(-t / d) * np.sin(2 * np.pi * g * t + rng.random() * 6.28)
    return fftconvolve(x, ir)


def announced(x, level=0.9, wet=0.35, t60=0.7):
    """x, one exact turn of a loop, through the old loudspeaker and the room, with its own end still ringing at the start."""
    n = len(x)
    y = room(speaker(np.tile(x, 3)), wet, t60)[n:2 * n]
    return loud(y, drive=1.2) * level


def unbroken(make, seconds, seam=0.12):
    """One turn of a sound without a pause: the end is blended into what came before the start."""
    n, k = int(seconds * RATE), int(seam * RATE)
    y = make(seconds + 0.8)[int(0.6 * RATE):][:n + k]
    ramp = np.linspace(0, 1, k)
    out = y[k:n + k].copy()
    out[-k:] = out[-k:] * np.sqrt(1 - ramp) + y[:k] * np.sqrt(ramp)
    return out


def big_horn(seconds):
    """A die-cast panel horn on 120 V: broad, hard and rasping."""
    x = diaphragm(seconds, 210, 0.42, 0.06, bias=0.05)
    return x * 0.25 + modes(x, ((495, 0.8, 0.004), (860, 1.0, 0.005), (1420, 0.9, 0.004), (2350, 0.8, 0.003), (3300, 0.4, 0.002)), 0.05)[:len(x)] * 0.05


def small_horn(seconds):
    """A smaller one, higher and thinner."""
    x = diaphragm(seconds, 330, 0.3, 0.05, bias=0.12)
    return x * 0.15 + modes(x, ((980, 0.8, 0.004), (1730, 1.0, 0.005), (2680, 0.9, 0.003), (3900, 0.4, 0.002)), 0.05)[:len(x)] * 0.05


def panel_buzzer(seconds):
    """A buzzer screwed to the back of the panel: the whole sheet of steel hums with it."""
    x = diaphragm(seconds, 150, 0.6, 0.12, bias=0.3)
    return lowpass(x, 2600, 2) * 0.5 + modes(x, ((240, 1.0, 0.03), (361, 0.8, 0.025), (610, 0.6, 0.015), (1130, 0.4, 0.008)), 0.12)[:len(x)] * 0.02


def clapper(seconds, on, rate, partials, ring=1.6, unevenness=0.05):
    """An electric bell: strikes rate times a second for as long as it is on, none quite like another."""
    x = np.zeros(int(seconds * RATE))
    for start, length in on:
        at = start
        while at < start + length:
            i = int(at * RATE)
            hit = np.hanning(int(0.0005 * RATE)) * (1 + 0.25 * rng.standard_normal())
            if i + len(hit) < len(x): x[i:i + len(hit)] += hit
            at += (1 + unevenness * rng.standard_normal()) / rate
    # The clapper and its armature are heard as well as the gong
    knock = bandpass(x + 0.3 * x * rng.standard_normal(len(x)), 700, 3000)
    return modes(x, partials, ring)[:len(x) + int(ring * RATE)] + 3 * np.concatenate([knock, np.zeros(int(ring * RATE) - 1)])


def module(t, f, spans, edge=0.003):
    """A solid-state tone module: a square wave through a small cone."""
    ph = 2 * np.pi * f * t
    x = np.tanh(3 * np.sin(ph)) + 0.12 * np.sin(2 * ph)
    x = x * gate(t, spans, attack=edge, release=edge * 2)
    return 0.5 * x + 0.6 * bandpass(x, 700, 1500) + 0.35 * bandpass(x, 2200, 3200)


def ann_turbine():
    """Turbine trip: a tone module trilling between two high notes, nine changes a second and no pause. 1.76 s."""
    t = t_of(1.76)
    f = np.where((t // 0.11).astype(int) % 2 == 0, 1390.0, 1110.0)
    ph = 2 * np.pi * np.cumsum(f) / RATE
    x = np.tanh(3 * np.sin(ph)) + 0.15 * np.sin(2 * ph)
    return announced(x * (0.9 + 0.1 * np.sin(2 * np.pi * 125 * t)), 0.75)


def ann_overspeed():
    """Loss of load: the big panel horn, broken up fast by a flasher. 2.4 s."""
    t = t_of(2.4)
    return announced(big_horn(2.4) * gate(t, [(k * 0.6, 0.34) for k in range(4)], attack=0.012, release=0.03))


def ann_valve():
    """Steam let out: a small horn, one second on and one off. 2 s."""
    return announced(small_horn(2.0) * gate(t_of(2.0), [(0, 1.0)], attack=0.01, release=0.025), 0.85)


def ann_rod():
    """Rod trouble: a small, dry bell, ringing in bursts. 2 s."""
    x = clapper(2.0, [(0, 0.9)], 17, ((1480, 1.0, 0.22), (2230, 0.5, 0.15), (3890, 0.6, 0.12), (5600, 0.25, 0.06)), 1.0)
    return announced(wrap(x, 2 * RATE), 0.85)


def ann_electric():
    """Electricity: the panel buzzer, without a break. 3 s."""
    return announced(unbroken(panel_buzzer, 3.0), 0.8, wet=0.25)


def ann_bypass():
    """The trip chain is open or bypassed: a tone module by turns at 800 and 640 Hz. 2 s."""
    t = t_of(2.0)
    return announced(module(t, 800, [(0, 0.5), (1.0, 0.5)]) + module(t, 640, [(0.5, 0.5), (1.5, 0.5)]), 0.75)


def ann_level():
    """Reactor level low: a plain 560 Hz horn, two pulls and a wait. 1.9 s."""
    t = t_of(1.9)
    x = horn(t, 560, [(1120, 110, 0.6), (2240, 180, 0.4)])
    return announced(x * gate(t, [(0, 0.3), (0.45, 0.5)], attack=0.01, release=0.03))


def ann_exhaust():
    """Exhaust backing up: the panel buzzer in two short pulls. 2.2 s."""
    return announced(panel_buzzer(2.2) * gate(t_of(2.2), [(0, 0.4), (0.6, 0.4)], attack=0.015, release=0.04), 0.85, wet=0.25)


def ann_signal():
    """Nothing on the line: a rough tone, short and quick, two and a half times a second. 2 s."""
    t = t_of(2.0)
    x = np.sign(np.sin(2 * np.pi * 370 * t)) * (0.7 + 0.3 * np.sign(np.sin(2 * np.pi * 55 * t)))
    return announced(x * gate(t, [(k * 0.4, 0.17) for k in range(5)], attack=0.004, release=0.008), 0.65)


NEW_TONES = ('turbine', 'overspeed', 'valve', 'rod', 'electric', 'bypass', 'level', 'exhaust', 'signal')

# ── The Reactor Trip Breaker: an old, rusty switchgear cabinet ──────────────────

krng = np.random.default_rng(1954)


def knoise(seconds):
    return krng.standard_normal(int(seconds * RATE))


def clang(t, at, modes, decay, size=1.0):
    """Struck steel at a time: a few inharmonic ringing modes, each a little off pitch, dying fast."""
    s = np.clip(t - at, 0, None)
    on = t >= at
    x = np.zeros_like(t)
    for i, f in enumerate(modes):
        f *= 1 + 0.02 * krng.standard_normal()
        x += np.sin(2 * np.pi * f * s + krng.random() * 6) * np.exp(-s / (decay / (1 + 0.6 * i))) / (1 + i * 0.7)
    return x * on * size


def rattle(t, at, count, spread, size):
    """Loose parts knocking about after a blow, fewer and softer as they settle."""
    x = np.zeros_like(t)
    when = at
    for i in range(count):
        when += spread * (0.4 + krng.random()) / (1 + 0.3 * i)
        hit = bandpass(knoise(t[-1] + 0.01)[:len(t)], 900, 3500) * env(t, 0.0005, 0.008, when)
        x += hit * size * (0.85 ** i) * (0.5 + krng.random())
    return x


def trip_breaker_trip():
    """The breaker tripping open: the latch snaps, the contacts slam apart on their spring with a
    heavy clunk, the cabinet rings dull, and loose rusty parts rattle as it settles."""
    t = t_of(0.9)
    snap = highpass(knoise(0.9), 2500) * env(t, 0.0003, 0.006) * 0.8
    thump = sweep(t, 110, 45, 0.4) * env(t, 0.001, 0.07, 0.012) * 1.6
    body = clang(t, 0.012, (170, 410, 860, 1530, 2380), 0.16)
    spring = np.sin(2 * np.pi * (310 + 6 * np.sin(2 * np.pi * 23 * t)) * t) * env(t, 0.003, 0.22, 0.02) * 0.25
    grit = bandpass(knoise(0.9), 300, 2500) * env(t, 0.002, 0.05, 0.012) * 0.6
    x = snap + thump + body + spring + grit + rattle(t, 0.05, 6, 0.06, 0.5)
    return fade(loud(room(lowpass(x, 6000), 0.18, 0.4)[:len(t)], drive=1.6), 0.0005, 0.15)


def trip_breaker_charge():
    """Winding the closing spring by its handle, a second: a ratchet clicking faster and the
    spring creaking tighter under it."""
    t = t_of(1.0)
    clicks = np.zeros_like(t)
    at, gap = 0.04, 0.11
    while at < 0.95:
        clicks += bandpass(knoise(1.0), 1800, 4200) * env(t, 0.0003, 0.004, at) * 0.9
        clicks += clang(t, at, (2300, 3700), 0.012, 0.25)
        at += gap
        gap *= 0.9
    tight = np.clip(t / 0.95, 0, 1)
    creak = bandpass(knoise(1.0), 500 + 500 * tight.mean(), 1300) * (0.3 + 0.7 * tight) * 0.35
    creak *= 0.6 + 0.4 * np.abs(np.sin(2 * np.pi * (7 + 9 * tight) * t))
    groan = np.sin(2 * np.pi * np.cumsum(140 + 90 * tight) / RATE) * 0.12 * tight * (0.7 + 0.3 * np.sin(2 * np.pi * 13 * t))
    x = clicks + creak + groan
    return fade(loud(room(x, 0.15, 0.3)[:len(t)], drive=1.3) * 0.8, 0.005, 0.03)


def trip_breaker_close():
    """The spring let go: the contacts slam shut, a heavy dull clunk, the latch catching a moment
    later, and the cabinet ringing on a little."""
    t = t_of(0.8)
    thump = sweep(t, 85, 38, 0.4) * env(t, 0.001, 0.09) * 2.0
    body = clang(t, 0.0, (140, 330, 720, 1290, 2050), 0.22)
    latch = highpass(knoise(0.8), 2000) * env(t, 0.0003, 0.005, 0.045) * 0.5 + clang(t, 0.045, (1900, 3100), 0.03, 0.4)
    grit = bandpass(knoise(0.8), 250, 2000) * env(t, 0.002, 0.06) * 0.7
    x = thump + body + latch + grit + rattle(t, 0.07, 4, 0.05, 0.35)
    return fade(loud(room(lowpass(x, 5500), 0.2, 0.45)[:len(t)], drive=1.7), 0.0005, 0.15)


# ── Panel controls: small, worn switchgear on a steel desk ──────────────────────

crng = np.random.default_rng(1979)


def cnoise(seconds):
    return crng.standard_normal(int(seconds * RATE))


def detent(t, at, size=1.0, ring=(1450, 2900, 4300)):
    """One worn detent: a gritty click and a short tinny ring of the plate around it."""
    click = bandpass(cnoise(t[-1] + 0.01)[:len(t)], 1500, 6000) * env(t, 0.0002, 0.004, at)
    return (click + clang(t, at, ring, 0.02, 0.45)) * size


# Real switchgear, as close to a recording as synthesis gets: each part is a bank of damped
# resonances (the modes of a steel latch, a cast handle, the desk plate) struck by a short
# impulse, with contact bounce, friction as stick-slip, and the small hard room around it. No
# swept sines, no drive: those are what make a sound read as a game.
from scipy.signal import lfilter

prng = np.random.default_rng(1957)


def resonate(x, modes):
    """Rings x through damped modes: (frequency, seconds to die away by 60 dB, gain)."""
    y = np.zeros_like(x)
    for f, t60, g in modes:
        f *= 1 + 0.015 * prng.standard_normal()
        r = 10 ** (-3 / (t60 * RATE))
        w = 2 * np.pi * f / RATE
        y += lfilter([(1 - r * r) * g], [1, -2 * r * np.cos(w), r * r], x)
    return y


def strike(n, at, width=0.0004, size=1.0, bright=1.0):
    """An impulse at a time: a burst of noise as long as the contact, softer for wider hits."""
    x = np.zeros(n)
    i, w = int(at * RATE), max(2, int(width * RATE))
    if i >= n: return x
    w = min(w, n - i)
    burst = prng.standard_normal(w) * np.hanning(w * 2)[w:] * bright + np.hanning(w) * (1.5 - min(bright, 1.0))
    x[i:i + w] = burst * size
    return x


def bounce(n, at, size, count=3, gap=0.0018, width=0.0002):
    """A hit and its contact bounce: a few smaller hits, closer and closer."""
    x = np.zeros(n)
    when, g = at, size
    for _ in range(count + 1):
        x += strike(n, when, width, g)
        when += gap * (0.6 + 0.8 * prng.random())
        gap *= 0.6
        g *= 0.35 + 0.2 * prng.random()
    return x


def stick_slip(n, start, length, rate, size, jitter=0.45):
    """Friction: the part sticks and slips, a train of tiny hits at a wandering rate."""
    x = np.zeros(n)
    t = start
    while t < start + length:
        k = (t - start) / length
        x += strike(n, t, 0.00015, size * (0.4 + 0.6 * prng.random()) * np.sin(np.pi * k) ** 0.5)
        t += (1 + jitter * prng.standard_normal()) / rate if rate else length
        t = max(t, start) + 1e-4
    return x


# Modes, as (Hz, T60 s, gain). The desk plate is a thick steel panel, heavily damped by the
# instruments bolted to it; the latch parts are small hardened steel; handles are cast.
DESK = ((148, 0.09, 0.5), (233, 0.07, 0.45), (371, 0.05, 0.35), (522, 0.04, 0.3), (807, 0.03, 0.2), (1190, 0.02, 0.15))
LATCH = ((1730, 0.025, 0.6), (2860, 0.018, 0.5), (4110, 0.012, 0.4), (5980, 0.008, 0.3), (8300, 0.005, 0.2))
CAST = ((610, 0.04, 0.6), (1040, 0.03, 0.5), (1650, 0.02, 0.35), (2480, 0.012, 0.25))
BAKELITE = ((820, 0.012, 0.6), (1370, 0.009, 0.45), (2240, 0.006, 0.3), (3900, 0.004, 0.2))


def early(x, taps=((0.0031, 0.22), (0.0057, 0.16), (0.0089, 0.12), (0.0127, 0.08)), tail=0.03, t60=0.25):
    """The hard room close by: a few early reflections off desk and walls and a faint short tail,
    the dull ones darker."""
    n = len(x)
    y = x.copy()
    for d, g in taps:
        k = int(d * RATE)
        y[k:] += lowpass(x, 6000, 2)[:n - k] * g
    m = int(t60 * RATE)
    ir = prng.standard_normal(m) * np.exp(-6.9 * np.arange(m) / m)
    y += lowpass(np.convolve(x, ir)[:n], 4500, 2) * tail
    return y


def finish(x, peak=0.8):
    """Gentle tone of a real close microphone: rolled off past 12 kHz, under 60 Hz, peaked to size."""
    x = highpass(lowpass(early(x), 12000, 2), 60, 2)
    return fade(x * peak / (np.max(np.abs(x)) + 1e-9), 0.0003, 0.03)


def control_lever(v=0):
    """The speed lever pulled a notch: the handle drags its spring-loaded pawl over the steel
    quadrant, the pawl drops into the next notch with a solid clack that the desk carries, and
    rattles once in its slot."""
    n = int(0.4 * RATE)
    at = 0.075 + 0.012 * prng.random()
    drag = resonate(stick_slip(n, 0.008, at - 0.012, 240 + 60 * prng.random(), 0.05), LATCH[:3] + ((980, 0.01, 0.4),))
    clack = bounce(n, at, 1.0, 3, 0.0022, 0.00035)
    x = drag + resonate(clack, LATCH) * 0.8 + resonate(clack, CAST) * 0.9 + resonate(clack, DESK) * 1.4
    x += resonate(strike(n, at + 0.019 + 0.006 * prng.random(), 0.0003, 0.18), LATCH[:3])
    return finish(x, 0.82)


def control_switch(v=0):
    """A heavy control switch thrown: the grip turns against its cam spring, goes over centre,
    the rotor snaps to its stop with a deep chunk and the contact fingers close a few ms later."""
    n = int(0.42 * RATE)
    at = 0.06 + 0.012 * prng.random()
    wind = resonate(stick_slip(n, 0.01, at - 0.015, 110, 0.03), CAST[:2] + ((420, 0.02, 0.4),))
    release = strike(n, at, 0.00012, 0.6)
    chunk = bounce(n, at + 0.0035, 1.0, 2, 0.003, 0.0006)
    contacts = bounce(n, at + 0.011 + 0.003 * prng.random(), 0.25, 4, 0.0012, 0.0001)
    x = wind + resonate(release, LATCH) * 0.7 + resonate(chunk, CAST) * 1.2 + resonate(chunk, DESK) * 1.8
    x += resonate(contacts, ((3300, 0.006, 0.6), (5100, 0.004, 0.5), (7400, 0.003, 0.3)))
    return finish(x, 0.85)


def control_knob(v=0):
    """A spring-return rotary switch turned and let go: the cam roller clicks over two detents,
    then the spring takes it home with one lighter click and a faint buzz of the spring."""
    n = int(0.45 * RATE)
    x = np.zeros(n)
    t0 = 0.01 + 0.01 * prng.random()
    for i, g in enumerate((1.0, 0.75)):
        hit = bounce(n, t0 + i * (0.045 + 0.012 * prng.random()), g, 2, 0.0012, 0.0002)
        x += resonate(hit, LATCH) * 0.7 + resonate(hit, BAKELITE) * 0.8 + resonate(hit, DESK) * 0.6
    back = 0.2 + 0.03 * prng.random()
    hit = bounce(n, back, 0.55, 2, 0.001, 0.00015)
    x += resonate(hit, LATCH) * 0.6 + resonate(hit, BAKELITE) * 0.6 + resonate(hit, DESK) * 0.4
    x += resonate(strike(n, back, 0.0002, 0.06), ((2630, 0.12, 0.5), (3970, 0.08, 0.4)))
    x += resonate(stick_slip(n, 0.0, 0.12, 300, 0.012), BAKELITE[:2])
    return finish(x, 0.75)


def control_button(v=0):
    """A heavy-duty oil-tight push button: the cap thumped down its travel, the contact block
    clicking behind the panel, and a moment later the spring pushing it back out."""
    n = int(0.34 * RATE)
    press = 0.008
    cap = strike(n, press, 0.0016, 1.0, 0.3)
    block = bounce(n, press + 0.004 + 0.002 * prng.random(), 0.45, 2, 0.0012, 0.0002)
    x = resonate(cap, BAKELITE) * 1.4 + resonate(cap, DESK) * 0.9 + resonate(block, LATCH) * 1.0
    rel = 0.15 + 0.05 * prng.random()
    up = strike(n, rel, 0.0011, 0.5, 0.4)
    block = bounce(n, rel + 0.002, 0.3, 2, 0.001, 0.00015)
    x += resonate(up, BAKELITE) * 1.0 + resonate(up, DESK) * 0.5 + resonate(block, LATCH) * 0.8
    return finish(x, 0.8)


def valve_handwheel(v=0):
    """A tenth of a turn on a big valve's handwheel by hand: the hands taking the cast rim, the
    slack in the stem nut knocking out, then the packing gland groaning as the stem turns in it,
    the thread grinding, and the iron body and the pipe answering low."""
    length = 0.85
    n = int(length * RATE)
    t = t_of(length)
    body = ((92, 0.35, 0.6), (187, 0.25, 0.5), (311, 0.18, 0.4), (468, 0.12, 0.3), (705, 0.08, 0.2))
    grab = strike(n, 0.01, 0.003, 0.12, 0.2)
    x = resonate(grab, CAST) * 0.5 + resonate(grab, body) * 0.5
    knock = 0.09 + 0.03 * prng.random()
    slack = bounce(n, knock, 1.0, 2, 0.004, 0.0008)
    x += resonate(slack, CAST) * 0.7 + resonate(slack, body) * 1.6
    # The gland: stick-slip whose rate wanders, ringing the stem and gland follower
    start, span = knock + 0.03, 0.55 + 0.1 * prng.random()
    rate = 55 + 25 * prng.random()
    groan = stick_slip(n, start, span, rate, 0.9, 0.25)
    x += resonate(groan, ((rate * 4.1, 0.05, 0.6), (rate * 7.3, 0.03, 0.45), (640, 0.04, 0.4), (1180, 0.025, 0.3))) * 1.6
    x += resonate(groan, body) * 0.6
    grind = bandpass(prng.standard_normal(n), 1800, 6500) * 0.06 * env(t, 0.05, 0.25, start) * (0.6 + 0.4 * np.abs(np.sin(2 * np.pi * 7 * t)))
    x += grind
    stop = start + span
    x += resonate(strike(n, min(stop, length - 0.05), 0.0012, 0.2, 0.4), body) * 0.6
    return finish(x, 0.85)


VARIANTS = 3


def valve_motor():
    """A second of the valve's old gear motor: a worn mains hum with its harmonics wobbling, the
    gear teeth knocking through the reduction box, and grit in the stem threads. Played back to
    back while the valve strokes, so it starts and ends at full run."""
    t = t_of(1.0)
    wob = 1 + 0.012 * np.sin(2 * np.pi * 3.3 * t)
    hum = sum(np.sin(2 * np.pi * 100 * k * np.cumsum(wob) / RATE + k) / k for k in range(1, 7)) * 0.35
    teeth = np.zeros_like(t)
    for i in range(int(1.0 * 37)):
        at = i / 37 + 0.002 * crng.standard_normal()
        teeth += clang(t, at, (1900, 3300), 0.006, 0.18 + 0.1 * crng.random())
    grit = bandpass(cnoise(1.0), 2500, 7000) * 0.12 * (0.6 + 0.4 * np.abs(np.sin(2 * np.pi * 9 * t)))
    knock = sum(sweep(t, 90, 60, 0.5) * env(t, 0.001, 0.02, at) * 0.25 for at in (0.13, 0.63))
    x = bandpass(hum, 80, 3000) + teeth + grit + knock
    return fade(loud(room(x, 0.1, 0.25)[:len(t)], drive=2.2) * 0.8, 0.01, 0.01)


def steam_vent():
    """A loop of steam roaring out of a short stack: a broad rushing hiss, the stack's own throaty
    resonances under it, and the flutter of the jet tearing at the lip. Its end is blended into
    its start, so it loops without a seam."""
    length, blend = 3.0, 0.4
    t = t_of(length + blend)
    n = cnoise(length + blend)
    hiss = highpass(n, 1800) * 0.9
    roar = lowpass(cnoise(length + blend), 900) * 1.4
    flutter = 0.75 + 0.25 * np.abs(lowpass(cnoise(length + blend), 18))
    flutter /= flutter.max()
    stack = sum(bandpass(cnoise(length + blend), f * 0.94, f * 1.06) * g for f, g in ((180, 1.0), (410, 0.6), (690, 0.35)))
    rumble = lowpass(cnoise(length + blend), 120) * 1.5
    x = (hiss + roar + stack * 0.8) * (0.7 + 0.3 * flutter) + rumble
    x = loud(room(x, 0.08, 0.3)[:len(t)], drive=2.0)
    nb = int(blend * RATE)
    out = x[:int(length * RATE)].copy()
    ramp = np.linspace(0, 1, nb)
    out[:nb] = out[:nb] * ramp + x[-nb:] * (1 - ramp)
    return out * 0.9


def pump_motor():
    """A loop of a big pump motor at full speed, heard close by: the 100 Hz magnetic hum of a mains
    machine with its harmonics beating slowly, the whine of the rotor slots, the rush of its
    cooling fan, a little bearing rumble, and under it all the water churning through the pump.
    Every tone makes whole cycles in the loop and the noise is blended end to start, so it loops
    without a seam; the game lowers its pitch and volume with the speed."""
    length, blend = 4.0, 0.5
    t = t_of(length + blend)
    mrng = np.random.default_rng(1963)
    mn = lambda: mrng.standard_normal(len(t))
    # Hum: 100 Hz and harmonics, the odd ones weaker, two lines a quarter hertz apart to beat
    hum = sum(np.sin(2 * np.pi * f * t + mrng.random() * 6) * g
              for f, g in ((100, 1.0), (100.25, 0.35), (200, 0.55), (300, 0.3), (400, 0.18), (600, 0.08)))
    # Rotor slot whine, a little rough
    whine = (np.sin(2 * np.pi * 1180 * t) * 0.10 + np.sin(2 * np.pi * 2360 * t) * 0.05) * (0.8 + 0.2 * np.sin(2 * np.pi * 0.5 * t))
    fan = bandpass(mn(), 250, 2200) * 0.25 * (0.9 + 0.1 * np.sin(2 * np.pi * 24.75 * t))
    bearing = lowpass(mn(), 90) * 0.9
    water = bandpass(mn(), 80, 700) * 0.55
    x = hum * 0.55 + whine + fan + bearing + water
    x = room(lowpass(x, 7000), 0.12, 0.5)[:len(t)]
    nb = int(blend * RATE)
    out = x[:int(length * RATE)].copy()
    ramp = np.linspace(0, 1, nb)
    out[:nb] = out[:nb] * ramp + x[int(length * RATE):int(length * RATE) + nb] * (1 - ramp)
    out = out / (np.max(np.abs(out)) + 1e-9)
    return out * 0.8


def gas_centrifuge():
    """A loop of a row of gas centrifuges at full speed: many light rotors, each a hair off the
    others, so their tones beat slowly against one another. A soft, hollow drone through steel
    casings, with the vacuum pumps' rough hum below it and gas hissing faintly in the pipes. The
    game lowers its pitch with the speed."""
    length, blend = 6.0, 1.0
    t = t_of(length + blend)
    crng = np.random.default_rng(1940)
    x = np.zeros_like(t)
    # The offsets are sixths of a hertz, so every tone makes whole cycles in the loop
    for f, g in ((210, 0.7), (420, 1.0), (630, 0.28), (840, 0.12)):
        for off in (-4, -1, 0, 3, 5):
            x += np.sin(2 * np.pi * (f + off / 6) * t + crng.random() * 6) * g * (0.5 + 0.5 * crng.random())
    x /= np.std(x)
    hum = sum(np.sin(2 * np.pi * f * t + crng.random() * 6) * g for f, g in ((50, 0.7), (100, 1.0), (150, 0.4), (200, 0.3)))
    noise_ = lambda: crng.standard_normal(len(t))
    rough = bandpass(noise_(), 60, 320)
    gas = bandpass(noise_(), 700, 2600)
    x = x * 0.5 + hum / np.std(hum) * 0.4 + rough / np.std(rough) * 0.35 + gas / np.std(gas) * 0.09
    x = room(lowpass(x, 3000), 0.2, 0.6)[:len(t)]
    n, nb = int(length * RATE), int(blend * RATE)
    out = x[:n].copy()
    ramp = np.linspace(0, 1, nb)
    out[:nb] = out[:nb] * ramp + x[n:n + nb] * (1 - ramp)
    return out / (np.max(np.abs(out)) + 1e-9) * 0.7


def source_range_click():
    """One count through the source range monitor's tired little speaker: a sharp pop off the
    amplifier, rung through a small paper cone in a tin box, rattling a hair."""
    t = t_of(0.06)
    pop = np.zeros_like(t)
    pop[:int(0.0006 * RATE)] = 1.0
    pop[int(0.0006 * RATE):int(0.0012 * RATE)] = -0.6
    cone = bandpass(pop, 700, 4200) * 3 + sum(np.sin(2 * np.pi * f * t) * np.exp(-t / d) * g
                                              for f, d, g in ((1750, 0.006, 0.5), (3100, 0.003, 0.3), (950, 0.01, 0.25)))
    buzz = bandpass(cnoise(0.06), 2000, 5000) * env(t, 0.0002, 0.004) * 0.25
    x = np.tanh((cone + buzz) * 2.5)
    return fade(loud(x, drive=1.8) * 0.8, 0.0001, 0.01)


def source_range_demo():
    """Not used by the game: twenty seconds of the speaker as a reactor goes from shut down to
    critical and climbs, the counts at random as the game plays them, to hear it in one go."""
    click = source_range_click()
    total = 20.0
    x = np.zeros(int(total * RATE) + len(click))
    rng_ = np.random.default_rng(7)
    t, dt = 0.0, 0.05
    while t < total:
        # Counts a second: 2 shut down, then rising like a rod pull, then a slow climb past critical
        cps = 2.0 * 10 ** (min(t, 12) / 4.0) * (10 ** ((t - 12) / 6.0) if t > 12 else 1.0)
        rate = min(60.0, 1.1 * cps ** 0.55)
        for _ in range(rng_.poisson(rate * dt)):
            at = int((t + rng_.random() * dt) * RATE)
            g = 0.45 * (0.92 + rng_.random() * 0.16)
            x[at:at + len(click)] += click * g
        t += dt
    return x[:int(total * RATE)] / max(1.0, np.max(np.abs(x)))


# ── Big turbine ───────────────────────────────────────────────────────────────

trng = np.random.default_rng(1956)


def tnoise(seconds):
    return trng.standard_normal(int(seconds * RATE))


def blend_loop(x, length, blend):
    """Blends what runs past the loop's end back over its start, so it loops without a seam."""
    n, nb = int(length * RATE), int(blend * RATE)
    out = x[:n].copy()
    ramp = np.linspace(0, 1, nb)
    out[:nb] = out[:nb] * ramp + x[n:n + nb] * (1 - ramp)
    return out


def hall(x, wet=0.3, t60=1.4):
    """The turbine hall: a big, hard, concrete room with a long, dark tail."""
    n = int(t60 * RATE)
    ir = trng.standard_normal(n) * np.exp(-6.9 * np.arange(n) / n)
    ir = lowpass(ir, 2500)
    tail = np.convolve(x, ir)[:len(x)]
    return x + wet * tail / (np.max(np.abs(tail)) + 1e-9) * np.max(np.abs(x))


def turbine_roar():
    """A loop of a big steam turbine taking its steam, heard in its hall: the deep, broad roar of
    the steam tearing through the stages, churning slowly, a duller rush over it from the inlet
    valves, the rotor's own turning at 50 Hz and the generator's 100 Hz hum faint underneath. The
    game sets its loudness by the steam going through."""
    length, blend = 6.0, 1.0
    t = t_of(length + blend)
    churn = np.abs(lowpass(tnoise(length + blend), 2.5))
    churn = 0.7 + 0.3 * churn / churn.max()
    bed = lowpass(tnoise(length + blend), 160, 2) * 3.0
    body = bandpass(tnoise(length + blend), 140, 900) * 1.0 * churn
    rush = bandpass(tnoise(length + blend), 900, 4200) * 0.22 * (0.85 + 0.15 * churn)
    tones = sum(np.sin(2 * np.pi * f * t + trng.random() * 6) * g for f, g in ((50, 0.10), (100, 0.07), (150, 0.03), (200, 0.02)))
    x = bed + body + rush + tones * np.std(bed)
    x = hall(lowpass(x, 5000), 0.3, 1.4)
    out = blend_loop(x, length, blend)
    return out / (np.max(np.abs(out)) + 1e-9) * 0.85


def turbine_whine():
    """A loop of the rotor's whine at middling speed: the blades of each stage chopping past the
    stator vanes make a tone each, a little rough as the air over them is, the stages a few tones
    apart, with a faint harmonic. The game raises its pitch with the rotor's speed, so it sweeps up
    as the turbine runs up and slowly down for half a minute as it coasts. Every tone makes whole
    cycles in the loop."""
    length, blend = 4.0, 0.5
    t = t_of(length + blend)
    wob = 1 + 0.08 * np.sin(2 * np.pi * 0.5 * t) + 0.04 * np.sin(2 * np.pi * 1.25 * t + 1)
    x = np.zeros_like(t)
    for f, g in ((600, 0.4), (800, 1.0), (1040, 0.55), (1355, 0.3), (1600, 0.1)):
        tone = np.sin(2 * np.pi * f * t + trng.random() * 6) * 0.55
        rough = bandpass(tnoise(length + blend), f * 0.985, f * 1.015, 2)
        rough = rough / (np.std(rough) + 1e-9) * 0.3
        x += (tone + rough) * g
    x = lowpass(x * wob, 3200)
    x += bandpass(tnoise(length + blend), 300, 2500) * 0.06
    x = hall(x, 0.25, 1.2)
    out = blend_loop(x, length, blend)
    return out / (np.max(np.abs(out)) + 1e-9) * 0.7


def turbine_knock():
    """The rotor rolling over in its last slow turns: a heavy, dull knock through tons of steel,
    deep and short, with a faint ring of the casing and the hall after it."""
    n = int(1.4 * RATE)
    hit = np.zeros(n)
    w = int(0.006 * RATE)
    hit[int(0.01 * RATE):int(0.01 * RATE) + w] = np.hanning(w) + trng.standard_normal(w) * 0.15
    modes = ((46, 0.45, 1.0), (77, 0.35, 0.8), (128, 0.22, 0.5), (213, 0.12, 0.3), (517, 0.06, 0.12), (1190, 0.03, 0.05))
    y = np.zeros(n)
    for f, t60, g in modes:
        r = 10 ** (-3 / (t60 * RATE))
        wv = 2 * np.pi * f / RATE
        y += lfilter([(1 - r * r) * g], [1, -2 * r * np.cos(wv), r * r], hit)
    y = hall(lowpass(y, 2500), 0.3, 1.0)
    y = fade(y / (np.max(np.abs(y)) + 1e-9) * 0.9, 0.0005, 0.2)
    return y


def log_print(v=0):
    """A line on an old dot matrix printer: the head runs across and its pins hammer the ribbon in
    words, with the platen ringing under them, then the ratchet feeds the paper one line."""
    n = int(0.62 * RATE)
    pins, t, end = np.zeros(n), 0.012, 0.36 + 0.05 * prng.random()
    while t < end:
        word = min(end, t + 0.03 + 0.06 * prng.random())
        while t < word:
            if prng.random() < 0.85:
                pins += strike(n, t, 0.00025, 0.35 + 0.4 * prng.random())
            t += 0.0021 * (1 + 0.05 * prng.random())
        t += 0.006 + 0.008 * prng.random()
    x = resonate(pins, ((1180, 0.006, 0.7), (2350, 0.004, 0.6), (3900, 0.003, 0.35))) + resonate(pins, CAST[:2]) * 0.35 + resonate(pins, DESK[:4]) * 0.25
    for i in range(3):
        tooth = bounce(n, end + 0.05 + i * 0.024 + 0.003 * prng.random(), 0.9 - 0.15 * i, 2, 0.0011, 0.0002)
        x += (resonate(tooth, LATCH) * 0.6 + resonate(tooth, BAKELITE) * 0.7 + resonate(tooth, DESK) * 0.5) * 2.2
    return finish(lowpass(x, 5200), 0.7)


def save_variants(name):
    """Saves a few takes of a mechanical sound, name_1, name_2..., so no two presses are alike."""
    for v in range(1, VARIANTS + 1):
        save(f'{name}_{v}', globals()[name](v))


if __name__ == '__main__':
    import sys
    only = sys.argv[1:]
    if only:
        for name in only:
            if name in ('control_lever', 'control_switch', 'control_knob', 'control_button', 'valve_handwheel', 'log_print'):
                save_variants(name)
            else:
                save(name, globals()[name]())
        sys.exit()
    save('reactor_explosion', reactor_explosion())
    save('reactor_explosion_far', reactor_explosion_far())
    save('reactor_prelude', reactor_prelude())
    save('reactor_rupture', reactor_rupture())
    save('reactor_steam_burst', reactor_steam_burst())
    for name in ('trip_breaker_trip', 'trip_breaker_charge', 'trip_breaker_close'):
        save(name, globals()[name]())
    for name in ('reactor_explosion_small', 'reactor_explosion_large', 'reactor_steam_burst_small',
                 'reactor_steam_burst_large', 'reactor_rupture_small', 'reactor_rupture_large'):
        save(name, globals()[name]())
    save('alarm_klaxon', klaxon())
    save('alarm_siren', siren())
    save('alarm_buzzer', buzzer())
    save('alarm_bell', bell())
    save('alarm_whoop', whoop())
    save('locator_beep', locator_beep())

    for name in ('scram', 'breach', 'heat', 'pressure', 'water', 'pump', 'surge', 'chime'):
        save('annunciator_' + name, globals()['ann_' + name]())
    for name in NEW_TONES:
        save('annunciator_' + name, globals()['ann_' + name]())
    for name in ('control_lever', 'control_switch', 'control_knob', 'control_button', 'valve_handwheel', 'log_print'):
        save_variants(name)
    for name in ('valve_motor', 'steam_vent', 'pump_motor', 'gas_centrifuge'):
        save(name, globals()[name]())
    save('source_range_click', source_range_click())
    for name in ('turbine_roar', 'turbine_whine', 'turbine_knock'):
        save(name, globals()[name]())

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


def control_lever():
    """The speed lever moved a notch: dragged over its rough quadrant, then the detent drops in
    with a dull clack."""
    t = t_of(0.35)
    drag = bandpass(cnoise(0.35), 700, 2600) * env(t, 0.01, 0.04) * 0.25
    drag *= 0.6 + 0.4 * np.abs(np.sin(2 * np.pi * 60 * t))
    clack = detent(t, 0.05, 1.0, (620, 1380, 2650)) + sweep(t, 180, 90, 0.5) * env(t, 0.001, 0.02, 0.05) * 0.6
    x = drag + clack
    return fade(loud(room(lowpass(x, 7000), 0.12, 0.25)[:len(t)], drive=1.5) * 0.85, 0.001, 0.05)


def control_switch():
    """A heavy toggle thrown: the spring resisting, then the over-centre snap and the contacts
    knocking home in the steel box."""
    t = t_of(0.4)
    creak = bandpass(cnoise(0.4), 900, 1800) * env(t, 0.008, 0.02) * 0.2
    snap = highpass(cnoise(0.4), 3000) * env(t, 0.0002, 0.003, 0.03) * 1.2
    knock = clang(t, 0.032, (390, 940, 1720, 2810), 0.05) + sweep(t, 140, 70, 0.4) * env(t, 0.001, 0.025, 0.032) * 0.8
    x = creak + snap + knock + rattle(t, 0.05, 2, 0.03, 0.15)
    return fade(loud(room(lowpass(x, 7500), 0.15, 0.3)[:len(t)], drive=1.6) * 0.9, 0.001, 0.06)


def control_knob():
    """The knob turned against its spring: three quick worn detents, then it springs back with a
    softer rattle."""
    t = t_of(0.45)
    x = sum(detent(t, 0.01 + 0.035 * i, 0.8 - 0.15 * i) for i in range(3))
    x += bandpass(cnoise(0.45), 1200, 3200) * env(t, 0.003, 0.03, 0.2) * 0.35
    x += detent(t, 0.22, 0.4, (2100, 3600)) + rattle(t, 0.23, 2, 0.02, 0.12)
    return fade(loud(room(lowpass(x, 7500), 0.12, 0.22)[:len(t)], drive=1.4) * 0.75, 0.001, 0.05)


def control_button():
    """A big push button: a dull plunger thud and the microswitch behind it clicking, then the
    return a moment later."""
    t = t_of(0.3)
    thud = sweep(t, 210, 120, 0.5) * env(t, 0.001, 0.012) * 0.7 + bandpass(cnoise(0.3), 300, 1500) * env(t, 0.0005, 0.01) * 0.4
    click = detent(t, 0.008, 0.9, (3100, 5200)) + detent(t, 0.13, 0.5, (2900, 4900))
    x = thud + click
    return fade(loud(room(lowpass(x, 8000), 0.1, 0.2)[:len(t)], drive=1.5) * 0.8, 0.0005, 0.04)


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


if __name__ == '__main__':
    import sys
    only = sys.argv[1:]
    if only:
        for name in only: save(name, globals()[name]())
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
    for name in ('control_lever', 'control_switch', 'control_knob', 'control_button'):
        save(name, globals()[name]())
    for name in ('valve_motor', 'steam_vent'):
        save(name, globals()[name]())

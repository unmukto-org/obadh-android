#!/usr/bin/env python3
"""Main-thread time at a commit while engine and glide work is queued, on an emulator.

The debug probe replays timed touches on the key view and times each event on the main thread
(ObadhProbeTouchTimes). Each round types fast in a fresh Bangla field:
- taps 45 ms apart, then space 20 ms after the last letter: the bar asks for the open word's
  answer 100 ms after the last key, so the commit asks the engine itself and waits for it;
- glides 600 ms after the last tap (HeliBoard reads a stroke that starts sooner after fast
  typing as a tap), then space or the next word's first letter 30 ms after the finger lifts,
  while the glide's word may still be decoding.
It reports each kind of event's p50, p95, p99 and maximum against the 16 ms frame budget, and
how many rounds left the text as typed. Swipe typing must be installed (docs/testing.md,
Optional swipe setup). Emulator figures show the shape, not a phone's latency. Never run it on
a personal device.

  ANDROID_SERIAL=emulator-5554 python3 scripts/measure-commit-latency.py [--rounds 30]
"""
import argparse
import importlib.util
import itertools
import json
import os
from pathlib import Path
import time

spec = importlib.util.spec_from_file_location('replay', Path(__file__).with_name('test-touch-accuracy.py'))
replay = importlib.util.module_from_spec(spec)
spec.loader.exec_module(replay)
n = replay.n

SPACE = 32
BUDGET_MS = 16
tags = itertools.count(int(time.time()) % 100000 * 100)


class Round:
    """A touch script with each event's kind, built in time order."""

    def __init__(self, keys):
        self.keys, self.steps, self.kinds, self.at = keys, [], [], 0
        self.after = 'start'

    def event(self, at, action, point, kind=None):
        self.steps.append((at, action, 0, *point))
        self.kinds.append(kind)

    def tap(self, char, gap):
        point = self.keys[ord(char)]
        self.at += gap
        self.event(self.at, 'd', point)
        self.at += 35
        if char == ' ':
            kind = 'space after glide' if self.after == 'glide' else 'space after typing'
        else:
            kind = 'letter after glide' if self.after == 'glide' else 'letter'
        self.event(self.at, 'u', point, kind)
        self.after = 'space' if char == ' ' else 'letter'

    def type(self, word, first=60):
        """Taps 45 ms apart (from one lift to the next press), then space 20 ms after the last lift."""
        for i, char in enumerate(word):
            self.tap(char, first if i == 0 else 45)
        self.tap(' ', 20)

    def glide(self, word, pause=600, segment=55, sample=10):
        points = [self.keys[ord(c)] for c in word]
        self.at += pause
        self.event(self.at, 'd', points[0])
        for a, b in zip(points, points[1:]):
            for t in range(sample, segment + 1, sample):
                f = t / segment
                self.event(self.at + t, 'm', (a[0] + (b[0] - a[0]) * f, a[1] + (b[1] - a[1]) * f))
            self.at += segment
        self.at += 10
        self.event(self.at, 'u', points[-1], 'glide lift')
        self.after = 'glide'

    def play(self):
        tag = str(next(tags))
        script = ';'.join(f'{ms},{kind},{pointer},{round(x)},{round(y)}' for ms, kind, pointer, x, y in self.steps)
        n.adb('logcat', '-c')
        n.command('touch', script=script, tag=tag)
        deadline = time.monotonic() + 20
        while True:
            lines = n.adb('logcat', '-d', '-v', 'raw', '-s', 'ObadhProbeTouchTimes:I', '*:S').splitlines()
            found = [json.loads(line) for line in lines if line.startswith('{')]
            found = [f for f in found if f['tag'] == tag]
            if found:
                return [(kind, us) for kind, us in zip(self.kinds, found[0]['micros']) if kind]
            assert time.monotonic() < deadline, 'Touch replay did not finish'
            time.sleep(.2)


def summary(name, values):
    v = sorted(values)
    pick = lambda q: v[min(len(v) - 1, int(q * len(v)))] / 1000
    verdict = 'within' if pick(.99) <= BUDGET_MS else 'OVER'
    return (f'{name:20} n={len(v):4} p50={pick(.5):6.2f} p95={pick(.95):6.2f} p99={pick(.99):6.2f} '
            f'max={v[-1] / 1000:6.2f} ms  {verdict} {BUDGET_MS} ms')


KINDS = ('space after typing', 'space after glide', 'letter after glide', 'glide lift', 'letter')
COMMITS = ('space after typing', 'space after glide', 'letter after glide')
EXPECTED = 'আমি ভালো কেমন আছি তুমি '


def measure(rounds):
    """Each kind's main-thread times in microseconds, and the text each round leaves."""
    n.shell('ime', 'set', n.PACKAGE + '/.keyboard.ObadhInputMethodService')
    n.start('bn')
    n.command('configure')
    assert n.inspect()['controls']['bangla_gesture'], 'Install swipe typing first'
    keys = replay.layout([ord(c) for c in 'abcdefghijklmnopqrstuvwxyz'] + [SPACE])
    keys[ord(' ')] = keys.pop(SPACE)
    found = {}
    texts = []
    for _ in range(rounds):
        n.start('bn')
        time.sleep(.5)
        r = Round(keys)
        r.type('ami')
        r.glide('bhalo')
        r.tap(' ', 30)
        r.type('kemon')
        r.glide('achi')
        r.type('tumi', first=30)  # its first letter commits the glided word
        for kind, us in r.play():
            found.setdefault(kind, []).append(us)
        time.sleep(.8)
        texts.append(n.inspect()['editor'])
    return found, texts


def report(found, texts):
    print('device:', n.shell('getprop', 'ro.product.model').strip(),
          f'| text as typed in {texts.count(EXPECTED)} of {len(texts)} rounds;',
          'others:', sorted(set(texts) - {EXPECTED}))
    for kind in KINDS:
        if kind in found:
            print(summary(kind, found[kind]))
    print(summary('every commit', [us for kind in COMMITS for us in found.get(kind, [])]))


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument('--rounds', type=int, default=30)
    options = parser.parse_args()
    assert os.environ.get('ANDROID_SERIAL', '').startswith('emulator-'), 'Use an explicit emulator serial'
    report(*measure(options.rounds))


if __name__ == '__main__':
    main()

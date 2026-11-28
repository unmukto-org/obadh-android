#!/usr/bin/env python3
"""Replayable touch-accuracy checks on the emulator: timed, overlapping pointers.
The debug probe plays each script as real MotionEvents on the key view, so rollover,
drift and hold timings are exact rather than limited by `adb shell input`.
Run after installing debug, with the default full phone layout and both languages enabled.
Never run it on a personal device.
"""
import importlib.util
import itertools
import json
from pathlib import Path
import re
import time

spec = importlib.util.spec_from_file_location('native', Path(__file__).with_name('test-native-keyboard.py'))
n = importlib.util.module_from_spec(spec)
spec.loader.exec_module(n)

SPACE, DELETE = 32, -7
tags = itertools.count(int(time.time()) % 100000 * 100)


def layout(codes):
    """Key centres in key-view coordinates, plus the view's density."""
    n.command('coordinates', codes=','.join(map(str, codes)), surface='main')
    lines = n.adb('logcat', '-d', '-s', 'ObadhProbeCoordinates:I', '-v', 'raw').splitlines()
    data = json.loads(next(line for line in reversed(lines) if line.startswith('{')))
    keys = {}
    for code, x, y in zip(data['codes'], data['coordinates'][::2], data['coordinates'][1::2]):
        assert x >= 0 and y >= 0, (code, data)
        keys[code] = (x, y)
    keys['origin'] = tuple(data['origin'])
    return keys


def play(steps):
    """steps: (ms, 'd'|'m'|'u'|'c', pointer, x, y) in key-view pixels."""
    tag = str(next(tags))
    script = ';'.join(f'{ms},{kind},{pointer},{round(x)},{round(y)}' for ms, kind, pointer, x, y in steps)
    n.command('touch', script=script, tag=tag)
    deadline = time.monotonic() + 15
    while 'done ' + tag not in n.adb('logcat', '-d', '-s', 'ObadhProbeTouch:I', '-v', 'raw'):
        assert time.monotonic() < deadline, 'Touch replay did not finish'
        time.sleep(0.1)
    n.screen()


def press(at, point, pointer=0, hold=60):
    return [(at, 'd', pointer, *point), (at + hold, 'u', pointer, *point)]


def slide(at, point, dx, dy=0, duration=80, pointer=0, hold=0, samples=6):
    """Down, optionally hold still, then travel to (dx, dy) and lift there."""
    x, y = point
    steps = [(at, 'd', pointer, x, y)]
    for i in range(1, samples + 1):
        steps.append((at + hold + duration * i // samples, 'm', pointer, x + dx * i / samples, y + dy * i / samples))
    steps.append((at + hold + duration + 10, 'u', pointer, x + dx, y + dy))
    return steps


def locale():
    return n.inspect()['controls']['locale']


def run():
    n.shell('ime', 'set', n.PACKAGE + '/.keyboard.ObadhInputMethodService')
    n.start('bn')
    n.command('configure')
    dp = int(n.shell('wm', 'density').split()[-1]) / 160
    keys = layout([ord(c) for c in 'qpamic'] + [SPACE, DELETE])
    a, m, i = keys[ord('a')], keys[ord('m')], keys[ord('i')]

    # Two-thumb rollover: the second key goes down before the first is lifted.
    play(press(0, a, 0, 70) + press(30, m, 1, 70) + press(140, i, 0, 60))
    n.expect('আমি', 'Rollover keeps both keys in order (first lifts first)')
    n.start('bn')
    play([(0, 'd', 0, *a), (30, 'd', 1, *m), (60, 'u', 1, *m), (90, 'u', 0, *a)] + press(140, i, 0, 60))
    n.expect('আমি', 'Rollover keeps both keys in order (second lifts first)')
    n.start('bn')
    play([(0, 'd', 0, *a), (25, 'd', 1, *m), (50, 'u', 0, *a), (55, 'd', 0, *i), (80, 'u', 1, *m), (110, 'u', 0, *i)])
    n.expect('আমি', 'Three-key roll with two fingers always down')
    n.start('bn')
    space = keys[SPACE]
    play(press(0, a, 0, 60) + press(90, m, 0, 60) + press(180, i, 0, 70) + press(220, space, 1, 70) + press(260, a, 0, 70))
    n.expect('আমি আ', 'Space rolled between two letters stays between them')

    # The padding strips at the screen edges and above the top row belong to the edge keys.
    n.start('en')
    width = int(re.findall(r'(\d+)x\d+', n.shell('wm', 'size'))[-1])
    q, p = keys[ord('q')], keys[ord('p')]
    play(press(0, (1, q[1])) + press(150, (q[0], 2)) + press(300, (width - 2, p[1])))
    n.expect('qqp', 'Screen-edge and top-padding touches reach the edge keys')
    # A real touch as well: the input view must not hand the top padding to the suggestion strip.
    n.start('en')
    n.shell('input', 'tap', keys['origin'][0] + q[0], keys['origin'][1] + 3)
    n.expect('q', 'A real tap just above the top row types its key')

    # A space press that drifts sideways is still a space until the slide switches the language.
    n.start('bn')
    typed = press(0, a, 0, 60) + press(90, m, 0, 60) + press(180, i, 0, 60)
    play(typed + slide(270, space, 12 * dp, duration=250) + press(660, a, 0, 60))
    n.expect('আমি আ', 'Space with a 12 dp drift over 250 ms while typing')
    assert locale() == 'bn', n.inspect()
    n.start('bn')
    play(typed)
    time.sleep(1)
    play(slide(0, space, -30 * dp, duration=120))
    n.expect('আমি ', 'Space with a 30 dp drift after a pause')
    assert locale() == 'bn', n.inspect()
    n.start('bn')
    play(typed)
    play(slide(0, space, 70 * dp, duration=200))
    assert locale() == 'en', n.inspect()
    n.expect('আমি', 'A 70 dp slide on the space bar still switches language without a space')
    n.command('language', language='bn')

    # Backspace: drift is still one delete; only a real slide to the left selects text.
    delete = keys[DELETE]
    for dx, duration, expected, label in (
            (15, 80, 'hell', 'Backspace with a 15 dp drift to the right deletes one character'),
            (-20, 120, 'hell', 'Backspace with a 20 dp drift to the left deletes one character'),
            (-52, 300, 'he', 'A 52 dp slide left from backspace deletes three characters')):
        n.start('en', initial='hello')
        play(slide(0, delete, dx * dp, duration=duration))
        n.expect(expected, label)
    n.start('en', initial='hello')
    play(slide(0, delete, 15 * dp, duration=80)[:-1] + [(900, 'u', 0, delete[0] + 15 * dp, delete[1])])
    assert len(n.text()) < 4, n.inspect()
    print('PASS Holding backspace keeps repeating after a drift to the right', flush=True)

    # Swipe typing (when its decoder is installed): a word that starts on C survives a dwell.
    n.start('bn')
    if n.inspect()['controls']['bangla_gesture']:
        letters = layout([ord(c) for c in 'chai'])
        for dwell in (0, 200):
            n.start('bn')
            path = [letters[ord(c)] for c in 'chai']
            steps, at = [(0, 'd', 0, *path[0])], dwell
            for start, end in zip(path, path[1:]):
                for part in range(1, 7):
                    steps.append((at + 110 * part // 6, 'm', 0, start[0] + (end[0] - start[0]) * part / 6,
                                  start[1] + (end[1] - start[1]) * part / 6))
                at += 110
            play(steps + [(at + 20, 'u', 0, *path[-1])])
            n.expect('ছাই', f'Bangla glide from C after a {dwell} ms dwell')
    else:
        print('SKIP Bangla glide from C: enable Swipe typing and finish its download first', flush=True)
    n.command('configure')
    print('Touch accuracy regressions passed.', flush=True)


if __name__ == '__main__':
    run()

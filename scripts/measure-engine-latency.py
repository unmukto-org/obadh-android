#!/usr/bin/env python3
"""Measure the engine on the keyboard's typing path, on an emulator or a device.

The keyboard logs its own durations when `log.tag.ObadhTimings` is D (any build, release
included): the bar for an open word (rank and word emoji), the bar after a commit (next words
and word emoji), one learning event, one session resynchronization after a cursor move, one
store write, and opening the model. This script turns that on, types Bangla prose, moves the
cursor between words, restarts the keyboard to time a cold open, and reads the keyboard
process's memory. Set ANDROID_SERIAL to pick the device.

Debug builds are driven through the debug probe's editor at 10 keys per second. Release builds
are driven by tapping the soft keys in another app's field: install the recipient from
scripts/build-media-recipient.sh and record the key positions with the debug build first
(`scripts/test-release-keyboard.py --record-geometry`). Obadh must be the selected keyboard,
in Bangla.

  python3 scripts/measure-engine-latency.py [--rounds 3] [--cold 5]
"""
import argparse
import json
from pathlib import Path
import re
import shlex
import subprocess
import time

PACKAGE = 'org.unmukto.obadh'
PROBE = PACKAGE + '/.debug.NativeKeyboardProbeReceiver'
PROBE_EDITOR = PACKAGE + '/.debug.NativeKeyboardProbeActivity'
RECIPIENT = 'org.unmukto.obadh.mediarecipient/.MediaRecipientActivity'
GEOMETRY = Path(__file__).resolve().parent.parent / 'build/release-keyboard-geometry.json'
PROSE = ('ami bangladeshe thaki ami bangla bhalobashi amar nam obadh tumi kemon acho ami bhalo achi '
         'aj abohawa khub sundor cholo amra nodir dhare ghurte jai bikele cha khabo ar golpo korbo '
         'kal sokale amar porikkha ache tai ajke beshi rat jagbo na boi pore ghumabo ')
BUDGETS_MS = {'typing': 8, 'next': 16, 'learn': 16, 'sync': 100, 'open': 150}


def adb(*args):
    return subprocess.check_output(['adb', *args], text=True)


def shell(*args):
    return adb('shell', shlex.join(str(a) for a in args))


class Probe:
    """The debug build's own editor and key injection, at exact intervals."""

    def command(self, name, **extras):
        args = ['am', 'broadcast', '-n', PROBE, '--es', 'command', name]
        for key, value in extras.items():
            args += ['--ei' if isinstance(value, int) else '--es', key, str(value)]
        shell(*args)

    def start(self, initial=''):
        shell('am', 'start', '-n', PROBE_EDITOR, '-f', '0x10008000', '--es', 'field', 'text', '--es', 'initial', initial)
        time.sleep(1.5)
        shell('input', 'tap', '350', '180')
        time.sleep(1)
        self.command('language', language='bn')

    def type(self, text):
        for i in range(0, len(text), 40):
            chunk = text[i:i + 40]
            shell('am', 'broadcast', '-n', PROBE, '--es', 'command', 'type', '--es', 'text', chunk, '--el', 'interval', '100')
            time.sleep(len(chunk) * .1 + .6)

    def move(self, position):
        self.command('selection', position=position)


class Keys:
    """A release build: taps on the soft keys in another app's field (about 3 keys/s)."""

    def __init__(self):
        self.keys = json.loads(GEOMETRY.read_text())

    def start(self, initial=''):
        shell('am', 'start', '-n', RECIPIENT, '-f', '0x10008000')
        time.sleep(1.5)
        shell('uiautomator', 'dump', '/sdcard/obadh-measure.xml')
        dump = shell('cat', '/sdcard/obadh-measure.xml')
        shell('rm', '/sdcard/obadh-measure.xml')
        field = re.search(r'resource-id="android:id/edit"[^>]*bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', dump)
        x0, y0, x1, y1 = map(int, field.groups())
        shell('input', 'tap', (x0 + x1) // 2, (y0 + y1) // 2)
        time.sleep(1)
        self.type(initial)

    def type(self, text):
        # Each `input` starts a process; the pause keeps that start-up off the keyboard's
        # cores while it answers the key, so the durations are the keyboard's own.
        for i in range(0, len(text), 20):
            taps = [self.keys[str(ord(c))] for c in text[i:i + 20] if str(ord(c)) in self.keys]
            if taps:
                adb('shell', '; '.join(f'input tap {x} {y}; sleep 0.15' for x, y in taps))

    def move(self, position):
        adb('shell', '; '.join(['input keyevent DPAD_LEFT'] * 3))


def durations():
    lines = adb('logcat', '-d', '-v', 'raw', '-s', 'ObadhTimings:D', '*:S').splitlines()
    found = {}
    for line in lines:
        match = re.fullmatch(r'(\w+) (-?\d+)', line.strip())
        if match:
            found.setdefault(match.group(1), []).append(int(match.group(2)))
    return found


def summary(name, values):
    if not values:
        return f'{name:8} none'
    v = sorted(values)
    pick = lambda q: v[min(len(v) - 1, int(q * len(v)))] / 1000
    budget = BUDGETS_MS.get(name)
    verdict = '' if budget is None else ('  within' if pick(.99) <= budget else '  OVER') + f' {budget} ms'
    return f'{name:8} n={len(v):4} p50={pick(.5):7.2f} p95={pick(.95):7.2f} p99={pick(.99):7.2f} max={v[-1] / 1000:7.2f} ms{verdict}'


def keyboard_pss_kb():
    match = re.search(r'TOTAL PSS:\s+(\d+)', adb('shell', 'dumpsys', 'meminfo', PACKAGE + ':keyboard'))
    return int(match.group(1)) if match else None


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument('--rounds', type=int, default=3)
    parser.add_argument('--cold', type=int, default=5)
    options = parser.parse_args()
    debug = 'DEBUGGABLE' in adb('shell', 'dumpsys', 'package', PACKAGE).split('flags=[', 1)[1].split(']', 1)[0]
    driver = Probe() if debug else Keys()
    print('device:', adb('shell', 'getprop', 'ro.product.model').strip(),
          'Android', adb('shell', 'getprop', 'ro.build.version.release').strip(),
          '| build:', 'debug' if debug else 'release')
    shell('setprop', 'log.tag.ObadhTimings', 'D')
    try:
        driver.start()
        time.sleep(3)
        installs = durations().get('install', [])  # logged only by the first start after an install
        adb('logcat', '-c')
        for _ in range(options.rounds):
            driver.start()
            driver.type(PROSE)
        # Cursor moves between words: each resynchronizes the session before the next key.
        driver.start('আমি বাংলাদেশে থাকি। আমি বাংলা ভালোবাসি। আমার নাম অবাধ। তুমি কেমন আছো? আমি ভালো আছি। '
                     if debug else 'ami bangladeshe thaki ami bangla bhalobashi amar nam obadh ')
        for position in (5, 20, 33, 47, 60, 12, 70, 0, 40, 88):
            driver.move(position)
            time.sleep(.1)
            driver.type('a ')
        time.sleep(1.5)
        typing = durations()
        pss = keyboard_pss_kb()
        for name in ('typing', 'next', 'learn', 'sync', 'save'):
            print(summary(name, typing.get(name, [])))
        print(f'keyboard process PSS after typing: {pss} KB')

        opens = []
        for _ in range(options.cold):
            shell('am', 'force-stop', PACKAGE)
            # Android picks another keyboard when the selected one is force-stopped.
            shell('ime', 'set', PACKAGE + '/.keyboard.ObadhInputMethodService')
            adb('logcat', '-c')
            time.sleep(1)
            driver.start()
            time.sleep(3)
            opens += durations().get('open', [])
        print(summary('open', opens))
        if installs:
            print(f'model copy at the first start after install: {installs[0] / 1000:.0f} ms')
    finally:
        shell('setprop', 'log.tag.ObadhTimings', '""')


if __name__ == '__main__':
    main()

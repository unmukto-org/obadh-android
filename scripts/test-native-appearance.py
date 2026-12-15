#!/usr/bin/env python3
"""Catch stale rendered themes after actual settings changes on the existing phone AVD.
Requires installed debug APK, normal phone viewport, Pillow (already used by parity).
Leaves Default / Follow system / key borders on and the Default height after the test.
"""
import importlib.util
import io
import subprocess
import re
from pathlib import Path
from PIL import Image

spec = importlib.util.spec_from_file_location('touch', Path(__file__).with_name('test-native-touch.py'))
touch = importlib.util.module_from_spec(spec)
spec.loader.exec_module(touch)
n = touch.n


def settings():
    n.shell('am', 'start', '-n', n.PACKAGE + '/.app.MainActivity', '-f', '0x10008000', '--es', 'screen', 'Appearance')
    n.screen()


def find(label):
    nodes = list(n.screen().iter('node'))
    node = next((x for x in nodes if x.get('content-desc') == label), None)
    if node is None:
        node = next(x for x in nodes if x.get('text') == label)
    return tuple(map(int, re.findall(r'\d+', node.get('bounds'))))


def choose(label):
    x0,y0,x1,y1 = find(label)
    # A tile near the bottom edge sits under the gesture-navigation area; scroll it up first.
    height = int(re.search(r'(\d+)x(\d+)', n.shell('wm', 'size').splitlines()[-1]).group(2))
    if y1 > height - 240:
        n.shell('input', 'swipe', 540, height * 3 // 4, 540, height // 3, 400)
        x0,y0,x1,y1 = find(label)
    touch.tap(((x0+x1)//2,(y0+y1)//2))
    n.screen()


def apply(label, toggle_borders=False):
    settings()
    choose(label)
    if toggle_borders:
        choose('Key borders')
    choose('Apply')


def reveal(label):
    for _ in range(6):
        if any(label in (x.get('text'), x.get('content-desc')) for x in n.screen().iter('node')):
            return
        n.shell('input', 'swipe', 540, 1600, 540, 800, 300)
    raise AssertionError(f'{label} is not on the screen')


def set_height(label):
    n.shell('am', 'start', '-n', n.PACKAGE + '/.app.MainActivity', '-f', '0x10008000', '--es', 'screen', 'Preferences')
    reveal('Keyboard height')
    choose('Keyboard height')
    choose(label)


def keyboard_top():
    """Where the keyboard window starts: the taller the keyboard, the smaller."""
    return int(re.search(r'mGivenContentInsets=\[0,(\d+)\]', n.shell('dumpsys', 'window', 'InputMethod')).group(1))


def keyboard_process():
    return n.shell('pidof', n.PACKAGE + ':keyboard').strip()


def survives_switching_keyboards():
    """Switching to another keyboard and back starts the keyboard service again in the same
    process. It must keep the settings the app sent it, not reapply the copy of obadh_prefs
    the process read when it started: that put back old themes and heights until a reboot."""
    set_height('Default')
    apply('Default')
    n.start('en')
    # A fresh keyboard process reads Default and Default now, so both changes below differ from it.
    n.command('restart')
    n.start('en')
    default_top = keyboard_top()
    set_height('Tall')
    n.start('en')
    tall_top = keyboard_top()
    assert tall_top < default_top, ('Tall did not apply', tall_top, default_top)
    apply('Default Dark')
    process = keyboard_process()
    me = n.PACKAGE + '/.keyboard.ObadhInputMethodService'
    other = next(x for x in n.shell('ime', 'list', '-s').split() if x != me)
    n.shell('ime', 'set', other)
    n.shell('ime', 'set', me)
    for language in ('bn', 'en'):
        colors(language, (30, 31, 32))
    assert keyboard_top() == tall_top, ('height went back after switching keyboards', keyboard_top(), tall_top)
    assert keyboard_process() == process, 'the keyboard process restarted, so this proves nothing'
    print('PASS theme and height survive switching keyboards away and back', flush=True)


def colors(language, expected=None):
    n.start(language)
    keys = touch.positions([ord('q'), ord('w')])
    a,b = keys[ord('q')],keys[ord('w')]
    controls = n.inspect()['controls']
    image = Image.open(io.BytesIO(subprocess.check_output(['adb','exec-out','screencap','-p']))).convert('RGB')
    background = image.getpixel(((a[0]+b[0])//2,a[1]))
    wanted = controls['theme_background']
    rgb = ((wanted>>16)&255,(wanted>>8)&255,wanted&255)
    assert background == rgb, ('stale renderer',language,background,rgb,controls)
    fill = image.getpixel((a[0]-25,a[1]-10))
    key = controls['theme_keys'] if controls['borders'] else wanted
    key_rgb = ((key>>16)&255,(key>>8)&255,key&255)
    assert fill == key_rgb, ('stale key fill',language,fill,key_rgb,controls)
    if expected is not None:
        assert background == expected,(background,expected)
    return controls


def run():
    n.shell('ime', 'set', n.PACKAGE + '/.keyboard.ObadhInputMethodService')
    try:
        for label,rgb in [('Default',(240,244,249)),('Default Dark',(30,31,32)),('Default',(240,244,249))]:
            apply(label)
            for language in ('bn','en'):
                colors(language,rgb)
                print('PASS actual',label,language,'render after Apply',flush=True)
        settings();choose('Default Dark');choose('Cancel')
        for language in ('bn','en'):
            colors(language,(240,244,249))
            print('PASS Cancel leaves active theme unchanged',language,flush=True)
        apply('Dynamic Color')
        for night in ('yes','no'):
            n.shell('cmd','uimode','night',night)
            for language in ('bn','en'):
                colors(language)
                print('PASS dynamic system night',night,language,'render',flush=True)
        # These palettes all use System mode: changing only the palette must invalidate
        # cached views, rather than updating preference values/navigation color alone.
        for label,rgb in [('Ruby Current',(198,40,40)),('Slate Reverie',(38,50,56))]:
            apply(label)
            for language in ('bn','en'):
                colors(language,rgb)
                print('PASS same-mode palette change',label,language,'render',flush=True)
        apply('Default',toggle_borders=True)
        for language in ('bn','en'):
            controls=colors(language)
            assert not controls['borders'],controls
            print('PASS',language,'borderless rendered theme',flush=True)
        survives_switching_keyboards()
    finally:
        n.shell('cmd','uimode','night','no')
        set_height('Default')
        controls=n.inspect()['controls']
        apply('System Auto',toggle_borders=not controls['borders'])
    print('Native appearance regressions passed.',flush=True)


if __name__=='__main__':
    run()

#!/usr/bin/env python3
"""Native editor regression checks on the existing emulator, using debug-only probe components.
Run after :app:assembleDebug and adb install -r. No additional test dependencies or emulator images.
"""
import json
import hashlib
import shlex
import subprocess
import time
import pathlib
import re
import xml.etree.ElementTree as ET

PACKAGE = 'org.unmukto.obadh'
RECEIVER = PACKAGE + '/.debug.NativeKeyboardProbeReceiver'
ACTIVITY = PACKAGE + '/.debug.NativeKeyboardProbeActivity'


def adb(*args):
    return subprocess.check_output(['adb', *args], text=True)


def shell(*args):
    return adb('shell', shlex.join(str(arg) for arg in args))


def command(name, **extras):
    args = ['am', 'broadcast', '-n', RECEIVER, '--es', 'command', name]
    for key, value in extras.items():
        flag = '--ez' if isinstance(value, bool) else '--ei' if isinstance(value, int) else '--es'
        args.extend([flag, key, str(value).lower() if isinstance(value, bool) else str(value)])
    return shell(*args)


def screen():
    shell('uiautomator', 'dump', '/sdcard/obadh-probe.xml')
    return ET.fromstring(shell('cat', '/sdcard/obadh-probe.xml'))


def text():
    screen()  # Wait for editor/key delivery to become idle.
    # Accessibility normalizes newlines into spaces; assert the actual InputConnection text.
    return inspect()['editor']


def start(language='bn', field='text', initial=''):
    shell('am', 'start', '-n', ACTIVITY, '-f', '0x10008000', '--es', 'field', field, '--es', 'initial', initial)
    screen()
    shell('input', 'tap', '350', '180')
    screen()
    for _ in range(2):
        if 'mInputShown=true' in shell('dumpsys', 'input_method'):
            break
        shell('input', 'tap', '350', '180')
        screen()
    assert 'mInputShown=true' in shell('dumpsys', 'input_method'), 'Editor IME did not become visible'
    assert 'mCurMethodId=' + PACKAGE + '/.keyboard.ObadhInputMethodService' in shell('dumpsys', 'input_method'), 'Wrong IME is selected'
    command('language', language=language)


def type_text(value):
    # adb shell must receive its own quoted command: otherwise final spaces disappear.
    shell('am', 'broadcast', '-n', RECEIVER, '--es', 'command', 'type', '--es', 'text', value, '--el', 'interval', '1')


def expect(expected, label):
    actual = text()
    assert actual == expected, f'{label}: expected {expected!r}, got {actual!r}'
    print('PASS', label, flush=True)


def inspect():
    command('inspect')
    output = adb('logcat', '-d', '-v', 'raw', '-s', 'ObadhProbeState:I', '*:S')
    return json.loads(next(line for line in reversed(output.splitlines()) if line.startswith('{')))


# obadh_model_fingerprint for the model set pinned by the engine.
MODEL_FINGERPRINT = str(0x2bd835227b391cb1)


def reset_learning():
    """Forget everything learned, as the settings app's clear does, and wait for it."""
    adb('logcat', '-c')
    command('reset_learning')
    deadline = time.monotonic() + 15
    while 'reset_learning true' not in adb('logcat', '-d', '-v', 'raw', '-s', 'ObadhProbe:I', '*:S'):
        assert time.monotonic() < deadline, 'Learning reset timed out'
        time.sleep(.2)


def app_file(name):
    """The bytes of a file in the app's private files directory (debug builds only), or None."""
    result = subprocess.run(['adb', 'exec-out', 'run-as', PACKAGE, 'cat', 'files/' + name], capture_output=True)
    return result.stdout if result.returncode == 0 and b'No such file' not in result.stdout else None


def tap_text(label, timeout=10, scroll=False):
    """Tap the centre of the first view showing `label`, scrolling down to it if asked."""
    deadline = time.monotonic() + timeout
    while True:
        for node in screen().iter('node'):
            if node.get('text') == label:
                left, top, right, bottom = map(int, re.findall(r'\d+', node.get('bounds')))
                shell('input', 'tap', (left + right) // 2, (top + bottom) // 2)
                return
        assert time.monotonic() < deadline, label + ' not on screen'
        if scroll:
            shell('input', 'swipe', 540, 1600, 540, 700, 300)
        time.sleep(.3)


def learn_word():
    """Teach the store an OOV word after আমার and return it, once it is saved."""
    word = None
    for _ in range(8):
        start('bn')
        type_text('amar obadhnamoporikkha ')
        word = text().split()[-1]
    time.sleep(1.5)  # the coalesced write
    assert app_file('obadh-personal.bin'), 'the store was not saved'
    return word


def offered_after_amar():
    start('bn')
    type_text('amar ')
    screen()
    return inspect()['words']


def next_words(initial):
    """The bar's next words once the cursor moves to the end of a field holding `initial`.
    A field that opens with the cursor clear of a word shows HeliBoard's neutral strip, so the
    cursor goes to the start first: the move to the end is the one the bar answers."""
    start(initial=initial)
    command('selection', position=0)
    screen()
    command('selection', position=len(initial.encode('utf-16-le')) // 2)
    screen()
    return inspect()['words']


def run():
    shell('ime', 'set', PACKAGE + '/.keyboard.ObadhInputMethodService')
    start()
    # The lock file names the engine version for registry and path dependencies alike.
    lock = (pathlib.Path(__file__).resolve().parent.parent / 'rust/obadh-jni/Cargo.lock').read_text()
    version = re.search(r'name = "obadh_engine"\nversion = "([\d.]+)"', lock).group(1)
    adb('logcat', '-c')
    command('engine_release_probe', version=version)
    deadline = time.monotonic() + 30
    while True:
        lines = adb('logcat', '-d', '-v', 'raw', '-s', 'ObadhEngineReleaseProbe:I', '*:S').splitlines()
        result = next((json.loads(line) for line in reversed(lines) if line.startswith('{')), None)
        if result is not None:
            assert result.get('version') == version and result.get('abi') == 4, result
            print('PASS installed engine version and C ABI v4', flush=True)
            # Every part of models.lock opened, the ranker bound to them; a set that swaps data fails here.
            assert result.get('parts') == 31, result
            assert result.get('model_fingerprint') == MODEL_FINGERPRINT, result.get('model_fingerprint')
            print('PASS every model part opened, fingerprint', hex(int(MODEL_FINGERPRINT)), flush=True)
            expected = {'valo': 'ভালো', 'plz': 'প্লিজ', 'jonno': 'জন্য', 'bondu': 'বন্ধু',
                        'banhla': 'বাংলা', 'manus': 'মানুষ'}
            for roman, bangla in expected.items():
                got = result['corrected'][roman]
                assert got['top'] == bangla and got['source'] == 12 and got['fires'], (roman, got)
            print('PASS learned channel corrects casual spellings', ', '.join(expected), flush=True)
            for roman, got in result['common'].items():
                assert got['baseline_frequency'] > 0 and not got['overriding'], (roman, got)
            print('PASS common words are never overridden', ', '.join(result['common']), flush=True)
            for roman, got in result['deliberate'].items():
                assert not got, (roman, got)
            print('PASS deliberate spellings never reach the learned channel', ', '.join(result['deliberate']), flush=True)
            break
        assert time.monotonic() < deadline, 'Engine release probe timed out'
        time.sleep(.25)
    # The personal store on the keyboard's own model, in a store of its own.
    adb('logcat', '-c')
    command('personalization_probe')
    deadline = time.monotonic() + 30
    while True:
        lines = adb('logcat', '-d', '-v', 'raw', '-s', 'ObadhPersonalizationProbe:I', '*:S').splitlines()
        result = next((json.loads(line) for line in reversed(lines) if line.startswith('{')), None)
        if result is not None:
            assert 'error' not in result and all(result.values()), result
            print('PASS personal store: learning, plain session, clear marker, export and import', flush=True)
            break
        assert time.monotonic() < deadline, 'Personalization probe timed out'
        time.sleep(.25)
    # Learning kept by an earlier run would mask the correction checks.
    reset_learning()
    command('configure', **{'obadh.auto_insert': False})
    type_text('ami ')
    expect('আমি ', 'Bangla composition and delimiter')
    assert inspect()['words'], 'No Bangla next-word suggestions'
    print('PASS Bangla next-word prediction', flush=True)

    # Host matrix: the bar after the field start, a newline, a dari and a full stop.
    start()
    screen()
    assert inspect()['words'] == [], 'next words at an empty field'
    print('PASS an empty field opens with the neutral strip', flush=True)
    for label, initial in (('newline', 'আমি ভাত খাই\n'), ('dari', 'আমি ভাত খাই। '), ('full stop', 'I am fine. ')):
        words = next_words(initial)
        assert words, (label, words)
        print('PASS next words after a', label, words[:3], flush=True)
        type_text('ami ')
        expect(initial + 'আমি ', 'typing after a ' + label)

    start()
    type_text('computer ')
    expect('কম্পিউটার ', 'fast exact loanword with typo auto-insert off')
    start()
    type_text('office.')
    expect('অফিস।', 'loanword on Bangla punctuation')
    for roman, bangla in (('okay', 'ওকে'), ('amazon', 'অ্যামাজন'),
                          ('widget', 'উইজেট'), ('workflow', 'ওয়ার্কফ্লো')):
        start()
        type_text(roman + ' ')
        expect(bangla + ' ', 'exact loanword ' + roman)
    # Once the bar shows the answer, space commits the loanword the bar shows beside the literal.
    start()
    type_text('bus')
    screen()
    state = inspect()
    assert state['words'][:2] == ['বুস', 'বাস'] and state['auto'], state
    type_text(' ')
    expect('বাস ', 'exact loanword the bar shows')
    start()
    type_text('manus ')
    expect('মানুস ', 'Bangla correction stays off when turned off')
    start()
    command('configure', **{'obadh.auto_insert': True})
    type_text('manus ')
    expect('মানুষ ', 'calibrated Bangla correction')

    # The learned transliteration channel at space, and the words it must leave alone.
    reset_learning()
    for roman, bangla in (('valo', 'ভালো'), ('plz', 'প্লিজ'), ('jonno', 'জন্য'), ('bondu', 'বন্ধু')):
        start()
        type_text(roman + ' ')
        expect(bangla + ' ', 'learned correction ' + roman)
    for roman, bangla in (('amar', 'আমার'), ('tumi', 'তুমি'), ('kemon', 'কেমন'),
                          ('bangla', 'বাংলা'), ('korchi', 'করছি'), ('ami', 'আমি')):
        start()
        type_text(roman + ' ')
        expect(bangla + ' ', 'common word kept ' + roman)
    # Backspace right after a correction restores the typed word and keeps it.
    start()
    type_text('valo ')
    expect('ভালো ', 'learned correction before undo')
    command('key', code=-7)
    expect('ভাল', 'backspace undoes the correction')
    start()
    type_text('valo ')
    expect('ভাল ', 'undone spelling is kept from auto-insert')
    reset_learning()

    for lang in ('bn', 'en'):
        start(lang)
        command('configure', **{'obadh.shortcuts': '[{"t":"eml","e":"name@example.com"},{"t":"@@","e":"01700000000"}]'})
        type_text('eml ')
        expect('name@example.com ', lang + ' letter shortcut')
        start(lang)
        type_text('@@ ')
        expect('01700000000 ', lang + ' symbol shortcut')
        start(lang)
        command('configure', **{'obadh.shortcuts_enabled': False})
        type_text('eml ')
        expect('এম্ল ' if lang == 'bn' else 'eml ', lang + ' disabled shortcut')
        command('configure', **{'obadh.shortcuts_enabled': True})

        start(lang)
        command('configure', **{'obadh.pairs': True})
        type_text('(')
        expect('()', lang + ' paired bracket')
        type_text(')')
        expect('()', lang + ' step over closer')
        start(lang)
        type_text('(')
        command('key', code=-7)  # KeyCode.DELETE
        expect('', lang + ' pair deletion')
        start(lang)
        command('configure', **{'obadh.pairs': False})
        type_text('(')
        expect('(', lang + ' disabled pairing')
        command('configure', **{'obadh.pairs': True})

    start('en')
    type_text('hello ')
    expect('hello ', 'English native composing pipeline')
    start('bn', field='email')
    type_text('ami@example.com')
    expect('ami@example.com', 'Bangla-selected email remains literal English')
    start('bn', field='address_bar')
    type_text('ami ')
    expect('আমি ', 'a browser address bar types Bangla in Bangla')
    start('en', field='address_bar')
    type_text('obadh.unmukto.org')
    expect('obadh.unmukto.org', 'a browser address bar types an address in English')
    start('bn', field='number')
    type_text('123')
    expect('123', 'native numeric field stays ASCII')
    start()
    type_text('123.')
    expect('১২৩।', 'Bangla digits and dari in text')
    start()
    type_text('tqq')
    command('key', code=-7)
    expect('ত', 'atomic chandrabindu deletion')
    command('key', code=-7)
    expect('', 'delete final Roman input')

    # Past the engine's key bound (64 letters) a word keeps its literal and commits at space.
    for letters in (65, 100, 300):
        start()
        type_text('ha' * (letters // 2) + 'h' * (letters % 2))
        literal = 'হা' * (letters // 2) + 'হ' * (letters % 2)
        expect(literal, f'{letters}-letter word keeps its preview')
        type_text(' ')
        expect(literal + ' ', f'{letters}-letter word commits at space')
    start()
    type_text('ha' * 33)
    for _ in range(3):
        command('key', code=-7)
    expect('হা' * 31 + 'হ', 'backspace back under the bound')
    assert inspect()['words'][:1] == ['হা' * 31 + 'হ'], 'the bar shows the shorter word'
    type_text(' ')
    expect('হা' * 31 + 'হ ', 'the shorter word commits at space')

    start()
    type_text('bhalObasa')
    screen()
    words = inspect()['words']
    assert inspect()['emojis'], words
    print('PASS Bangla inline emoji candidates', flush=True)
    emoji_index = inspect()['words'].index(inspect()['emojis'][0])
    picked = inspect()['emojis'][0]
    command('pick', index=emoji_index)
    expect(picked, 'a word emoji replaces its open word')
    # A phrase's emoji follows the phrase; the open word commits as typed.
    start()
    type_text('shuvo jonmodin')
    screen()
    state = inspect()
    assert state['emojis'], state
    picked = state['emojis'][0]
    command('pick', index=state['words'].index(picked))
    expect('শুভ জন্মদিন ' + picked, 'a phrase emoji follows the phrase')
    # After the space, a pick goes in at the caret.
    start()
    type_text('shuvo jonmodin ')
    screen()
    state = inspect()
    assert state['emojis'], state
    picked = state['emojis'][0]
    command('pick', index=state['words'].index(picked))
    expect('শুভ জন্মদিন ' + picked, 'an emoji after a commit goes in at the caret')
    start('en')
    type_text('heart')
    screen()
    assert inspect()['emojis'], inspect()
    print('PASS English inline emoji candidates', flush=True)

    for language, typed, full_stop in [('bn', 'ami', 'আমি। '), ('en', 'hello', 'hello. ')]:
        start(language)
        type_text(typed + '  ')
        expect(full_stop, language + ' native double-space full stop')
        start(language)
        command('configure', **{'native.use_double_space_period': False})
        type_text(typed + '  ')
        expect(('আমি' if language == 'bn' else 'hello') + '  ', language + ' disabled double-space full stop')
        command('configure')

    for language, initial, at, inserted, expected in [
        ('bn', 'আমি তুমি', 4, 'a', 'আমি আতুমি'),
        ('bn', 'আমি তুমি', 1, 'a', 'আআমিমি তুমি'),
        ('en', 'hello world', 6, 'a', 'hello aworld'),
    ]:
        # Exact cursor edits must preserve all text outside the newly inserted composition.
        start(language, initial=initial)
        command('selection', position=at)
        screen()
        type_text(inserted)
        actual = text()
        if language == 'bn':
            assert actual[:at] == initial[:at] and actual.endswith(initial[at:]), (initial, at, actual)
        else:
            assert actual == expected, actual
        print('PASS', language, 'cursor edit preserves surrounding text at', at, flush=True)

    for language in ('bn', 'en'):
        start(language, field='search')
        command('configure', **{'obadh.return_actions': True})
        type_text('office' if language == 'bn' else 'hello')
        command('key', code=10)
        expect('অফিস' if language == 'bn' else 'hello', language + ' search action commits word')
        start(language, field='search')
        command('configure', **{'obadh.return_actions': False})
        type_text('office' if language == 'bn' else 'hello')
        command('key', code=10)
        expect(('অফিস' if language == 'bn' else 'hello') + '\n', language + ' disabled return action inserts newline')
        command('configure')

    # One native settings snapshot, applied to both active languages.
    toggles = {
        'popup_on': 'preview', 'show_hints': 'hints', 'sound_on': 'sound',
        'vibrate_on': 'vibration', 'use_double_space_period': 'double_space',
        'delete_swipe': 'delete_swipe', 'enable_clipboard_history': 'clipboard',
    }
    for language in ('bn', 'en'):
        start(language)
        for enabled in (False, True):
            command('configure', **{'native.' + key: enabled for key in toggles},
                    **{'native.horizontal_space_swipe': 'SWITCH_LANGUAGE' if enabled else 'NONE',
                       'native.vertical_space_swipe': 'TOUCHPAD_MODE' if enabled else 'NONE'})
            screen()
            state = inspect()['controls']
            assert all(state[field] == enabled for field in toggles.values()), state
            assert state['space_horizontal'] == ('SWITCH_LANGUAGE' if enabled else 'NONE'), state
            assert state['space_vertical'] == ('TOUCHPAD_MODE' if enabled else 'NONE'), state
            print('PASS', language, 'shared native controls', enabled, flush=True)
        command('configure')

    # Personal OOV predictions must reach the real strip, not merely persist to disk.
    learned_word = learn_word()
    assert learned_word in offered_after_amar(), learned_word
    print('PASS personal Bangla prediction reaches native strip and is saved', flush=True)

    # The settings app clears the keyboard's learning: marker first, then the keyboard process.
    shell('am', 'start', '-n', PACKAGE + '/.app.MainActivity', '-f', '0x10008000', '--es', 'screen', 'Privacy')
    tap_text('Delete learned words', scroll=True)
    tap_text('Delete')
    tap_text('Learned words deleted')
    marker = app_file('obadh-personal.clear')
    assert marker and int(marker) > 0 and app_file('obadh-personal.bin') is None, marker
    assert learned_word not in offered_after_amar(), learned_word
    print('PASS Delete learned words in the app clears the keyboard, marker', int(marker), flush=True)

    # A marker raised while the keyboard was not running clears the store it loads next.
    learned_word = learn_word()
    assert learned_word.encode() in app_file('obadh-personal.bin')
    shell('am', 'force-stop', PACKAGE)
    raised = str(int(app_file('obadh-personal.clear')) + 1)
    shell('run-as', PACKAGE, 'sh', '-c', 'echo ' + raised + ' > files/obadh-personal.clear')
    # Android picks another keyboard when the selected one is force-stopped.
    shell('ime', 'set', PACKAGE + '/.keyboard.ObadhInputMethodService')
    assert learned_word not in offered_after_amar(), learned_word
    time.sleep(1.5)
    assert learned_word.encode() not in (app_file('obadh-personal.bin') or b''), 'cleared learning is still stored'
    print('PASS a clear marker outlives the keyboard process', flush=True)

    # A restart (as installing swipe typing makes) keeps a word learned just before it: its
    # save waits a second, and the restart comes well inside that.
    def keyboard_pid():
        # pidof exits 1 while the process is gone.
        return subprocess.run(['adb', 'shell', 'pidof', PACKAGE + ':keyboard'], capture_output=True, text=True).stdout.strip()
    start('bn')
    pid = keyboard_pid()
    type_text('amar obadhpunorarombho ')
    command('restart')
    deadline = time.monotonic() + 30
    while keyboard_pid() in ('', pid):
        assert time.monotonic() < deadline, 'the keyboard process did not come back'
        time.sleep(.2)
    start('bn')
    type_text('obadhpunorarombho')
    word = text()
    assert word.encode() in (app_file('obadh-personal.bin') or b''), ('learning waiting for its save was lost', word)
    print('PASS a keyboard restart keeps learning that was waiting for its save', flush=True)
    learned_word = learn_word()
    try:
        for key in ('always_incognito_mode', 'use_personalized_dicts'):
            command('configure', **{'native.' + key: key == 'always_incognito_mode'})
            start('bn')
            type_text('amar ')
            screen()
            assert learned_word not in inspect()['words'], (learned_word, inspect())
            print('PASS Bangla model-only prediction', key, flush=True)
            # The field still ranks as typing does anywhere, and teaches the store nothing.
            type_text('valo')
            screen()
            assert 'ভালো' in inspect()['words'], (key, inspect())
            type_text(' obadhgoponshobdo ')
            word = text().split()[-1]
            time.sleep(1.5)  # past the coalesced write
            assert word.encode() not in (app_file('obadh-personal.bin') or b''), (key, word)
            print('PASS a no-learning field ranks and learns nothing', key, flush=True)
            command('configure', **{'native.always_incognito_mode': False, 'native.use_personalized_dicts': True})
    finally:
        command('configure', **{'native.always_incognito_mode': False})

    # Literal selection and remaining feature regressions.
    reset_learning()
    start('bn')
    command('configure', **{'obadh.auto_insert': True})
    type_text('manus')
    screen()
    state = inspect()
    assert state['labels'][0] == '"মানুস"', state
    command('pick', index=0)
    type_text(' ')
    expect('মানুস ', 'literal candidate is selectable')
    start('bn')
    type_text('manus ')
    expect('মানুস ', 'manual spelling protection persists')
    reset_learning()
    command('configure')

    for language in ('bn', 'en'):
        start(language)
        command('configure', **{'obadh.volume_cursor': True})
        type_text('ami' if language == 'bn' else 'hello')
        command('key', code=32)
        shell('input', 'keyevent', '25')
        type_text('a')
        expect('আমিআ ' if language == 'bn' else 'helloa ', language + ' volume cursor insertion')
        command('configure')

    start('bn')
    fixture = 'Obadh integration clipboard fixture ' + str(time.time_ns())
    command('clipboard', text=fixture)
    screen()
    # Adding a clip may expire old entries; test its presence, not a monotonic count.
    assert hashlib.sha256(fixture.encode()).hexdigest() in inspect()['clip_hashes'], inspect()
    print('PASS native clipboard collection', flush=True)
    command('clipboard', text='Sensitive integration fixture', sensitive=True)
    screen()
    assert hashlib.sha256(b'Sensitive integration fixture').hexdigest() not in inspect()['clip_hashes'], inspect()
    start('bn', field='password')
    command('clipboard', text='Password integration fixture')
    screen()
    assert hashlib.sha256(b'Password integration fixture').hexdigest() not in inspect()['clip_hashes'], inspect()
    print('PASS clipboard excludes sensitive and password fields', flush=True)

    # The engine reads a field's text once the connection holds it, and never a password's.
    # The second field is short, so the tap that focuses it leaves the cursor at its end and
    # only the field's opening reads it.
    start(initial='ভাত খাই ')
    start(initial='আমি ')
    assert inspect()['synced'] == 'আমি ', inspect()['synced']
    for field, initial, typed in (('password', 'hunter2 ', 'zqxv '), ('number', '12345', '678')):
        start(field=field, initial=initial)
        command('selection', position=0)
        command('selection', position=len(initial))
        type_text(typed)
        screen()
        state = inspect()
        assert state['synced'] == 'আমি ', (field, state['synced'])
        # Nor is it ranked: the engine never sees the field's text or its keys.
        assert not any(secret in (state['ranked'] or '') for secret in (initial.strip(), typed.strip())), (field, state['ranked'])
    start('en')
    synced = inspect()['synced']
    start('en', initial='hello there ')
    command('selection', position=0)
    command('selection', position=12)
    screen()
    assert inspect()['synced'] == synced, ('en', synced, inspect()['synced'])
    print('PASS context is read after the field opens, never in password, number or English fields', flush=True)

    # No key, space, commit or cursor move reads a field Obadh does not read, for context or a
    # shortcut, even with a shortcut defined; an ordinary Bangla field is read.
    command('configure', **{'obadh.shortcuts': '[{"t":"eml","e":"name@example.com"}]'})
    try:
        # English first: each field opens in the language the one before it left.
        reads = inspect()['context_reads']
        for language, field, typed in (('en', 'text', 'hello there '), ('bn', 'password', 'ami tumi 12  '),
                                       ('bn', 'number', '12 34 '), ('bn', 'email', 'ami tumi eml  ')):
            start(language, field=field, initial='abc ')
            command('selection', position=0)
            command('selection', position=4)
            type_text(typed)
            screen()
            state = inspect()
            assert state['context_reads'] == reads, (language, field, reads, state['context_reads'])
            context = state['commit_context'] or ''
            assert not any(part in context for part in ['abc'] + typed.split()), (language, field, context)
        start('bn')
        type_text('ami tumi ')
        screen()
        state = inspect()
        assert state['context_reads'] > reads and state['commit_context'] == 'আমি ', state
    finally:
        command('configure')
    print('PASS a literal field or another language is never read for context or a shortcut', flush=True)

    start('bn')
    type_text('ami ')
    command('language', language='en')
    type_text('hello ')
    command('language', language='bn')
    type_text('tumi ')
    expect('আমি hello তুমি ', 'language switches retain text without stale candidates')

    for query in ('heart', 'ভালোবাসা', 'bhalObasa'):
        command('emoji', query=query)
        output = adb('logcat', '-d', '-v', 'raw', '-s', 'ObadhProbeEmoji:I', '*:S')
        found = json.loads(next(line for line in reversed(output.splitlines()) if line.startswith('[')))
        assert found, query
        print('PASS emoji search', query, flush=True)

    # Restore canonical user configuration (probe overrides never change the app settings).
    command('configure')
    print('Native editor regressions passed.', flush=True)


if __name__ == '__main__':
    run()

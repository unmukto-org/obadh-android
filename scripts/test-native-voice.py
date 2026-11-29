#!/usr/bin/env python3
"""Voice typing on the existing emulator, through the debug probe and real toolbar touches.

Recordings are dictated in place of the microphone (debug builds only), so the committed
Bangla can be checked. They come from OBADH_VOICE_EVAL (default
~/Dev/obadh-voice-models/eval/tts200: WAV files and a manifest.json with their references),
the set obadh-ios and obadh-macos test with. The speech model is taken through the app's
own verified download when it is not installed yet.

  ANDROID_SERIAL=emulator-5554 python3 scripts/test-native-voice.py [--measure N] [--microphone]

--measure N   also dictate N recordings one after another and print load time, real-time
              factor, first-text latency and memory.
--microphone  also open the real microphone. Start the emulator with -no-audio first: with
              host audio on, this AVD hangs when the guest starts recording.
"""
import importlib.util
import json
import os
import re
import sys
import time
import unicodedata
from pathlib import Path

assert os.environ.get('ANDROID_SERIAL', '').startswith('emulator-'), 'Select the test emulator with ANDROID_SERIAL'
spec = importlib.util.spec_from_file_location('toolbar', Path(__file__).with_name('test-native-toolbar.py'))
t = importlib.util.module_from_spec(spec); spec.loader.exec_module(t)
n = t.n
EVAL = Path(os.environ.get('OBADH_VOICE_EVAL', Path.home() / 'Dev/obadh-voice-models/eval/tts200'))
MODEL = 'files/voice/bn-streaming-int8-1'
MARKS = '।,?!;:-…“”()."\''


def voice(**extras):
    """Runs a probe voice command and returns the session state it logs."""
    n.adb('logcat', '-c')
    n.command('voice', **extras)
    deadline = time.monotonic() + 5
    while time.monotonic() < deadline:
        output = n.adb('logcat', '-d', '-v', 'raw', '-s', 'ObadhProbeVoice:I', '*:S')
        lines = [line for line in output.splitlines() if line.startswith('{')]
        if lines:
            return json.loads(lines[-1])
        time.sleep(.1)
    raise AssertionError('The probe did not answer; is the Obadh keyboard showing?')


def wait_phase(phase, seconds=12):
    deadline = time.monotonic() + seconds
    while time.monotonic() < deadline:
        state = voice()
        if state['phase'] == phase:
            return state
        time.sleep(.2)
    raise AssertionError(f'Voice typing did not reach {phase}: {state}')


def editor():
    return n.inspect()['editor']


def wait_settled(seconds=20):
    """The recording has been heard to its end: the text stopped growing."""
    previous, since = None, time.monotonic()
    deadline = time.monotonic() + seconds
    while time.monotonic() < deadline:
        current = editor()
        if current != previous:
            previous, since = current, time.monotonic()
        elif current and time.monotonic() - since >= 2.2:
            return current
        time.sleep(.3)
    raise AssertionError('The dictation never settled: ' + repr(previous))


def words(text):
    text = unicodedata.normalize('NFC', text)
    return ''.join(' ' if c in MARKS else c for c in text).split()


def errors(reference, hypothesis):
    """Word-level edit distance."""
    ref, hyp = words(reference), words(hypothesis)
    row = list(range(len(hyp) + 1))
    for i, r in enumerate(ref, 1):
        previous, row[0] = row[0], i
        for j, h in enumerate(hyp, 1):
            previous, row[j] = row[j], min(row[j] + 1, row[j - 1] + 1, previous + (r != h))
    return row[-1], len(ref)


def install_recordings(names):
    n.shell('mkdir', '-p', '/data/local/tmp/obadh-voice-test')
    for name in names:
        n.adb('push', str(EVAL / name), '/data/local/tmp/obadh-voice-test/' + name)
    n.shell('run-as', n.PACKAGE, 'sh', '-c',
            'mkdir -p files/voice-test && cp /data/local/tmp/obadh-voice-test/*.wav files/voice-test/')


def nodes():
    return list(n.screen().iter('node'))


def tap_node(label, seconds=10):
    labels = {label} if isinstance(label, str) else set(label)
    deadline = time.monotonic() + seconds
    while time.monotonic() < deadline:
        for node in nodes():
            if {node.get('text'), node.get('content-desc'), node.get('resource-id')} & labels:
                x0, y0, x1, y1 = map(int, re.findall(r'\d+', node.get('bounds')))
                n.shell('input', 'tap', (x0 + x1) // 2, (y0 + y1) // 2)
                return
        time.sleep(.3)
    raise AssertionError('Not on screen: ' + str(label))


def on_screen(label):
    return any(label in (node.get('text') or '') for node in nodes())


def ensure_model():
    """Installs the model the way a user does: the app's own verified download."""
    if voice()['model']:
        return False
    started = time.monotonic()
    n.shell('am', 'start', '-n', n.PACKAGE + '/.app.MainActivity', '-a', 'org.unmukto.obadh.action.VOICE_TYPING', '-f', '0x14000000')
    assert on_screen('Speech model'), 'The voice typing screen did not open'
    tap_node('Download')
    deadline = time.monotonic() + 600
    while not on_screen('Ready'):
        assert time.monotonic() < deadline, 'The speech model did not finish downloading'
        assert not on_screen("Couldn't download"), 'The download failed'
        time.sleep(2)
    listing = n.shell('run-as', n.PACKAGE, 'ls', '-l', MODEL)
    assert '.part' not in listing and 'encoder.int8.onnx' in listing, listing
    print(f'PASS speech model downloaded, verified and installed by the app in {time.monotonic() - started:.0f} s', flush=True)
    return True


def dictate(recording, before_stop=None):
    """Starts a dictation from a recording with the real microphone key and stops it the same way."""
    assert voice(audio=recording)['phase'] == 'IDLE'
    t.tap('Voice typing')
    assert voice()['active']
    wait_phase('LISTENING')
    controls = t.controls()
    assert 'Cancel voice typing' in controls and 'Stop voice typing' in controls, controls
    assert 'Clipboard' not in controls and 'Keyboard tools' not in controls, controls
    heard = wait_settled()
    if before_stop:
        before_stop()
    t.tap('Stop voice typing')
    state = wait_phase('IDLE')
    assert list(t.controls())[-1] == 'Voice typing', t.controls()
    return heard, state


def measure(manifest, count):
    rows = []
    for item in manifest[:count]:
        n.start('bn')
        idle = voice()['pss_kb']
        voice(audio=item['wav'], action='press')
        wait_phase('LISTENING')
        peak = 0
        previous, since = None, time.monotonic()
        while True:
            state = voice()
            peak = max(peak, state['pss_kb'])
            current = editor()
            if current != previous:
                previous, since = current, time.monotonic()
            elif time.monotonic() - since >= 2.2:
                break
        voice(action='press')
        state = wait_phase('IDLE')
        wrong, total = errors(item['ref'], editor())
        rows.append(dict(state, idle_pss_kb=idle, peak_pss_kb=peak, wrong=wrong, words=total))
        print(f"  {item['wav']}: load {state['load_seconds']:.2f} s, first text {state['first_text_ms']} ms, "
              f"stop to final {state['finish_ms']} ms, RTF {state['rtf']:.3f}, PSS {idle // 1024} -> {peak // 1024} MB, "
              f"{wrong}/{total} word errors", flush=True)
    time.sleep(5)
    after = voice()['pss_kb']
    median = lambda key: sorted(r[key] for r in rows)[len(rows) // 2]
    print(f"MEASURED over {len(rows)} recordings: load median {median('load_seconds'):.2f} s (max {max(r['load_seconds'] for r in rows):.2f}), "
          f"first text median {median('first_text_ms')} ms (max {max(r['first_text_ms'] for r in rows)}), "
          f"stop to final median {median('finish_ms')} ms, RTF median {median('rtf'):.3f} (max {max(r['rtf'] for r in rows):.3f}), "
          f"PSS idle {rows[0]['idle_pss_kb'] // 1024} MB, peak {max(r['peak_pss_kb'] for r in rows) // 1024} MB, "
          f"{after // 1024} MB five seconds after the last one, "
          f"word error rate {sum(r['wrong'] for r in rows) / sum(r['words'] for r in rows):.1%}", flush=True)


def run():
    measure_count = int(sys.argv[sys.argv.index('--measure') + 1]) if '--measure' in sys.argv else 0
    manifest = json.loads((EVAL / 'manifest.json').read_text())
    # Two read sentences with no English in them: the model's home ground.
    clips = [item for item in manifest if item['source'] == 'dakshina'][:2]
    n.shell('ime', 'set', n.PACKAGE + '/.keyboard.ObadhInputMethodService')
    n.shell('pm', 'grant', n.PACKAGE, 'android.permission.RECORD_AUDIO')
    t.start('bn')
    state = voice(audio='mic')
    assert state['available'], 'This build has no speech runtime: run scripts/build-sherpa-onnx-android.sh'
    install_recordings([item['wav'] for item in (manifest[:measure_count] + clips)])
    if ensure_model():
        t.start('bn')

    home = t.controls()
    assert list(home)[-1] == 'Voice typing' and home['Voice typing']['enabled'], home
    print('PASS the microphone key is on the toolbar', flush=True)

    # Dictation after a word being typed: that word is committed first, then a space, then the speech.
    n.type_text('ami')
    n.screen()
    heard, state = dictate(clips[0]['wav'])
    final = editor()
    assert final.startswith('আমি ') and final == final.strip(), repr(final)
    wrong, total = errors(clips[0]['ref'], final[len('আমি '):])
    assert wrong <= max(1, total // 5), (wrong, total, final, clips[0]['ref'])
    assert words(heard) == words(final)[:len(words(heard))], 'Text shown while listening changed at the stop'
    assert not any(c in final for c in 'abcdefghijklmnopqrstuvwxyz.'), repr(final)
    assert state['load_seconds'] > 0 and state['first_text_ms'] > 0 and 0 < state['rtf'] < 1, state
    print(f"PASS a recording is dictated after the typed word: {wrong}/{total} word errors, model loaded in "
          f"{state['load_seconds']:.2f} s, first text after {state['first_text_ms']} ms, real-time factor {state['rtf']:.3f}", flush=True)

    # The next typed word brings its own space, and the session left nothing running.
    n.type_text('ami ')
    assert editor() == final + ' আমি ', repr(editor())
    assert voice()['phase'] == 'IDLE'
    print('PASS typing continues after a dictation with a space', flush=True)

    # Punctuation keys place marks while dictating; the full stop gives the daari.
    t.start('bn')
    _, state = dictate(clips[1]['wav'], before_stop=lambda: (n.command('key', code=46), time.sleep(.3), n.command('key', code=63)))
    final = editor()
    assert final.endswith('।?') and '.' not in final and ' ।' not in final, repr(final)
    wrong, total = errors(clips[1]['ref'], final)
    assert wrong <= max(1, total // 5), (wrong, total, final)
    print('PASS punctuation keys place marks and the full stop gives the daari', flush=True)

    # Cancel drops the word still forming and keeps the settled ones.
    t.start('bn')
    voice(audio=clips[0]['wav'], action='press')
    wait_phase('LISTENING')
    time.sleep(2.5)
    shown = editor()
    t.tap('Cancel voice typing')
    assert wait_phase('IDLE')['label'] == ''
    kept = editor()
    assert kept and shown.startswith(kept) and words(kept) == words(clips[0]['ref'])[:len(words(kept))], (shown, kept)
    print('PASS cancel keeps the settled words and drops the forming one', flush=True)

    # A typed letter ends the dictation at once, keeps what was heard and is then typed.
    t.start('bn')
    voice(audio=clips[0]['wav'], action='press')
    wait_phase('LISTENING')
    time.sleep(2.5)
    n.type_text('ami')
    assert voice()['phase'] == 'IDLE'
    typed = editor()
    assert typed.endswith(' আমি') and len(words(typed)) >= 2, repr(typed)
    print('PASS a typed letter ends the dictation and keeps its text', flush=True)

    # Shift and the symbols page do not end it: that is how ? and ! are reached.
    t.start('bn')
    voice(audio=clips[0]['wav'], action='press')
    wait_phase('LISTENING')
    n.command('key', code=-202)
    n.command('key', code=-201)
    assert voice()['phase'] == 'LISTENING'
    # Moving the cursor does: the text is not the dictation's any more.
    time.sleep(2)
    n.command('selection', position=0)
    wait_phase('IDLE', 5)
    moved = editor()
    time.sleep(1.5)
    assert editor() == moved and moved, 'Text changed after the cursor moved'
    print('PASS layout keys keep listening and a cursor move ends the dictation', flush=True)

    # Leaving the field ends it, and nothing is written into the next one.
    t.start('bn')
    voice(audio=clips[0]['wav'], action='press')
    wait_phase('LISTENING')
    time.sleep(1.5)
    t.start('bn', field='email')
    assert voice()['phase'] == 'IDLE'
    time.sleep(1.5)
    assert editor() == '', repr(editor())
    print('PASS leaving the field ends the dictation and the next field stays empty', flush=True)

    # A password field has no microphone key and never records.
    t.start('bn', field='password')
    assert 'Voice typing' not in t.controls()
    state = voice(audio=clips[0]['wav'], action='press')
    assert state['phase'] == 'IDLE' and 'password' in state['label'], state
    time.sleep(1.5)
    assert editor() == '' and voice()['phase'] == 'IDLE'
    print('PASS no voice typing in a password field', flush=True)

    # Without the model the key opens the app's voice typing screen instead of recording.
    t.start('bn')
    n.shell('run-as', n.PACKAGE, 'mv', MODEL, MODEL + '.aside')
    try:
        assert not voice()['model']
        t.tap('Voice typing')
        assert on_screen('Speech model') and on_screen('Download'), 'The voice typing screen did not open'
    finally:
        n.shell('run-as', n.PACKAGE, 'mv', MODEL + '.aside', MODEL)
    print('PASS a missing model opens the download screen', flush=True)

    # Without the permission the key shows Android's dialog over the app being typed in.
    # Revoking kills the app, as Android does; the keyboard comes back with the editor.
    n.shell('pm', 'revoke', n.PACKAGE, 'android.permission.RECORD_AUDIO')
    n.shell('pm', 'clear-permission-flags', n.PACKAGE, 'android.permission.RECORD_AUDIO', 'user-set', 'user-fixed')
    try:
        t.start('bn')
        assert not voice()['permission']
        for attempt in range(2):
            t.tap('Voice typing')
            # Android's second refusal is "Don't allow" for good, under another id.
            tap_node(('com.android.permissioncontroller:id/permission_deny_button',
                      'com.android.permissioncontroller:id/permission_deny_and_dont_ask_again_button'), 8)
            time.sleep(1)
            t.start('bn')
            assert voice()['phase'] == 'IDLE' and not voice()['permission']
        # Refused twice: Android shows no dialog any more, so Obadh says where to allow it.
        t.tap('Voice typing')
        assert on_screen('Obadh cannot use the microphone'), 'No explanation after the dialog stopped appearing'
        assert any(node.get('resource-id') == 'android:id/button1' and node.get('text', '').lower() == 'open settings' for node in nodes())
        tap_node('android:id/button2')  # Cancel
    finally:
        n.shell('pm', 'grant', n.PACKAGE, 'android.permission.RECORD_AUDIO')
        n.shell('pm', 'clear-permission-flags', n.PACKAGE, 'android.permission.RECORD_AUDIO', 'user-set', 'user-fixed')
    t.start('bn')
    assert voice()['permission']
    print('PASS the permission dialog, a refusal and the blocked state', flush=True)

    if '--microphone' in sys.argv:
        # The real AudioRecord, opened by the input method. The emulator hears nothing, so
        # the dictation must end by itself after eight seconds of silence, with no text.
        t.start('bn')
        voice(audio='mic')
        t.tap('Voice typing')
        wait_phase('LISTENING')
        assert 'RECORD_AUDIO: allow' in n.shell('cmd', 'appops', 'get', n.PACKAGE, 'RECORD_AUDIO')
        recording = n.adb('shell', 'dumpsys audio | grep "pack:' + n.PACKAGE + '" | tail -1')
        assert 'VOICE_RECOGNITION' in recording and 'not silenced' in recording, recording
        state = wait_phase('IDLE', 14)
        assert editor() == '' and 7.5 < state['audio_seconds'] < 11, state
        assert 'RECORD_AUDIO: allow' in n.shell('cmd', 'appops', 'get', n.PACKAGE, 'RECORD_AUDIO')
        assert '(running)' not in n.shell('cmd', 'appops', 'get', n.PACKAGE, 'RECORD_AUDIO'), 'The microphone is still open'
        print(f"PASS the keyboard records with the real microphone and stops after {state['audio_seconds']:.1f} s of silence", flush=True)

    if measure_count:
        measure(manifest, measure_count)
    print('Native voice typing checks passed.', flush=True)


if __name__ == '__main__':
    try:
        run()
    finally:
        n.command('voice', audio='mic', action='cancel')
        n.command('configure', **{'native.suggest_clipboard_content': True, 'native.next_word_prediction': True})

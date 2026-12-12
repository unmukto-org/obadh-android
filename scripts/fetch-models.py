#!/usr/bin/env python3
"""Fetch the model files the APK bundles, each verified by SHA-256.

The engine's six files come from the `models.lock` inside the obadh_engine crate that Cargo
resolves for rust/obadh-jni, so the models always match the engine version the app is built
against. The emoji panel's two catalogs are pinned below. Nothing here is committed to git:
the files land in app/src/main/assets/ObadhModels (ignored).

  python3 scripts/fetch-models.py                     # fetch what is missing or stale
  python3 scripts/fetch-models.py --from ../obadh_engine/models   # reuse verified local copies
  python3 scripts/fetch-models.py --check             # verify only, never download
"""
import argparse
import hashlib
import json
import os
import pathlib
import shutil
import subprocess
import sys
import tempfile
import urllib.request

ROOT = pathlib.Path(__file__).resolve().parents[1]
ASSETS = ROOT / "app/src/main/assets/ObadhModels"
JNI = ROOT / "rust/obadh-jni/Cargo.toml"

# The emoji panel's catalog and Bangla search index: app assets, shared byte for byte with iOS.
PANEL = [
    ("emoji/emoji.bin", "gh:unmukto-org/obadh-ios@cf121e374d8559420a093bea3e37a1f79d787c71/Resources/ObadhModels/emoji/emoji.bin",
     "c835afacc73d83ecdc306f5fae5c6cb43a69711233d3c0f986fb512a525d7eb3"),
    ("emoji/emoji-bn-search.bin", "gh:unmukto-org/obadh-ios@cf121e374d8559420a093bea3e37a1f79d787c71/Resources/ObadhModels/emoji/emoji-bn-search.bin",
     "fee37f545a3b2230365bee4c760f6ed1ecb2c52b4a7f52204169d946d4f5754d"),
]


def sha256(path):
    digest = hashlib.sha256()
    with open(path, "rb") as f:
        for block in iter(lambda: f.read(1 << 20), b""):
            digest.update(block)
    return digest.hexdigest()


def engine_lock():
    """models.lock of the obadh_engine package Cargo resolves for the JNI crate."""
    # A Gradle build started from an IDE may not have ~/.cargo/bin on its PATH.
    cargo = shutil.which("cargo") or str(pathlib.Path.home() / ".cargo/bin/cargo")
    metadata = json.loads(subprocess.check_output(
        [cargo, "metadata", "--format-version", "1", "--manifest-path", str(JNI), "--locked"],
        cwd=JNI.parent))
    engines = [p for p in metadata["packages"] if p["name"] == "obadh_engine"]
    if len(engines) != 1:
        sys.exit("fetch-models: rust/obadh-jni must resolve exactly one obadh_engine")
    engine = engines[0]
    lock = pathlib.Path(engine["manifest_path"]).parent / "models.lock"
    if not lock.exists():
        sys.exit(f"fetch-models: obadh_engine {engine['version']} ships no models.lock")
    return engine["version"], lock


def parse_lock(path):
    entries = []
    for line in path.read_text().splitlines():
        line = line.strip()
        if not line or line.startswith("#"):
            continue
        name, source, digest, size = line.split()
        entries.append((name, source, digest, int(size)))
    return entries


def url(source):
    scheme, rest = source.split(":", 1)
    repo, rest = rest.split("@", 1)
    commit, path = rest.split("/", 1)
    if scheme == "hf":
        return f"https://huggingface.co/{repo}/resolve/{commit}/{path}"
    if scheme == "gh":
        return f"https://raw.githubusercontent.com/{repo}/{commit}/{path}"
    raise ValueError(f"unknown source {source}")


def fetch(name, source, digest, local_dirs, check_only):
    target = ASSETS / name
    if target.exists() and sha256(target) == digest:
        return "ok"
    if check_only:
        return "missing" if not target.exists() else "mismatch"
    target.parent.mkdir(parents=True, exist_ok=True)
    for directory in local_dirs:
        candidate = pathlib.Path(directory) / pathlib.Path(name).name
        if candidate.exists() and sha256(candidate) == digest:
            shutil.copyfile(candidate, target)
            return f"copied from {directory}"
    if source == "-":
        sys.exit(f"fetch-models: {name} has no download source; place it in a --from directory")
    with tempfile.NamedTemporaryFile(dir=target.parent, prefix=f".{target.name}.", delete=False) as tmp:
        try:
            request = urllib.request.Request(url(source), headers={"User-Agent": "obadh-android-build"})
            with urllib.request.urlopen(request, timeout=120) as response:
                shutil.copyfileobj(response, tmp)
            tmp.close()
            actual = sha256(tmp.name)
            if actual != digest:
                sys.exit(f"fetch-models: {name} checksum mismatch ({actual})")
            os.replace(tmp.name, target)
        finally:
            if os.path.exists(tmp.name):
                os.unlink(tmp.name)
    return "downloaded"


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--from", dest="local", action="append", default=[], help="directory of verified copies to reuse")
    parser.add_argument("--lock", type=pathlib.Path, help="models.lock to read instead of the resolved crate's")
    parser.add_argument("--check", action="store_true", help="verify only; exit 1 when anything is missing or stale")
    options = parser.parse_args()
    if options.lock:
        version, lock = "(given lock)", options.lock
    else:
        version, lock = engine_lock()
    entries = [(f"engine/{n}", s, d, b) for n, s, d, b in parse_lock(lock)] + [(n, s, d, None) for n, s, d in PANEL]
    expected = {name for name, *_ in entries}
    failed = False
    for name, source, digest, _ in entries:
        result = fetch(name, source, digest, options.local, options.check)
        failed |= result in ("missing", "mismatch")
        print(f"{result:>12}  {name}")
    # Anything else under the asset root would ship in the APK unverified.
    for path in sorted(ASSETS.rglob("*")) if ASSETS.exists() else []:
        rel = path.relative_to(ASSETS).as_posix()
        if path.is_file() and rel not in expected:
            if options.check:
                print(f"{'unexpected':>12}  {rel}")
                failed = True
            else:
                path.unlink()
                print(f"{'removed':>12}  {rel}")
    if not options.check:
        for directory in sorted((p for p in ASSETS.rglob("*") if p.is_dir()), reverse=True):
            if not any(directory.iterdir()):
                directory.rmdir()
    print(f"obadh_engine {version} models: {'NOT READY' if failed else 'verified'} in {ASSETS.relative_to(ROOT)}")
    sys.exit(1 if failed else 0)


if __name__ == "__main__":
    main()

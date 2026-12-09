#!/usr/bin/env python3
"""Build the bundled US+UK offline word list from pinned ESDB archives."""
from __future__ import annotations
import hashlib
import io
import pathlib
import urllib.request
import zipfile

ROOT = pathlib.Path(__file__).resolve().parents[1]
ASSET_DIR = ROOT / "app/src/main/assets"
RELEASE = "2026.02.25"
SOURCES = [
    (
        "wordlist-en_US-2026.02.25.zip",
        "caeb6ee6a38e98ccbd6e5c717889a1bab68073dcba8a9c0ca6570641926913e9",
        "en_US.txt",
        "README_en_US.txt",
    ),
    (
        "wordlist-en_GB-ise-2026.02.25.zip",
        "7ddd492ebb697bd231be0c2df3343d11b90002804a0d2a0d73760085d9293ff625",
        "en_GB-ise.txt",
        "README_en_GB-ise.txt",
    ),
]
BASE = "https://downloads.sourceforge.net/project/wordlist/speller/" + RELEASE + "/"

def fetch(name: str, expected_sha256: str) -> bytes:
    request = urllib.request.Request(BASE + name, headers={"User-Agent": "GyanKeyboardDictionaryBuilder/1.0"})
    with urllib.request.urlopen(request, timeout=60) as response:
        data = response.read()
    actual = hashlib.sha256(data).hexdigest()
    if actual != expected_sha256:
        raise RuntimeError(f"SHA-256 mismatch for {name}: {actual}")
    return data

def main() -> None:
    words: set[str] = set()
    notices: list[str] = []
    for archive_name, digest, word_file, readme_file in SOURCES:
        archive = fetch(archive_name, digest)
        with zipfile.ZipFile(io.BytesIO(archive)) as zf:
            raw_words = zf.read(word_file).decode("utf-8")
            for line in raw_words.splitlines():
                word = "".join(c for c in line.strip().lower() if "a" <= c <= "z")
                if 2 <= len(word) <= 32:
                    words.add(word)
            notices.append(f"===== {readme_file} =====\n" + zf.read(readme_file).decode("utf-8"))
    ASSET_DIR.mkdir(parents=True, exist_ok=True)
    output = ASSET_DIR / "english_words_both.txt"
    output.write_text("\n".join(sorted(words)) + "\n", encoding="utf-8")
    (ASSET_DIR / "THIRD_PARTY_NOTICES_ESDB.txt").write_text(
        "\n\n".join(notices), encoding="utf-8"
    )
    print(f"Built {output}: {len(words)} unique normalized words")

if __name__ == "__main__":
    main()

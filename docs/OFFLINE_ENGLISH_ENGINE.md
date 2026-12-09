# Gyan Offline English Engine

## User-selected behaviour
- Dialect: **Both US and UK English**.
- AutoCorrect: **automatic only for high-confidence corrections**.
- The combined dictionary is the union of the approved en_US and en_GB word lists. Both spellings remain valid (e.g. `color` and `colour`); the engine does not convert one accepted regional spelling into the other.
- Dictionary loading and lookups are intended to run entirely on-device.

## Oxford licensing
Do not bundle Oxford Dictionaries / Oxford English Dictionary content without a written licence explicitly permitting local storage and redistribution in an Android app. Oxford's API FAQ says caching or offline saving is permitted only under an Enterprise licence. Oxford Dictionaries and the Oxford English Dictionary are distinct products.
- https://developer.oxforddictionaries.com/faq
- https://developer.oxforddictionaries.com/signup-enterprise

## Candidate word-list source: ESDB / SCOWL
The English Speller Database release dated 2026-02-25 publishes separate en_US and en_GB word-list archives. The release README says large dictionaries include common variants but may also include uncommon valid words and occasional errors. For the first production asset, use the regular lists, then combine US and UK spellings without importing definitions.
- https://sourceforge.net/projects/wordlist/files/speller/latest/
- https://wordlist.aspell.net/news/
- https://github.com/en-wl/wordlist

The upstream README grants permission to use, copy, modify, distribute and sell SCOWLv2 or word lists created from it, provided the copyright notice appears in all copies and both copyright and permission notices appear in supporting documentation. Preserve complete upstream notices with the app. The list is supplied without warranty. Review all component notices from the exact archives before shipping.

## Bundled asset generation
The two supplied regular archives were inspected and matched the pinned ESDB 2026.02.25 files. The US archive contains 99,619 normalized unique entries and the GB-ise archive 99,272; their union contains **102,492 unique normalized words** (the normalization is lowercase ASCII letters only, matching this prototype's trie tokenizer).

`scripts/build_offline_english_dictionary.py` downloads those exact two release archives at build time, verifies their SHA-256 checksums, merges and deduplicates the word lists, and generates `app/src/main/assets/english_words_both.txt`. It also embeds both complete upstream README notices in `app/src/main/assets/THIRD_PARTY_NOTICES_ESDB.txt`. The Android CI runs this generator before Gradle tests/builds, so the generated dictionary is packaged in the APK without committing a large generated text file.

Do not use the `-large` archives initially: upstream warns that they include uncommon words and may contain misspelled or invalid entries, which can create false AutoCorrect results.

## Automatic correction policy in this isolated prototype
- Only lowercase ASCII words of at least four letters are eligible.
- Exact dictionary words are never changed, including either regional spelling.
- A replacement is returned only when exactly one candidate exists at edit distance 1.
- Mixed-case words, short words, punctuation-bearing words, and ambiguous candidates are not automatically changed.
- Load and query off the keyboard UI thread.

This is a conservative safety baseline, not a claim of perfect accuracy. Evaluate against a typo test set and real-device usage before connecting to AutoCorrect.

## Isolation / production gates
- This code is not connected to `AIKeyboardService` or the existing system `SpellCheckerSession`.
- PR #44, main, the existing working branch, key mapping, keyboard layout and settings are not modified by this PR.
- Before integration: add the licensed word-list asset and notices, add regression tests, benchmark load/memory/latency on low- and mid-range devices, and integrate behind a separate feature flag.

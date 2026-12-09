# Gyan Offline English Engine (isolated draft)

## Scope
This branch adds a standalone trie-based spelling suggestion engine. It is **not connected**
to the live keyboard service or AutoCorrect. Existing typing, key mapping, settings, and
the current system SpellCheckerSession flow remain unchanged.

## Oxford dictionary licensing
Do not bundle Oxford Dictionaries / Oxford English Dictionary content without a written
licence that explicitly permits local storage and redistribution inside an Android app.
Oxford's API FAQ says offline caching/storage requires an Enterprise licence; the Enterprise
licensing page describes offline dataset licensing and pricing. Oxford Dictionaries and the
Oxford English Dictionary are also different products.

References:
- https://developer.oxforddictionaries.com/faq
- https://developer.oxforddictionaries.com/signup-enterprise

## Proposed word-list source
Evaluate SCOWL (Spell Checker Oriented Word Lists) for the initial English spelling list.
It supports American, British, Canadian and Australian variants and has a permissive
redistribution notice, but the exact upstream release and its full copyright/notice files
must be pinned and included before bundling the generated word list.

- https://wordlist.aspell.net/
- https://github.com/en-wl/wordlist

Do not copy word definitions or Oxford entries. This engine needs spelling words and
optional frequency values, not dictionary definitions.

## Asset format
When the approved SCOWL list is selected, add:
`app/src/main/assets/english_words.txt`

UTF-8, one lowercase word per line. Optional tab-separated frequency:
`keyboard\t950`

Include all applicable upstream copyright and permission notices in the app's third-party
notices. Choose US or UK spelling as the default, and consider an explicit spelling-region
setting later.

## Integration plan (not performed here)
1. Pin an approved word-list release and add its complete notices.
2. Benchmark asset size, load time, memory, and suggestion latency on a real low/mid-range phone.
3. Add unit tests for exact words, insertions, deletions, substitutions, case preservation,
   punctuation, names, Hinglish, and words that must not be auto-replaced.
4. Run the engine off the UI thread and show suggestions first; do not auto-replace until
   confidence and regression tests are validated.
5. Integrate behind a separate setting/feature flag only after explicit review.

## API
`OfflineEnglishDictionary.load(inputStream)` builds the trie; call on a worker thread.
`suggest(word, maxDistance = 2, limit = 3)` returns candidates ordered by edit distance,
then frequency. The current implementation uses Levenshtein distance and is a first
prototype, not yet a production-optimized SymSpell implementation.

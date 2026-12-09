# Gyan Offline English Engine (isolated draft)

## Scope
This branch adds a standalone trie-based offline spelling suggestion prototype. It is not
connected to AIKeyboardService or the current AutoCorrect flow. Existing typing, key mapping,
settings and the current system SpellCheckerSession remain unchanged.

## Oxford dictionary licensing
Do not bundle Oxford Dictionaries / Oxford English Dictionary content without a written
licence that explicitly permits local storage and redistribution inside an Android app.
Oxford's API FAQ says offline caching/storage requires an Enterprise licence. Oxford
Dictionaries and the Oxford English Dictionary are different products.

References:
- https://developer.oxforddictionaries.com/faq
- https://developer.oxforddictionaries.com/signup-enterprise

## Candidate word-list source
Evaluate SCOWL (Spell Checker Oriented Word Lists) for the initial English spelling list.
It supports US, UK, Canadian and Australian variants. Pin the exact upstream release and
include all applicable copyright and permission notices before bundling any generated list.

- https://wordlist.aspell.net/
- https://github.com/en-wl/wordlist

This engine needs spelling words and optional frequency values, not Oxford definitions.

## Asset format
After licence review, add app/src/main/assets/english_words.txt as UTF-8, one lowercase
word per line. Optional tab-separated frequency: keyboard\t950. Include complete upstream
notices in third-party notices. Choose US or UK spelling as the default; a region setting
can follow later.

## Production gates
1. Pin an approved word-list release and add its complete notices.
2. Benchmark asset size, load time, memory and suggestion latency on a real low/mid-range phone.
3. Add tests for exact words, insertion, deletion, substitution, case, punctuation, names,
   Hinglish and words that must not be auto-replaced.
4. Run lookups off the UI thread; show suggestions first.
5. Integrate behind a separate setting only after regression tests and explicit review.

## API
OfflineEnglishDictionary.load(inputStream) builds the trie on a worker thread.
suggest(word, maxDistance = 2, limit = 3) returns candidates ordered by edit distance,
then frequency. This is a first prototype using trie-pruned Levenshtein search, not yet a
production-optimized SymSpell implementation.

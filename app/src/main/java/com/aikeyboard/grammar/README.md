# Gyan Keyboard Offline Grammar Engine

The offline grammar engine is isolated from the existing AI features and is integrated
into the keyboard only through its English sentence-correction path. The cloud grammar
requests on Space and sentence punctuation have been replaced with local analysis on this
feature branch. Other AI features/providers remain unchanged.

## Current implementation
- Conservative English/Hindi/Roman-Hindi language gate.
- Deterministic, high-confidence subject/auxiliary agreement rules.
- SymSpell-style delete index with frequency-ranked suggestion API.
- Conservative spelling auto-correction: only a unique nearest candidate at edit distance 1
  is auto-applied; ambiguous and distance-2 candidates remain suggestions only.
- Bundled English wordlist asset and Android asset loader.
- Dictionary index is built on a background IO thread at keyboard service startup.
- Space-triggered sentence correction and punctuation-triggered grammar suggestions use
  the offline engine; no network call is made by those paths.
- Sensitive fields are still excluded by the keyboard service's existing guard.

## Dictionary asset provenance
- Asset: `app/src/main/assets/grammar/en_frequency.tsv`
- 82,128 distinct lowercase alphabetic entries, merged from official American English
  and British English (-ise) generated wordlists.
- Upstream: `https://github.com/en-wl/wordlist-diff`
- Pinned upstream commit: `fb126c0b3666c73ee6e2e76a0302c3725cca0ac7`
- Source file blob IDs:
  - `en_US.txt`: `2f851e84a7f58f928f0ca852ee3c156381a8ca54`
  - `en_GB-ise.txt`: `ad745c6ba11bb6d5c7a3917d5ba441a2d3a39ea4`
- Word entries currently carry neutral frequency `1`; this source list is a spelling
  vocabulary, not a word-frequency corpus. Do not interpret these values as measured usage.
- The combined source excludes Australian spelling data and generated lists larger than
  size 80. The upstream copyright notice is bundled at
  `app/src/main/assets/grammar/SCOWL-COPYRIGHT.txt`.
- The asset currently occupies about 0.95 MB as TSV. The in-memory delete index is larger;
  measure actual heap use and cold-start time on target devices before optimizing or
  claiming the selected 20–50 MB runtime budget.

## Keyboard integration
- Engine loading is asynchronous on `Dispatchers.IO`; typing remains available if asset
  loading fails.
- English sentence correction runs off the main thread and revalidates editor text before
  applying a result.
- Roman-Hindi and Devanagari text are not passed to the correction engine.
- The existing Android spell-checker word-autocorrect path is retained only when the
  Smart Grammar setting is disabled; Smart Grammar uses the offline sentence engine.

## Remaining work
1. Add broader, evidence-reviewed grammar rules and a much larger positive/negative test set.
2. Add dictionary load/lookup benchmarks and heap measurements on API 23+ devices.
3. Validate real keyboard behavior in common apps, including cursor movement, selections,
   punctuation, multiline text and rapid typing.
4. Improve English language identification and expand Roman-Hindi regression coverage.
5. Add an opt-in/rollback setting before merging this feature branch into the stable line.

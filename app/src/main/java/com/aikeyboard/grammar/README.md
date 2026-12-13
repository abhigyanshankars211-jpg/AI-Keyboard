# Gyan Keyboard Offline Grammar Engine

This package is an isolated, Kotlin-only first implementation slice. It is not wired into
AIKeyboardService and does not change the existing cloud grammar path or keyboard behavior.

## Current implementation
- Conservative English/Hindi/Roman-Hindi language gate.
- Deterministic, high-confidence subject/auxiliary agreement rules.
- SymSpell-style delete index with frequency-ranked suggestions.
- Explicit TSV dictionary loader: `word<TAB>frequency`.
- No network calls and no bundled third-party word list.

## Not yet included
- A production English vocabulary pack.
- A reviewed spelling auto-replacement policy.
- Broad tense, article, preposition or contextual grammar coverage.
- Keyboard service integration and UI/undo wiring.

## Data and licensing gate
Do not bundle a word list until its exact release, source URL, license text, attribution
requirements and redistribution rights are recorded. Keep code licensing separate from
dictionary-data licensing. Store third-party notices with the app distribution.

## Next milestones
1. Select and audit a balanced English dictionary/frequency dataset.
2. Add a reproducible asset-pack generation script and checksum.
3. Add unit tests for language gating, spelling candidates and grammar rules.
4. Benchmark memory, cold-start and P50/P95 latency on API 23+ devices.
5. Integrate behind a feature flag only after regression tests pass.

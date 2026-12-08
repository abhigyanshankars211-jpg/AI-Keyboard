# AI Keyboard stability and release policy

## Protected baseline
- `stability/candidate-2026-12-08` is the frozen candidate snapshot created from the voice-restoration branch.
- Do not develop directly on this baseline. Create one focused branch per change.
- Do not merge a feature branch into `main` or the candidate baseline without explicit owner approval.
- Keep the pre-stability backup branch unchanged.

## Change boundaries
- Preserve existing SharedPreferences keys and stored values. Never rename, remove, or repurpose a key without a reviewed migration.
- New preferences must have backward-compatible defaults and must not overwrite existing values.
- Do not change Gyan AI backend URLs, model/provider order, API credentials, request routing, or timeout behavior as part of unrelated feature work.
- Avoid broad rewrites. Keep each PR limited to the files required for its stated purpose.
- Include a list of changed files and explicitly state which existing features/settings were intentionally left untouched.

## Required validation for every PR
1. Review the diff against the intended base and reject unrelated file changes.
2. Run Android CI and require a successful debug/release build as applicable.
3. Run available unit tests.
4. Verify existing settings survive an app update, including ON/OFF states.
5. Device smoke test: keyboard launch, alphabet/symbol layouts, typing/backspace/space, toolbar actions, Gyan AI, AI Write, Smart Reply, voice toggles/TTS, Tools, PDF and image tools.
6. Confirm no secrets, keystore files, API keys, or generated build outputs were added to Git.
7. Keep the PR draft until CI and device checks pass. Merge only after explicit owner approval.

## Rollback
- Keep the last known-good APK and source commit recorded for every release.
- If a regression appears, stop further rollout and revert the focused PR or reinstall the previous known-good APK.
- Never force-push or rewrite the stable baseline.

## Release status
The candidate branch is a build-validated candidate, not a device-verified stable release. Promote it only after the owner completes the device smoke test.

# Release regression checklist

Use this checklist before promoting any AI Keyboard update.

## Automated
- [ ] Android debug build passes
- [ ] Android release build passes (when producing a release)
- [ ] Unit tests pass
- [ ] PR diff contains only intended files
- [ ] No API keys, credentials, signing keys, or generated outputs are committed

## Existing behavior (physical device)
- [ ] Keyboard opens and switches between alphabet and symbols layouts
- [ ] Typing, backspace, long-press number hints, and space/auto-space work
- [ ] Toolbar order and actions remain unchanged
- [ ] Gyan AI responds using the existing backend/model configuration
- [ ] AI Write and Smart Reply work
- [ ] Piano Key Tone toggle persists
- [ ] Alphabet Voice and Number Voice toggles persist and speak correctly
- [ ] Word Pop-up and Word Voice toggles persist and behave independently
- [ ] Tools, Clipboard History, PDF Tools, and Image Compressor work
- [ ] Settings remain unchanged after updating over the previous APK

## Sign-off
- Tested APK version/build:
- Device and Android version:
- Tester:
- Date:
- Result / issues:

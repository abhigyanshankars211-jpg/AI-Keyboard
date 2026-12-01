# AI Keyboard

A native Android keyboard with an integrated multi-provider AI assistant.

## Current milestone: Phase 1 foundation

- Native Android Input Method Service (IME)
- English QWERTY keyboard
- Shift, delete, enter, space and basic symbol layout
- Setup screen to enable and select the keyboard
- GitHub Actions cloud build for a debug APK

## Build without installing Android SDK locally

Every push to `main` triggers **Android CI**. When the workflow succeeds, download the `ai-keyboard-debug-apk` artifact from the Actions run.

## Install

1. Download and extract the APK artifact.
2. Install the APK on your Android device (allow installation from the source if Android asks).
3. Open AI Keyboard.
4. Tap **Enable AI Keyboard** and enable it in system settings.
5. Return and tap **Choose AI Keyboard**.

## Privacy

The initial keyboard does not send typed text to any AI service and does not store keystrokes. AI toolbar actions are placeholders until the provider integration milestone is implemented.

## Planned

- AI chat and writing assistant
- OpenAI, Gemini, Claude, DeepSeek, Mistral and compatible providers
- Explicit user-submitted text only
- Voice input and optional spoken responses
- Secure backend and provider credential management

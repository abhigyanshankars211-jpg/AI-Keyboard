# AI Keyboard development roadmap

## Milestone 1 — Android keyboard foundation
- [x] Native Android IME service registration
- [x] Basic QWERTY and symbol layouts
- [x] Keyboard enable/select setup screen
- [x] GitHub Actions debug APK workflow

## Milestone 2 — AI integration foundation
- [x] Provider-independent AI interface
- [x] Provider catalog for OpenAI, Gemini, Claude, DeepSeek and Mistral
- [ ] Secure credential flow
- [ ] Backend API gateway
- [ ] Streaming responses and cancellation
- [ ] Model selector in keyboard UI

## Milestone 3 — User-facing AI tools
- [ ] In-keyboard AI chat panel
- [ ] Rewrite, grammar, tone and summarize actions
- [ ] Translation and smart replies
- [ ] Insert selected AI response into active text field

## Milestone 4 — Voice and release
- [ ] Speech-to-text with explicit microphone permission
- [ ] Optional text-to-speech responses
- [ ] Privacy and sensitive-field checks
- [ ] Device compatibility testing
- [ ] Signed Android App Bundle and Play Store preparation

## Privacy rules
- Never log raw keystrokes.
- Never send text to a provider without a deliberate user action.
- Never put shared provider secrets in the Android APK.
- Do not invoke AI in password or other sensitive input fields.

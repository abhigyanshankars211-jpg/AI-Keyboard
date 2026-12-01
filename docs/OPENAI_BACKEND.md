# OpenAI backend contract

The Android app deliberately does **not** call OpenAI with a secret key. The app calls a backend you control over HTTPS; the backend stores `OPENAI_API_KEY` as a server-side secret.

## Endpoint

`POST /v1/keyboard/respond`

Request JSON:

```json
{
  "prompt": "Text explicitly submitted by the user",
  "instruction": "Rewrite this politely",
  "model": "gpt-6.2-astra"
}
```

Success response:

```json
{ "text": "The generated response" }
```

Error response:

```json
{ "error": "A safe, user-readable error message" }
```

## Backend responsibilities

1. Authenticate the app user/session. Do not leave this endpoint as an unrestricted public proxy.
2. Read `OPENAI_API_KEY` from the hosting provider's secret manager/environment, never from Android or Git.
3. Validate request size and allowed model names; apply per-user rate limits and usage limits.
4. Call the OpenAI Responses API at `POST https://api.openai.com/v1/responses` using Bearer authentication.
5. Extract generated output text and return it as the `text` field.
6. Do not log submitted text by default. Avoid storing prompts and responses unless the user explicitly enables history.

## Privacy requirements

- Send only text the user deliberately submits to an AI action.
- Never collect ordinary keyboard keystrokes or password-field contents.
- Use HTTPS and short-lived user/session tokens.
- Add abuse protection, spend limits, monitoring, and key rotation before public release.

The Android adapter is `OpenAIProvider.kt`. It expects the backend URL to be supplied by app configuration; no production backend URL is configured yet.

# OpenAI backend contract

The Android app calls this Vercel serverless endpoint. The OpenAI secret stays in the hosting provider's environment variables and is never packaged in the APK.

## Endpoint

`POST /v1/keyboard/respond`

Request:
```json
{
  "prompt": "Text explicitly submitted by the user",
  "instruction": "Rewrite this politely",
  "model": "gpt-5.5"
}
```

Success: `{ "text": "Generated text" }`

## Required Vercel environment variables

- `OPENAI_API_KEY`: OpenAI project API key; keep it server-side only.
- `APP_SESSION_SECRET`: long random secret used to verify short-lived app session JWTs.

The endpoint requires an Authorization Bearer token signed with HS256 using APP_SESSION_SECRET. Its claims must include `iss: "ai-keyboard"`, a non-empty `sub`, and a future `exp` (optional `nbf`). A login/session-issuer service is a separate milestone and must be built before the endpoint can serve signed-in users. Do not replace this with a hard-coded token inside the APK.

## Safeguards

- Only accepts POST and validates session JWT signatures.
- Limits prompt length to 8,000 characters and instructions to 1,000.
- Restricts the selected model to an allowlist; currently `gpt-5.5`.
- Caps generated output at 1,000 tokens.
- Sends `store: false` to the OpenAI Responses API.
- Does not log prompt text or return raw upstream errors.
- Production launch still needs durable per-user rate limiting, abuse monitoring, and a session issuer.

## OpenAI API

Uses `POST https://api.openai.com/v1/responses`, with the server-side Bearer key, `instructions`, and `input`. See the official [Responses API reference](https://developers.openai.com/api/reference/resources/responses/methods/create).

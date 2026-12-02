# FreeLLMAPI setup for AI Keyboard

AI Keyboard sends explicit AI and Rewrite requests to its own Vercel backend. The backend validates the Firebase ID token and then calls FreeLLMAPI. The FreeLLMAPI key is never placed in the Android app.

## 1. Run and configure FreeLLMAPI

Deploy FreeLLMAPI on a server that is reachable over HTTPS from Vercel. A FreeLLMAPI instance running only on a phone or computer at `localhost` cannot be reached by the Vercel backend.

In the FreeLLMAPI dashboard:
1. Add and enable the provider accounts/API keys you want to use.
2. Configure the fallback chain and model availability.
3. Copy the unified API key from the Keys page.

FreeLLMAPI's OpenAI-compatible API uses `/v1/chat/completions`. The default model `auto` lets FreeLLMAPI select a suitable available model.

## 2. Configure Vercel

Open the AI Keyboard Vercel project → Settings → Environment Variables. Add these variables for Production (and Preview if you test preview deployments):

- `FREELLMAPI_BASE_URL`: your reachable FreeLLMAPI server URL, for example `https://your-freellmapi-host.example/v1`. Do not use localhost.
- `FREELLMAPI_API_KEY`: the unified API key copied from the FreeLLMAPI dashboard.
- `FREELLMAPI_MODEL`: optional; defaults to `auto`. You can set a model ID exposed by your FreeLLMAPI instance.
- `FIREBASE_WEB_API_KEY`: the Firebase project's Web API key used for Firebase ID-token validation.

Redeploy the Vercel project after saving the variables.

## 3. Android app

No FreeLLMAPI key or FreeLLMAPI URL is required in the APK. Keep the existing Vercel backend URL and Firebase sign-in configuration in AI Keyboard. Both AI and Rewrite requests continue to use:

`POST /api/v1/keyboard/respond`

The backend accepts the existing `prompt` and `instruction` payload and returns `{ "text": "..." }`, so the Android client contract does not need to change.

## Security and privacy

- Keep `FREELLMAPI_API_KEY` only in Vercel environment variables.
- Do not commit provider keys or the unified key to GitHub.
- The backend validates the Firebase ID token before forwarding a request.
- Only text explicitly submitted by an AI action is forwarded to FreeLLMAPI.
- The route does not log prompt text.
- Free-tier provider quotas, rate limits, and availability are controlled by the providers and the FreeLLMAPI fallback configuration; this is not an unlimited-AI guarantee.

## API contract

The backend calls:

`POST {FREELLMAPI_BASE_URL}/chat/completions`

when the base URL ends in `/v1`, or:

`POST {FREELLMAPI_BASE_URL}/v1/chat/completions`

otherwise. It sends an OpenAI-compatible `messages` array and extracts `choices[0].message.content`.

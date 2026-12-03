# AI Keyboard backend setup

The backend validates a Firebase ID token and forwards only explicitly submitted text to the configured AI provider.

## Vercel environment variables

Required:
- `FIREBASE_WEB_API_KEY`: Firebase Web app API key used to validate Firebase ID tokens.

OpenRouter (the preferred setup for this project):
- `OPENROUTER_API_KEY`: OpenRouter API key (Secret).
- `OPENROUTER_MODEL`: optional model/router ID; defaults to `openrouter/free`.

Legacy alternatives:
- FreeLLMAPI: `FREELLMAPI_BASE_URL`, `FREELLMAPI_API_KEY`, optional `FREELLMAPI_MODEL`.
- OpenAI: `OPENAI_API_KEY`, optional `OPENAI_MODEL` (defaults to `gpt-4.1-mini`).

Provider priority is OpenRouter, then FreeLLMAPI, then OpenAI. Add variables to the Production environment and redeploy after changing them. The public `/api/health` endpoint reports only whether configuration is present; it never returns secret values.

## Android app

Set the backend URL to the deployed Vercel HTTPS domain and enter the Firebase Web API key in the app. Sign in with Firebase Email/Password. AI actions send only the text explicitly submitted by the user to:

`POST /api/v1/keyboard/respond`

Do not put provider API keys or provider credentials in Android source code or the APK. The provider key stays in Vercel Environment Variables.

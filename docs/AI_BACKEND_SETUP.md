# AI Keyboard backend setup

The backend validates a Firebase ID token and forwards an AI request to a configured provider.

## Vercel environment variables

Set `FIREBASE_WEB_API_KEY` for Firebase authentication.

Recommended FreeLLMAPI setup:

- `FREELLMAPI_BASE_URL`: public HTTPS FreeLLMAPI base URL, for example `https://your-host.example/v1`
- `FREELLMAPI_API_KEY`: unified FreeLLMAPI key
- `FREELLMAPI_MODEL`: optional, defaults to `auto`

The backend also supports the existing OpenAI setup:

- `OPENAI_API_KEY`
- `OPENAI_MODEL`: optional, defaults to `gpt-4.1-mini`

FreeLLMAPI is preferred when both its base URL and key are configured. Redeploy Vercel after changing environment variables.

## Android app

Save the deployed Vercel HTTPS URL and Firebase Web API key in the app, then sign in. AI actions send only explicitly submitted text to:

`POST /api/v1/keyboard/respond`

Do not put provider keys or provider credentials in the Android source or APK.

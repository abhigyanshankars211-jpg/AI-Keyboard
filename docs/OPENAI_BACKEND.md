# OpenAI backend and Firebase authentication

## Vercel environment variables

Set these in the Vercel project settings (server-side only):
- `OPENAI_API_KEY`: OpenAI project API key.
- `FIREBASE_WEB_API_KEY`: Firebase project's Web API key. Firebase API keys identify the project; restrict the key to the Identity Toolkit API where practical.
- `OPENAI_MODEL` (optional): `gpt-6.2-sol` by default; may be set to `gpt-6.2-astra` or `gpt-6-luna`.

Do not add secrets to GitHub source files or the Android APK.

## Android app setup

In the AI Keyboard app, configure:
- Backend URL: deployed Vercel HTTPS URL.
- Firebase project URL.
- Firebase anon/publishable key.

Then create an account or sign in. The app receives a Firebase ID token and encrypts it at rest using Android Keystore AES-GCM. The keyboard sends that token as a Bearer token to the backend.

## Backend authentication

`POST /api/v1/keyboard/respond` validates the bearer token by calling Firebase Authentication's `accounts:lookup` endpoint using the ID token. Only then does it call OpenAI's Responses API. It does not trust client-supplied user IDs or unsigned JWT claims.

## Privacy and safeguards

- Only text explicitly submitted through an AI action is sent.
- Password fields disable AI actions.
- Prompt length capped at 8,000 characters; instruction length capped at 1,000.
- OpenAI request uses `store: false`.
- Prompts are not logged by this function.
- Production launch still needs per-user rate limits, abuse controls, billing limits, and privacy policy/consent review.

## User setup still required

Create a Firebase project, add a Web app, enable Email/Password sign-in, and add the Firebase Web API key in the app. In Vercel, configure `OPENAI_API_KEY` and `FIREBASE_WEB_API_KEY`, then redeploy.

## Default model

The backend defaults to `gpt-6.2-sol`, a lower-cost everyday model, and keeps model selection on the server. Set `OPENAI_MODEL` to `gpt-6.2-astra` or `gpt-6-luna` if desired and available to the API project. See the [Responses API reference](https://developers.openai.com/api/reference/resources/responses/methods/create).

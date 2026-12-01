# OpenAI backend and Supabase authentication

## Vercel environment variables

Set these in the Vercel project settings (server-side only):
- `OPENAI_API_KEY`: OpenAI project API key.
- `SUPABASE_URL`: Supabase project URL, for example `https://PROJECT_REF.supabase.co`.
- `SUPABASE_ANON_KEY`: Supabase publishable/anon key. This is designed for client use; never use a service-role key in the app.

Do not add secrets to GitHub source files or the Android APK.

## Android app setup

In the AI Keyboard app, configure:
- Backend URL: deployed Vercel HTTPS URL.
- Supabase project URL.
- Supabase anon/publishable key.

Then create an account or sign in. The app receives a Supabase access token and encrypts it at rest using Android Keystore AES-GCM. The keyboard sends that token as a Bearer token to the backend.

## Backend authentication

`POST /v1/keyboard/respond` validates the bearer token by calling Supabase Auth's `GET /auth/v1/user` endpoint. Only then does it call OpenAI's Responses API. It does not trust client-supplied user IDs or unsigned JWT claims.

## Privacy and safeguards

- Only text explicitly submitted through an AI action is sent.
- Password fields disable AI actions.
- Prompt length capped at 8,000 characters; instruction length capped at 1,000.
- OpenAI request uses `store: false`.
- Prompts are not logged by this function.
- Production launch still needs per-user rate limits, abuse controls, billing limits, and privacy policy/consent review.

## User setup still required

Create a Supabase project, configure email authentication, and add the project URL + anon key in the app. Deploy this repository as a Vercel Node.js project and configure the three environment variables above.

## Default model

The backend and Android adapter currently request `gpt-6.2-astra`, which is listed in the official OpenAI Responses API model options. Model availability and account access can vary; if the API account does not have access, change the backend allowlist and app model together. See the [Responses API reference](https://developers.openai.com/api/reference/resources/responses/methods/create).

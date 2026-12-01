# OpenAI backend and Supabase authentication

## Vercel environment variables

Set these in the Vercel project settings (server-side only):
- `OPENAI_API_KEY`: OpenAI project API key.
- `SUPABASE_URL`: Supabase project URL, for example `https://PROJECT_REF.supabase.co`.
- `SUPABASE_ANON_KEY`: Supabase publishable/anon key. This is designed for client use; never use a service-role key in the app.
- `OPENAI_MODEL` (optional): `gpt-6.2-sol` by default; may be set to `gpt-6.2-astra` or `gpt-6-luna`.

Do not add secrets to GitHub source files or the Android APK.

## Android app setup

In the AI Keyboard app, configure:
- Backend URL: deployed Vercel HTTPS URL.
- Supabase project URL.
- Supabase anon/publishable key.

Then create an account or sign in. The app receives a Supabase access token and encrypts it at rest using Android Keystore AES-GCM. The keyboard sends that token as a Bearer token to the backend.

## Backend authentication

`POST /api/v1/keyboard/respond` validates the bearer token by calling Supabase Auth's `GET /auth/v1/user` endpoint. Only then does it call OpenAI's Responses API. It does not trust client-supplied user IDs or unsigned JWT claims.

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

The backend defaults to `gpt-6.2-sol`, a lower-cost everyday model, and keeps model selection on the server. Set `OPENAI_MODEL` to `gpt-6.2-astra` or `gpt-6-luna` if desired and available to the API project. See the [Responses API reference](https://developers.openai.com/api/reference/resources/responses/methods/create).

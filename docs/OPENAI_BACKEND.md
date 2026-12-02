# AI Keyboard backend setup

The active AI provider integration is now FreeLLMAPI. Follow [FREELLMAPI_SETUP.md](./FREELLMAPI_SETUP.md) for deployment and Vercel environment-variable setup.

The Android app continues to use Firebase Email/Password authentication and sends its Firebase ID token to the authenticated Vercel endpoint. Keep the Firebase Web API key configured in the app and as `FIREBASE_WEB_API_KEY` in Vercel.

Do not place FreeLLMAPI unified keys, upstream provider keys, or any server secret in Android source code or the APK.

The backend validates the Firebase ID token before forwarding explicitly submitted text to FreeLLMAPI. The FreeLLMAPI key is read only from the Vercel environment variable `FREELLMAPI_API_KEY`.

# AI Keyboard

A native Android keyboard with an integrated AI writing assistant and a secure Vercel backend.

## Android build

Every push to `main` triggers **Android CI**. When the workflow succeeds, download the `ai-keyboard-debug-apk` artifact from the GitHub Actions run.

## Install

1. Download and extract the APK artifact.
2. Install the APK on your Android device (allow installation from the source if Android asks).
3. Open AI Keyboard.
4. Tap **Enable AI Keyboard** and enable it in system settings.
5. Return and tap **Choose AI Keyboard**.

## Firebase and AI backend setup

1. Create a Firebase project and add a Web app.
2. Enable Authentication → Sign-in method → Email/Password.
3. Copy the Firebase Web API key from Project settings → General → Your apps.
4. In Vercel, set `FIREBASE_WEB_API_KEY` and `OPENROUTER_API_KEY` as Production environment variables.
5. Optional: set `OPENROUTER_MODEL`; the backend defaults to `openrouter/free`.
6. Redeploy Vercel after changing environment variables.
7. In the Android app, set the backend URL to `https://ai-keyboard-opal.vercel.app`, enter the Firebase Web API key, and sign in.

The backend endpoint is `POST /api/v1/keyboard/respond`. The health page is available at `/api/health`.

## Privacy

The keyboard does not send typed text automatically. Only text explicitly submitted to an AI action is sent to the authenticated backend. OpenRouter and other provider keys stay in Vercel Environment Variables and are never included in the Android source or APK.

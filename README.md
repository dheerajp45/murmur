# Murmur

Speak on your phone, read it on your laptop. Cross-device voice notes.

Live: **https://murmur.dheerajp45.workers.dev**

- **Phone app (Android):** tap the mic, speak in English / Telugu / Hindi, edit the text, tap Save.
- **Server:** Cloudflare Worker + KV storage (free tier) with a web viewer page.
- **Laptop:** open the viewer URL - notes appear automatically, each with a Copy button.

The server is a plain HTTP API, so future clients (web app, iPhone, desktop) can reuse it.

## Layout

```
murmur/
  android/            Android app (Java, no libraries)
    java/...          MainActivity.java
    res/              resources and icon
    AndroidManifest.xml
    build.ps1         builds + signs murmur.apk
    murmur.keystore   signing key (keep it - needed for app updates)
  server/             Cloudflare Worker
    src/index.js      API + web viewer
    wrangler.jsonc    deploy config
    .dev.vars         local dev token (not for production)
  tools/              local JDK + aapt2 (not part of the app)
```

## Build the APK

```
powershell -ExecutionPolicy Bypass -File android\build.ps1
```

Output: `android\build\murmur.apk`. Install it on the phone (copy the file over, or with
`adb install`). The app has a **Server settings** screen where you paste the server URL and token.

## Run the server locally

```
cd server
npx wrangler dev
```

Then open http://127.0.0.1:8787 and paste the token from `.dev.vars`.

## Deploy the server (free Cloudflare account)

```
cd server
npx wrangler login                          # one-time browser login
npx wrangler kv namespace create NOTES       # copy the id into wrangler.jsonc
npx wrangler secret put MURMUR_TOKEN         # choose a secret token
npx wrangler deploy
```

Your viewer will be at `https://murmur.<your-subdomain>.workers.dev`.
Put the same URL + token into the app's Server settings.

## Accounts

Login is "Continue with Google" (OAuth on the Worker, no passwords stored by us).
Notes are private per Google account: stored under `note:<email>:...` in KV,
sessions under `session:<token>` (30-day expiry).

Server secrets needed for Google login:

```
npx wrangler secret put GOOGLE_CLIENT_ID
npx wrangler secret put GOOGLE_CLIENT_SECRET
```

Create them at console.cloud.google.com: OAuth consent screen (External, testing),
then Credentials -> Create credentials -> OAuth client ID -> Web application with
redirect URI `https://murmur.dheerajp45.workers.dev/auth/google/callback`.

## CI/CD (GitHub Actions)

`.github/workflows/deploy.yml` runs on every push to `main` (or manually from the Actions tab):

1. builds and signs the APK on the runner (`android/build.sh`)
2. embeds the APK into the Worker (`server/src/apk.js`)
3. deploys the Worker to Cloudflare
4. uploads `murmur.apk` as a workflow artifact

Repository secrets required:

| Secret | What it is |
|---|---|
| `CLOUDFLARE_API_TOKEN` | dash.cloudflare.com → My Profile → API Tokens → Create Token → "Edit Cloudflare Workers" template |
| `CLOUDFLARE_ACCOUNT_ID` | your Cloudflare account id |
| `KEYSTORE_BASE64` | `murmur.keystore` encoded as base64 |
| `KEYSTORE_PASSWORD` | keystore password |
| `KEY_ALIAS` | key alias (`murmur`) |
| `KEY_PASSWORD` | key password |

## Speech recognition

v1 uses the phone's built-in recognizer (free, no API key) and lets you pick
English, Telugu or Hindi per recording. For mixed Telugu+English in one sentence,
a cloud STT (Sarvam AI or Gemini) can be added later - the app is built so the
recognition part can be swapped without touching the rest.

# Murmur

Speak on your phone, read it on your laptop. Cross-device voice notes.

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

## Speech recognition

v1 uses the phone's built-in recognizer (free, no API key) and lets you pick
English, Telugu or Hindi per recording. For mixed Telugu+English in one sentence,
a cloud STT (Sarvam AI or Gemini) can be added later - the app is built so the
recognition part can be swapped without touching the rest.

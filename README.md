# TradePulse AI — Android MVP (YouTube Live Status Monitor + Transcript Analyzer)

Android app for up to 10 XAUUSD trading creator channels. It can check whether a channel currently has a public YouTube live broadcast, show detected streams in an Active Lives tab, notify when a new live is detected, and analyze a transcript that the user pastes into the app.

## What this version actually does

- Saves up to 10 YouTube channel links (`youtube.com/@handle` or `youtube.com/channel/UC...`).
- Stores High / Medium / Low creator priority locally.
- Uses YouTube Data API v3 `channels.list` to resolve @handles and `search.list` with `eventType=live` to find active public live broadcasts.
- Runs a one-time check when monitoring starts, then schedules checks every 3 hours using Android WorkManager while network connectivity is available. This can use Wi-Fi or mobile data.
- Shows detected live broadcasts in the **Live** tab and sends a notification for a newly detected video (Android notification permission must be allowed).
- Analyzes pasted English / Marathi transcript text for BUY / SELL / WAIT, Entry, Stop Loss and Target; saves results and sends a signal notification.
- Weighted creator consensus: High=5, Medium=3, Low=1.

## Important limitations — read before relying on it

- **This app does not listen to YouTube live audio, download arbitrary creator speech, or automatically transcribe the live stream.** It detects live metadata only. To analyze what the creator says, paste an available transcript/caption into Analyze.
- YouTube's captions API can list caption tracks, but downloading a caption track requires OAuth authorization from someone permitted to edit that video's captions. An ordinary viewer's API key cannot download any creator's transcript. See the official captions guide.
- WorkManager periodic work is not real-time. Android may delay a scheduled check because of Doze/battery optimizations. A 3-hour interval is used because 10 channels × 8 checks/day = about 80 `search.list` calls/day, below the default 100 calls/day search quota bucket. Manual checks and retries add more calls. A short live stream may start and end between checks and be missed.
- This is a rule-based text parser, not a trained language model, not a market-data model, and not a predictor. It can misunderstand sarcasm, hypothetical statements, mixed/contradictory calls, or numbers in unrelated context. “All fields found” means fields matched in text; it does not mean the trade is accurate or profitable.
- No live XAUUSD price validation, market prediction, backtest, trade execution, or guaranteed accuracy is provided.
- The API key is stored locally in app preferences. Restrict the key in Google Cloud to the YouTube Data API and to this Android package/signing certificate where practical. Do not publish the key or share the APK with an unrestricted key embedded.

## Google YouTube Data API setup

1. Open Google Cloud Console: https://console.cloud.google.com/ .
2. Create a project (or select an existing one).
3. Open **APIs & Services → Library** and enable **YouTube Data API v3**.
4. Open **APIs & Services → Credentials → Create Credentials → API key**.
5. Restrict the key to YouTube Data API v3. For Android app restriction, use package name `com.tradepulseai.app` and the SHA-1 certificate fingerprint for the build you install. Debug and release builds have different signing fingerprints.
6. Copy the key into TradePulse AI Home → YouTube Data API key → Save API key.

## Add channels and start monitoring

1. Open **Creators → Add**.
2. Enter a display name and a channel URL such as `https://www.youtube.com/@ExampleHandle` or `https://www.youtube.com/channel/UCxxxxxxxx`.
3. Set creator priority.
4. Add up to 10 channels.
5. On Home, save the YouTube API key and tap **Start monitor**.
6. Allow Android notifications when prompted.
7. Open **Live** to view detected public streams. Tap **Open on YouTube** to view the stream.
8. To analyze speech, use an available transcript and paste it in **Analyze**. Choose the correct creator and tap Analyze Transcript.

## Build APK in Android Studio

1. Install Android Studio and JDK 17 (Android Studio's bundled JBR is suitable).
2. Install Android SDK Platform 35 from SDK Manager.
3. Extract this ZIP. In Android Studio choose **Open** and select the `TradePulseAI` folder (the folder containing `settings.gradle.kts`).
4. Allow Gradle sync and dependency downloads. Internet access is needed for the first build.
5. Select **Build → Build Bundle(s) / APK(s) → Build APK(s)**.
6. The debug APK is at `app/build/outputs/apk/debug/app-debug.apk`.
7. Transfer the APK to the Poco X5 5G and install it. Allow notifications.

## Test the transcript parser

Creator: Sample Trader (High)

Transcript:
`Gold buy now at 4200. Stop loss 4195 and target 4210.`

Expected basic extraction: BUY, Entry 4200, SL 4195, Target 4210.

Marathi example:
`Gold खरेदी करा 4200, स्टॉप लॉस 4195, लक्ष्य 4210.`

Review all outputs manually. Parser output is not a trading recommendation.

## Package details

- Application ID: `com.tradepulseai.app`
- Minimum Android: 8.0 (API 26)
- Target SDK: 35
- Version: 1.1 (source project)

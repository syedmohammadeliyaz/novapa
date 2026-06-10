# Nova — voice-controlled Android assistant

Hands-free assistant. Wakes on "Hey {name}", holds a spoken conversation until
you say "bye", answers general-knowledge questions, opens apps, controls Gmail,
and operates any other app by reading and tapping its screen. Financial apps are
blocked from voice control.

## Build the APK

1. Open this folder in **Android Studio** (Hedgehog or newer). Let Gradle sync —
   it downloads all dependencies and regenerates the Gradle wrapper jar.
2. Build → **Build Bundle(s) / APK(s)** → **Build APK(s)**, or from a terminal:
   ```
   ./gradlew assembleDebug
   ```
   The APK appears in `app/build/outputs/apk/debug/`.
3. Install on the phone (USB or transfer the APK and tap it).

Min Android 8.0 (API 26). Target API 34.

## First run — grant permissions (all from the Settings screen ⚙)

| Permission | Why | How |
|---|---|---|
| Microphone | hear you | runtime prompt on first launch |
| Notifications | foreground service + message overviews | runtime prompt (Android 13+) |
| Accessibility | read/tap/type in other apps (VLC, etc.) | Settings → "Enable app control" |
| Notification access | inbox/message peeks without opening apps | Settings → "Enable notification access" |
| Gmail | read/send/trash mail via the API | Settings → "Connect Gmail" |

Then enter an AI key (Gemini or OpenAI), pick the provider, set the assistant
name, optionally toggle **Start on boot**, and press **Start assistant**.

## Gmail OAuth setup (one-time, in Google Cloud Console)

The app signs in with your Google account and asks for Gmail scopes; no JSON
secret is bundled. You still must register the app so Google trusts it:

1. Create / pick a project at console.cloud.google.com.
2. **Enable the Gmail API** (APIs & Services → Library → Gmail API → Enable).
3. **OAuth consent screen** → External → add yourself as a Test user.
4. **Credentials → Create OAuth client ID → Android.**
   - Package name: `com.nova.assistant`
   - SHA-1: get it with
     `keytool -list -v -keystore ~/.android/debug.keystore -alias androiddebugkey -storepass android -keypass android`
5. Save. Sign-in from the app will now succeed and grant Gmail access.

> Delete only moves mail to **Trash** (recoverable), never a hard delete.

## How it works

```
NovaService (foreground)
  └─ Ears (SpeechRecognizer)  ── hears you
  └─ LlmClient (Gemini | OpenAI)  ── decides: speak OR emit an action (JSON)
  └─ ActionDispatcher  ── runs the action, returns a line to say
        ├─ AppLauncher              open apps (finance blocklist enforced)
        ├─ GmailRepo                overview / open / send / trash via Gmail API
        └─ NovaAccessibilityService read screen, tap, type, scroll (any app)
  └─ Speaker (TextToSpeech)  ── says the reply, then re-arms the mic
```

The loop continues turn-by-turn. "bye" / "stop" / "that's all" ends the session
(caught locally so it never depends on the network) and returns to wake-word
listening. `BootReceiver` restarts the service after reboot if you opted in.

## Notes & limits

- Android's `SpeechRecognizer` is single-shot, so the recognizer re-arms each
  turn. Continuous listening uses more battery — this was a deliberate choice.
- Screen automation works on whatever app is in the foreground; say "open vlc"
  first, then "play <song>".
- API keys are stored in `EncryptedSharedPreferences`, not plain text.
- Nothing is routed through password/credential fields by design.

## Project layout

```
app/src/main/java/com/nova/assistant/
  ai/          LlmClient, Gemini/OpenAI clients, Prompt, intent model, parser
  actions/     ActionDispatcher, AppLauncher, GmailRepo
  service/     NovaService, Accessibility + Notification services, BootReceiver
  voice/       Ears (recognition), Speaker (TTS)
  data/        Settings (encrypted), ConversationBus
  ui/          MainActivity (orb), SettingsActivity
```

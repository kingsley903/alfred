# Alfred

An AI assistant for your Android messages.

Alfred reads incoming WhatsApp and SMS notifications and, using your configured cloud LLM (OpenRouter, OpenAI, Google AI Studio, or any OpenAI-compatible `/chat/completions` endpoint), decides what to do: reply, add a calendar event, set a reminder, remember a fact, mute spam, or brief you about something it can't handle.

Alfred works for you, not the people messaging you. It signs every message it sends as your assistant, never promises things it can't do, and asks before anything that speaks for you.

## What it does for you

- **Bring your own AI provider.** Configure any OpenAI-compatible endpoint (OpenRouter, OpenAI, Google AI Studio, or custom), API key, and model directly in **Settings → AI & privacy** (or during onboarding), with a built-in connection test.
- **Answer in one tap.** A briefing arrives with quick answers ("Works for me", "Can't make it") and a reply box. Type "yes 8" and Alfred sends "Suchal says 8 works 👍" and books it.
- **Knows your day.** Your status ("In a meeting for 1 hour") and calendar free/busy shape what people hear right away, without revealing event details or where you are.
- **Learns from you.** Your own replies become examples of your voice; after three approved replies to a circle, Alfred offers to handle that circle on its own.
- **Follows up.** Unanswered items get a "Still checking with Suchal" after 30 minutes, and a second nudge to you.
- **Ask Alfred.** "tell Praveen I'll be 10 min late", "what's pending?", "I'm back".
- **Interrupts only when it matters.** Urgent and decisions notify with answer buttons; everything else collects in one quiet FYI summary.

## Customisation

- **AI & privacy**: pick OpenRouter, OpenAI, Google AI Studio, or a custom Base URL, set your API key and model, and test the connection.
- **Profile**: set your name and your assistant's name (defaults to "K.bot"). The assistant chats like you in the first person, and only identifies itself when asked to do something only you can do (money, orders, OTPs, passwords, bookings).
- **Skills**: each action is Automatic, Ask first, or Never.
- **Circles**: Family, Friends, Work and your own, each with a tone, a reply language and how freely Alfred acts.
- **Message types and group chats**: personal, groups, businesses, unknown numbers. Group chats default to "only when I'm mentioned", checked before the AI runs.
- **Rules**: plain-language instructions the model follows within the enabled skills.
- **Memory and places**: facts Alfred may share, and saved places for location-aware reminders. Location is never shared with anyone.

Every action shows why it happened, or which setting held it back.

## Build and install

Requirements: JDK 17+, Android SDK 36, an arm64 Android phone with USB debugging.

```bash
./gradlew assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

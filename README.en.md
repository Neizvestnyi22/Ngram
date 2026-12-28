<p align="center">
  <img src="docs/logo.svg" width="112" alt="Ngram">
</p>

<h1 align="center">Ngram</h1>

<p align="center">
  A Telegram client for Android where everything extra can be switched off.<br>
  Based on <a href="https://github.com/exteraSquad/exteraGram">exteraGram</a> and
  <a href="https://github.com/DrKLO/Telegram">official Telegram</a> 13.4.6.
</p>

<p align="center">
  <a href="https://github.com/Neizvestnyi22/Ngram/releases/latest"><b>Download the APK</b></a> ·
  <a href="README.md">Русский</a> ·
  <a href="LICENSE">GPL-3.0</a>
</p>

## Feature centre

**Settings → Features.** Everything that is not plain messaging has its own switch. You can turn off
a whole group (Ngram, Telegram or exteraGram features) or keep just the messenger with one switch.

## What Ngram adds

Most ideas come from entries to the [@designers](https://t.me/designers) contest. The code was written anew
for Android.

- **Chats:** word bans in groups, answers found in the history, a reply to several messages, AI reply
  suggestions, notes on words, time capsules, post drafts, a night lock for a chat, prices in your currency, a voice
  changer, a dial for scheduled messages.
- **Photos and videos:** Clips (public posts on the topics you choose, a feed that learns on the phone, with the help of AI and your key if you like, comments over
  the video), search by what is on a photo (on the phone), a reply to a part of a photo,
  before and after, scratch cards, actions for one photo of an album, notes on moments of a video, AI changes
  to a circled part of a story photo.
- **News, reading and safety:** any message or a whole chat read aloud by the phone's voice, how much of a channel
  is read and how long the rest takes, filters and order for Telegram News, a detector of stolen sessions, warnings
  about channels and people, translated captions in videos, clips, stories and calls.
- **Gestures and looks:** message swipes, hold to react, swipe to unread, pinch to resize the emoji panel,
  a chat that stays in place, a black hole for deleted messages, a party with a mirror ball.
- **More:** screen sharing quality, GRAM requests, a price scale for gifts, notifications from a muted channel
  about what matters to you, 21 icons, a themed icon and Material You.
- **Together, gifts and music:** watching videos and listening to music together right from a chat, matched by exact
  time; gifts on a schedule with the price agreed beforehand and a warning if the gift is sold out or costs more;
  songs with open licences, birthdays, quick texts and quiet hours.
- **Seen by everyone with Ngram:** walls of people, channels and groups and one common wall, with photos, videos, round
  videos and voice messages; the song somebody listens to now; frames, backgrounds and fonts of a profile, which
  anyone can switch off for themselves; an address, number, link or event from a screenshot sent as a card.

## Limits

- Notifications rely on Telegram's own connection, not on Google FCM. If the system stops the app in the
  background, let it run without battery limits.
- Other clients show notes on words, scratch cards and replies to a part of a photo as plain text or photos.
- AI features need your own key. Ngram names the service and asks before the first request.
- Ngram's features are off in secret chats and where copying is forbidden.
- Walls, looks and what you listen to are kept in an open Telegram group, so anybody can see them.

## Installing

Take `arm64` for any phone of recent years. The signing key is new, so uninstall 3.x first: chats live on
Telegram's servers and come back after you log in, but secret chats are lost.

## Building

You need JDK 17, Android SDK 37, NDK 29.0.14206865 and 28.2.13676358, CMake 3.22.1, Python 3.11 for the
`full` flavor and Rust to rebuild `ngram-core`.

```bash
git clone --recursive --shallow-submodules https://github.com/Neizvestnyi22/Ngram.git
cd Ngram
./gradlew :TMessagesProj:assembleFullArm64Release
```

Create `API_KEYS` in the root first. Get your own `APP_ID` and `APP_HASH` at
<https://core.telegram.org/api/obtaining_api_id>.

```
APP_ID = 123456
APP_HASH = "your hash"
MAPS_V2_API = maps-key
SIGNING_KEY_PASSWORD = key-password
SIGNING_KEY_ALIAS = key-alias
SIGNING_KEY_STORE_PASSWORD = keystore-password
```

The keystore is `TMessagesProj/config/ngram.jks`. Neither file goes to git.

## Author

Ngram is made by [@Ne1zvestny1c](https://t.me/Ne1zvestny1c). Report bugs and send ideas there.

## Thanks and license

[exteraGram](https://github.com/exteraSquad/exteraGram), [Telegram for Android](https://github.com/DrKLO/Telegram),
[Catogram](https://github.com/Catogram/Catogram), [Nekogram](https://gitlab.com/Nekogram/Nekogram),
[OwlGram](https://github.com/OwlGramDev/OwlGram) and the authors of the @designers entries.

[GNU GPL 3.0 or later](LICENSE) with exteraGram's [additional terms](ADDITIONAL_TERMS.md). Ngram is an
independent project: the Telegram and exteraGram teams neither take part in it nor endorse it.

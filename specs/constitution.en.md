# Project Constitution — Stood

> 🌐 **Language:** [Español](constitution.md) | English

## 1. Purpose
**Stood** is a **100% local, privacy-first** suite of tools that combines AI machine translation and real-time voice cloning/synthesis using lightweight models capable of running on CPU (without requiring a dedicated GPU or paid cloud APIs).

The project leverages ultracompact local TTS models with voice cloning (specifically `neuphonic/neutts-mini-1`) paired with local translation and speech-to-text models to break language barriers while preserving the speaker's vocal identity.

## 2. Target Audience
- **Multilingual messaging users (Android):** people who communicate across languages (work, travel, friends, learning) and want to type in their own language and send voice notes in another language using their own voice.
- **Browser video viewers (PC):** people watching videos, courses, talks, or livestreams in other languages who want to hear them dubbed in the original speaker's voice, running entirely on their own CPU with no subscriptions or third-party data transfer.
- **Open-source community and developers:** Windows and Linux users who can clone the local server from GitHub with clear instructions and install the extension from the Chromium web store.

## 3. Scope (What the Project Does)
Stood consists of **two independent yet aligned products** developed sequentially:

### Product 1 — Stood Keyboard (Android)
An Android application and keyboard that lets users:
1. Record a short voice sample and manage cloned voice profiles locally.
2. Type text in one language from the Android keyboard (or the in-app interface).
3. Translate the text locally into the chosen target language.
4. Synthesize the translated audio using the user's cloned voice and produce a shareable audio file for messaging apps such as WhatsApp or Telegram.
5. Ship as a complete, signed product ready to install on real Android devices.

### Product 2 — Stood Dub (Chromium Extension + Local PC Server)
A Chromium browser extension (Chrome, Brave, Edge, etc.) paired with a cross-platform local server (Windows and Linux) that:
1. Captures audio from a tab playing a video or livestream.
2. Transcribes, translates, and synthesizes audio in real time on the user's CPU while cloning the original speaker's voice.
3. Replaces the tab's original audio with the dubbed audio in the target language.
4. Applies a video buffer/delay whenever technically supported by the player to sync video and translated audio; otherwise falls back seamlessly to continuous playback with natural processing latency (~2–4 s).
5. Ships publicly: local server on GitHub with clear Windows and Linux setup guides, and extension ready for the Chrome Web Store.

## 4. Guiding Principles
- **Privacy by default (Local-First):** no user or video audio leaves the device to external servers.
- **Hardware accessibility:** everything runs on standard CPUs (modern ARM64 Android phones and regular PCs without a dedicated GPU).
- **End-to-end product quality:** each product is completed (installable, usable, documented) before starting the next.
- **Incremental, verifiable delivery:** work is split into small, complete, measurable, reviewable phases.
- **Technology discipline:** the stack is governed in [`tech-stack.en.md`](tech-stack.en.md); any new dependency requires explicit validation first.

## 5. Out of Scope
- Injecting audio into native cellular calls (GSM/VoLTE) or third-party VoIP calls (WhatsApp/Telegram) on Android.
- Building a standalone VoIP calling app.
- Mandatory dependency on cloud services or paid APIs for translation, STT, or TTS.

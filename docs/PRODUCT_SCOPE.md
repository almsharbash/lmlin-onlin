# Lmline — Product and engineering scope

## Product goal
A polished, reliable messaging platform with a native Android client and a responsive web client. It should cover the interaction breadth users expect from leading messengers while maintaining an independent Lmline identity. This document is a delivery contract, not a claim that the features below already exist.

## Core product areas
- Account creation, phone-number verification, session management, account recovery and multi-device sessions.
- Contacts and discovery, one-to-one chats, group chats, admin roles, invite links and group settings.
- Reliable messaging: delivery states, read receipts, typing/presence, replies, forwards, reactions, edits, deletes, pinned messages, starred messages, search and archive.
- Media: camera/gallery, documents, audio, voice notes, video, contact/location sharing, upload progress and retry.
- Status/stories with audience controls, expiry, replies and privacy settings.
- Voice and video calls, call history, permissions, network adaptation and missed-call notifications.
- Notifications, mute/custom tones, per-chat settings, accessibility, Arabic RTL and additional locales.
- Privacy and security controls: block/report, visibility settings, app lock, device/session management, encrypted transport, and end-to-end encryption.
- Settings, backup/restore, storage management, data export, themes, wallpapers and chat customization.
- Translation: optional on-device translation where supported, preview-before-send, translate received messages, show original/translated text, per-chat language preferences, and graceful fallback when a language pack or network service is unavailable.

## Platform compatibility contract
- Android is the native Kotlin/Jetpack Compose client. Keep minSdk at the lowest version proven compatible with the complete dependency set and tested devices; the current baseline is API 24 (Android 7.0). Do not lower it by assumption.
- Adapt layouts to compact phones, large phones, tablets, split-screen and font scaling. Use responsive constraints and accessible touch targets; do not assume a single screen size or density.
- Build a separate responsive web client for desktop and mobile browsers. Target current and recent stable Safari/WebKit, Chrome/Chromium, Firefox and Edge; feature-detect browser capabilities and provide fallbacks for unsupported APIs.
- Native Android and web clients use the same versioned backend contracts and account identity. Browser support is not implied by the Android APK.
- Future OS and browser releases require ongoing compatibility testing; no project can guarantee unknown future versions without maintenance and regression testing.
- Define a documented support matrix and test representative real devices, emulators and browser engines before each release.

## Architecture direction
- Android client: Kotlin, Jetpack Compose, lifecycle-aware state, repository/data layers, Room for local cache and WorkManager for resilient background work.
- Web client: standards-based responsive application with accessible UI, browser capability detection, secure token/session handling and shared API contracts.
- Backend: a separately deployable service with authenticated APIs, persistent relational storage, object storage for media, and a realtime delivery channel. Keep interfaces provider-neutral so infrastructure can be moved without rewriting the app.
- Push: Firebase Cloud Messaging where available, with server-side notification dispatch; define web push separately and account for browser/platform restrictions.
- Calls: WebRTC with signaling and STUN/TURN infrastructure; TURN bandwidth and production scale may create costs.
- Translation: start with an adapter interface. Evaluate on-device translation for Android and browser/web translation separately; do not assume Google ML Kit runs in a browser. Cloud translation must be optional, consent-aware, rate-limited and cost-controlled. Never silently send private message text to a third party.
- Security: TLS in transit, secure token storage, rate limits and abuse controls. End-to-end encryption must use a reviewed protocol/library and a carefully designed multi-device key lifecycle; do not invent cryptography.
- Operations: migrations, backups, monitoring, health checks, audit events, CI builds and release signing.

## Delivery gates
1. Buildable Android baseline and automated CI.
2. Responsive web foundation and documented platform support matrix.
3. Real account and session flow against a deployed backend.
4. Persistent one-to-one and group messaging tested across two independent devices.
5. Media delivery, notifications and offline/retry behavior.
6. Privacy controls and reviewed end-to-end encryption.
7. Translation flow with privacy and fallback tests.
8. Voice/video calling and operational hardening.
9. Release candidate, regression tests, signed APK/AAB and installation/update verification.

## Truthfulness rule
A screen or button is not a working feature until its end-to-end behavior is implemented and tested. Demo content must be clearly labeled. Never claim encryption, delivery, backup, calls, translation, browser compatibility or account verification unless the actual implementation has passed its tests.

# LM Line — Translation and compatibility engineering specification

Status: requirements and design decisions. These capabilities are not yet implemented.

## 1. Message translation experience
- The composer offers an explicit Translate preview action. The user can edit the source text, inspect the translated result, switch back to the original, and choose which text to send.
- Sending both source and translation is an optional per-message choice; the default must be clear and must not silently duplicate content.
- Received messages expose Translate and Show original actions. Translation is a presentation layer and must never overwrite the stored original message.
- Users can choose a target language globally or per conversation. Auto-detection is a convenience and must allow manual correction.
- Translation failures, unsupported language pairs, offline state and missing language packs must have clear recovery messages. Never block ordinary messaging when translation is unavailable.
- Preserve text direction and script shaping for Arabic, English and mixed-language messages.

## 2. Provider and privacy architecture
- Define a TranslationProvider interface so Android on-device, web-supported and optional cloud providers can be swapped without changing chat domain logic.
- Evaluate Google ML Kit on-device translation for Android. Download language models only with user consent and show storage/network implications. Verify supported language pairs and quality before release.
- Do not assume ML Kit is a browser SDK. The web client needs its own supported provider strategy.
- Any cloud translation provider is opt-in, must disclose that message text leaves the device, must use TLS, avoid logging message content, apply rate limits and expose cost/usage controls.
- Translation must not be described as end-to-end encrypted between sender and recipient if plaintext is sent to a third-party translation service. The security design must explicitly account for this boundary.
- Do not store translated text as the canonical message. Cache only where justified, protect cached content, and provide a clear cache policy.

## 3. Android compatibility
- Current project baseline is minSdk 24 (Android 7.0). Keep it until a dependency and device compatibility audit proves whether a lower API level is safe.
- Test minimum supported API, a mid-range API, and the latest available Android version, including small-screen devices, different densities, large font settings, and RTL.
- Avoid requiring modern platform APIs without guarded alternatives. Verify permissions and background restrictions across OS versions.
- Future Android versions are supported through ongoing maintenance and regression testing, not a one-time promise.

## 4. Browser compatibility
- The web client is a separate deliverable; a native APK does not run in Safari or other browsers.
- Target current and recent stable Safari/WebKit, Chrome/Chromium, Firefox and Edge on desktop and mobile.
- Use progressive enhancement and feature detection for notifications, media capture, storage, WebRTC and other browser APIs. Provide a usable fallback when a capability is unavailable.
- Test browser engines, not only browser brand names: Safari/WebKit behavior differs from Chromium and Firefox.
- Document per-feature limitations, especially push notifications, background behavior, media capture and calling. Do not claim identical capabilities on every browser.

## 5. Acceptance criteria
1. User can preview a translation before sending and choose original, translated or both.
2. Recipient can view a translation without altering the original message and can reveal the original at any time.
3. Unsupported/offline translation never prevents sending an ordinary message.
4. Third-party processing is disclosed and requires an explicit user choice.
5. Arabic RTL and mixed Arabic/Latin text render correctly in composer, bubbles and translated output.
6. Android layouts remain usable on the smallest tested supported display and at enlarged font scale.
7. The web client passes smoke tests on Safari/WebKit, Chrome/Chromium, Firefox and Edge; unsupported features are clearly communicated.
8. CI and release notes report actual tested OS/browser versions rather than claiming unlimited future compatibility.

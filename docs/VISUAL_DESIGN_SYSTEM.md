# LM Line visual design system

## Product experience
LM Line should feel like a premium, calm, fast messaging product. It may offer the breadth users expect from WhatsApp, but it must have its own recognizable identity. Visual polish must never hide missing functionality: every visible action needs a defined behavior, loading state, empty state, error state and accessibility label.

## Art direction
- Brand character: confident, modern, warm and human; avoid copying WhatsApp's exact layout, iconography or brand treatment.
- Primary brand identity: signature blue, led by vivid royal blue (#1463D8) and electric blue (#2F9BFF), supported by deep midnight navy (#071A35).
- Light surfaces: clean blue-tinted white (#F5F8FE) and white cards; dark surfaces will use midnight navy with accessible blue highlights.
- Blue is the persistent brand signature across the app icon, navigation, primary actions, selected states and key interaction feedback. Avoid green as a brand or primary action color.
- Use subtle gradients only for hero surfaces and calls; keep message reading areas quiet and high contrast.
- Rounded but disciplined geometry: 18–24 dp cards, 14–18 dp message bubbles, circular avatars, consistent 8 dp spacing scale.
- Typography: clear Arabic-first type scale, balanced Arabic/Latin fallback, readable body sizes, strong hierarchy and correct RTL mirroring.
- Motion: short, purposeful transitions for navigation, message arrival, recording and call states; respect reduced-motion settings.

## Core screens and visual requirements
1. **Launch / onboarding** — distinctive LM mark, elegant gradient field, short value proposition, clear account entry.
2. **Phone verification** — country code, phone input, OTP entry, resend timer, privacy explanation and accessible validation.
3. **Chats** — prominent search, filter chips, polished avatars, unread indicators, message previews, pinned conversations and a clear new-chat action.
4. **Conversation** — immersive but low-distraction wallpaper, readable bubbles, reply context, reactions, delivery/read states, attachment tray, voice-note recording and message composer.
5. **New conversation / contacts** — searchable contacts, invite flow and permission rationale before contact access.
6. **Groups** — group identity, member list, roles, invite link, permissions and clear admin actions.
7. **Status** — own status composer, audience selector, viewed/unviewed rings and expiry cues.
8. **Calls** — recent call list, incoming/outgoing call surfaces, clear microphone/camera/speaker controls and network quality state.
9. **In-call** — full-screen video layout, participant tiles, call duration, mute, camera, speaker, switch camera and end-call action.
10. **Profile** — avatar, name, about, phone/account information and privacy-aware edit controls.
11. **Settings** — grouped account, privacy, notifications, storage, appearance, language, help and linked devices.
12. **Media viewer** — immersive image/video/document preview with download/share/save actions and clear progress/error feedback.
13. **Search** — global and in-chat search with filters and highlighted matches.
14. **Storage and backup** — storage breakdown, media cleanup, backup status, restore confirmation and export controls.

## Interaction rules
- No decorative dead buttons. If a feature is not implemented, do not present it as available; keep it out of the production UI or label it honestly in internal builds.
- Destructive actions require confirmation and explain their scope.
- Show progress, retry and cancellation for uploads, downloads and network operations.
- Preserve draft messages and pending uploads across configuration changes and process recreation where appropriate.
- Every screen must support loading, empty, offline, permission-denied and recoverable-error states.
- Provide content descriptions, touch targets of at least 48 dp, contrast checks and font scaling.
- RTL is a first-class layout mode, not a final text-direction patch.

## Implementation sequence
- Establish reusable Compose tokens, components, navigation and screen state models.
- Implement authentication screens against the real backend contract.
- Build the chats and conversation screens on real repository flows, not hard-coded sample chats.
- Add groups, media, status, calls and settings only alongside their real domain behavior.
- Validate each flow on multiple screen sizes and Arabic/English locales; capture regression screenshots and run accessibility checks.

## Quality gate
A screen is not approved by appearance alone. Each release candidate must pass functional tests, backend integration tests, accessibility checks, RTL checks, offline/retry checks and screenshot regression review. The concept art is a direction reference, never proof of implementation.

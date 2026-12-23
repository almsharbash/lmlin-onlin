# Local data isolation plan

Status: architecture decision and implementation checklist. This document does not claim that multi-account isolation is implemented.

## Current state (Room schema v7)

The Android app currently has one device-local Room database named `lm_line_local.db`. The following tables are not account-scoped:

- `local_conversations`: conversation rows are read and mutated by conversation ID.
- `local_messages`: message rows are read and mutated by message ID or chat ID.
- `local_contacts`: contacts are listed and mutated without an owner scope.
- `local_conversation_members`: membership is keyed by conversation/contact IDs and joins the unscoped tables.

The remote conversation binding table already stores `ownerUserId`, but this alone does not isolate local conversations, messages, contacts, or memberships. The UI currently has no authenticated account/session, so there is no trustworthy account identifier to apply to local rows.

## Safety decision

Do not invent account IDs, derive identity from a display name, or treat a device-local workspace as a verified user account. Until authentication exists, existing records remain explicitly device-local.

When account support is implemented, the app must obtain a stable owner ID only from a verified authenticated session. Every local read, update, and delete must be constrained by that owner scope; checking ownership only in the UI is insufficient.

## Planned migration (Room v7 to v8)

1. Add a non-null `ownerScopeId` column to conversations, contacts, and messages, and an owner scope to conversation memberships.
2. Backfill all existing rows to a reserved device-local scope (for example, `local:device`) so upgrades preserve existing data. This value is not an authenticated account ID.
3. Add indexes beginning with `ownerScopeId` for owner-filtered queries. Review composite uniqueness and foreign-key constraints so membership rows cannot cross scopes.
4. Keep remote conversation bindings account-owned and validate that a binding's local conversation belongs to the same authenticated owner scope before any sync.
5. Do not automatically move device-local records into a newly signed-in account. Provide an explicit, reviewed import/claim flow after authentication is available.
6. Add migration tests starting from every supported prior schema, especially v7, verifying row preservation and the device-local backfill.

## Required repository and DAO changes

- Introduce a `LocalDataScopeProvider` boundary. Its initial implementation may expose only the device-local scope; an authenticated implementation must be backed by a real session provider.
- Require an explicit scope in every DAO query and mutation for conversations, contacts, messages, and memberships.
- Make repository methods accept or resolve the current trusted scope and reject cross-scope IDs.
- Ensure message reply, forward, pin, edit, delete, conversation deletion, and group membership operations validate that the source and target belong to the same scope.
- Scope all flows observed by Compose; changing sessions must cancel old collectors before showing another account's data.
- Review foreign-key cascades and transactions to ensure deletion affects only rows in the active scope.
- Add negative tests proving that one scope cannot list, read, edit, delete, forward, or add members to another scope's records.

## Delivery gates

- Gate A: schema migration and migration tests pass without data loss.
- Gate B: DAO/repository scope enforcement and cross-scope denial tests pass.
- Gate C: Compose session switching and collector lifecycle are tested.
- Gate D: only after a real authentication/session provider exists, test account switching and remote binding ownership end-to-end.

Until all gates pass, the app must describe its current persistence as device-local, not as per-account private storage. No backend deployment, paid service, or identity provider is implied by this plan.

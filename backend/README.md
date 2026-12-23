# LM Line backend foundation

This directory contains the API foundation for LM Line, using Fastify and PostgreSQL.

## Run locally

1. Install Node.js 20+ and PostgreSQL.
2. Apply the SQL migrations in `db/migrations/` in numeric order (`001_initial.sql`, then `002_user_profiles.sql`).
3. Copy `.env.example` to `.env` and set `DATABASE_URL` and a random `JWT_SECRET` (32+ bytes).
4. Run `npm install`, then `npm start`.

The API expects an upstream trusted identity provider to issue HS256 access tokens whose `sub` is the user's UUID. Do not expose the signing secret to Android. Phone OTP delivery, account recovery, refresh-token rotation, and provider integration are not implemented in this milestone.

## Implemented in this milestone

- PostgreSQL schema for accounts, profiles, conversations, membership and text messages.
- Authenticated profile read/update endpoints (`GET/PATCH /api/v1/me`).
- Profile field validation and ownership enforcement through the authenticated token subject.
- Authenticated conversation listing/creation, requiring existing accounts for other members.
- Membership-protected message history and message submission.
- Idempotent message submission using a client-generated UUID.
- WebSocket push for newly submitted messages (single server process).

## Important limitations

This is an evolving backend foundation, not a production-ready messenger. The profile API does not create or authenticate new accounts; trusted identity provisioning remains a separate milestone. WebSocket fan-out is in-process and does not support multiple server replicas; event replay, durable receipts, OTP, media, push notifications, E2EE, abuse controls, rate limiting, and production observability remain to be implemented. TLS must be terminated by a trusted HTTPS reverse proxy in deployment. Run integration tests against PostgreSQL before connecting the Android app.

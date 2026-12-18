# Android architecture
Planned feature modules: identity, home, organization, players, teams, venues, match, scoring, tournaments, statistics, settings.
UI uses Compose, immutable screen states and ViewModels. Domain logic stays independent of Android UI. Room will be the local source of truth for scoring; remote calls must never discard unacknowledged events. WorkManager handles persisted retries.
Server contract: /api/v1, HTTPS only, bearer sessions, idempotent client-generated UUIDs. Do not store passwords. Tokens require Android Keystore-backed protection. Public pages must not expose private fields.
The initial UI shell has no navigation or data integration; it explicitly marks planned modules.

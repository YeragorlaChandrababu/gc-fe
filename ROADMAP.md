# Android roadmap
- [ ] Foundation, build, design system, navigation and accessibility.
- [ ] Native registration, verification, login, session refresh and secure token storage.
- [ ] Player claims, organizations, teams, squads and venues.
- [ ] Local Room scoring event journal, deterministic scoring and match setup.
- [ ] Durable WorkManager synchronization with stable event IDs, server acknowledgments and conflict UI.
- [ ] Live match scorecards, public browsing and WebSocket reconnect.
- [ ] Tournament fixtures, standings, brackets, statistics and notifications.
- [ ] Configurable themes, compact layouts, localization, accessibility and offline tests.
- [ ] Release signing, privacy, performance and end-to-end integration.
Initial Compose shell committed; builds and feature implementation remain pending.

Batch 10: HTTPS API client, encrypted Keystore session persistence and serialized token refresh. Native account/public UI follows; device and server integration verification pending.

Batch 10: connected Compose match center with filters and aggregate scorecard, public tournament list, native login/register/verify/resend/recovery/reset, account and organization listing/creation, local theme switch and session logout. Real backend URL, live device tests, server-backed profile editing, notifications, management detail screens, Room, WorkManager, WebSockets and scoring UI remain pending.

Batch 11: organization workspace with paginated players, teams, venues, members and claims; create, claim/review, invite, roster membership, squads and selection. Backend authorization remains authoritative. Selection lists bounded to first 500 records; squad lists server cap 100. Match setup and offline scoring next.

Batch 11 account: profile and server theme save, notifications/preferences, invitation decisions, followed matches, session management, password change and own security history. Account lists currently first 50; further pagination, media picker and device testing pending.

Batch 12: match list, scheduling with team/venue/squad selectors, timezone validation, playing/substitute lineups, captain/vice captain, officials, readiness, toss, cancellation, visibility and aggregate scorecard. Tournament eligibility enforced by server; scoring entry and offline queue integration next.

Batch 12: Room database and transactional scoring journal with account/origin isolation, stable event IDs, exact acknowledgments, conflict blocking and retained pending events. Offline scoring UI, WorkManager and conflict reconciliation remain to integrate.

Batch 13: mirrored version-1 deterministic engine, JSON projection, shared API session coordinator, account-checked sync, WorkManager durable scheduling and conflict-preserving upload. Scoring UI integration follows.

Batch 13 scoring UI: device authorization and handover, innings opening, bowler selection, delivery/wicket/extras entry, provisional score, pending delivery display, manual/automatic batch sync, online undo and approval. Offline scoring works within opened authorized match; offline cold-start discovery, conflict adjudication and live socket client remain pending.

Batch 14 recovery: account-bound encrypted cached profile, offline restart of previously authorized scoring contexts and saved match discovery. Offline identity is limited to 24 hours after last successful server profile validation. Server permissions are rechecked on upload; cached permissions are provisional.

Batch 14: exact event-history reconciliation verifies UUID, revision and delivery payload; only a coherent acknowledged prefix is marked. Divergent original journals remain blocked for official review. Local session marker prevents a new login from using a cached authorization to record deliveries.

Batch 14 live reads: authenticated WebSocket score snapshots for private match detail, revision filtering, lifecycle cancellation and bounded reconnect backoff. Anonymous scorecard polls public REST every 10 seconds while visible. Scoring journal is isolated from spectator updates. Live device/server transport verification remains pending.

Batch 14 tournaments: Android organization tournament workspace, creation, seeded team/squad entry, review, fixture generation/scheduling/replays, match history, standings, knockout advance, league finish, visibility and public fixture detail. Public detail first 50 fixtures, no graphical bracket yet. Backend validates all permissions and lifecycle rules. Real device verification pending.

Batch 15: player/team statistics, format filtering, leaderboards with comparison bars, tournament leaders, scoped search, match history and audited award management UI. History is all formats; award eligibility remains server validated. No global player search or public private statistics.

Batch 15 media: authenticated profile/player/team/venue photo view, select, replace and remove; bounded JPEG/PNG picker, 5 MiB upload and 2 MiB response cap, no persistent image cache. Server enforces resource permissions; player edit controls may be rejected for unlinked members. Device testing and inline thumbnails remain pending.

Batch 16: shared scorecard UI with legal-ball overs notation, current/required run rate, chase progress, extras breakdown, private batting/bowling figures and provisional result labels. Public views remain aggregate-only. No maiden/fielding figures or batting-order reconstruction; those require additional event-derived projections. Unit tests cover rate and chase boundaries.

Batch 17: authenticated match report UI with innings selection, over-by-over run bars, fall of wickets, partnerships and recent delivery commentary. Server snapshot revision shown with explicit refresh, latest 100 effective deliveries per innings; no public player identities or local journal mutation.

Batch 18: scrollable knockout brackets with linked rounds, visible result winners and unassigned future slots; private generated-fixture progress and registration dashboard; public fixture pagination and published scorecard links; player comparison from organization-scoped search with matching statistics filters. Older servers keep existing fixture/detail UI; full bracket and progress depend on updated API.

Batch 19: unread filtering, paged inbox, following and security activity, contextual match results and published scorecard navigation, resource filtering on loaded admin audit events, compact player/team/venue cards and local activity timestamps. No push delivery or private account-to-match deep links. Invitation list remains limited to 50.

Diagnostics retains 100 process-local events, using fixed categories, HTTP status, duration and a validated server request ID. It excludes URLs, bodies, raw exceptions and credentials. Copy manually after reviewing. Private match links require a current membership. Organization audit filters use server-side pagination with resourceType.

Track release readiness and test evidence in [PLAY_RELEASE.md](docs/PLAY_RELEASE.md).

## Batch 20 · Scoring reliability

- [x] Validate team size before scheduling and warn about legacy undersized matches.
- [x] Queue second innings start and later deliveries under the original scoring session.
- [x] Archive and undo unsent entries. Protect uploads with uncertain outcomes. Confirmed corrections require server authorization.
- [x] Review divergent totals, explicitly archive the original queue and require reauthorization.
- [ ] Verify a full two-device match with a network cut during the innings break and an interrupted server response.
- [ ] Support offline corrections of already confirmed deliveries with an authenticated history.

## Batch 21 · Advanced scoring

- [x] Running dismissals, crossing, optional fielders and strike preview in advanced scoring.
- [x] Retire either batter between balls and select a retired-hurt player as an incoming batter without losing figures.
- [x] Short pitch switches for last batter, one-tip catches and consecutive overs, including offline replay.
- [ ] Two-device field test of custom rules. Automatic retirement and user-selected bowling caps remain future work.

## Batch 22 · Privacy and safety

- [x] Request account deletion with password confirmation and a local pending-score guard. Show pending review and unblock senders under Account → Privacy and safety.
- [x] Report members, directory records and photos. Block invitations from Members or Invitations.
- [ ] Test on two devices with backend V14. Verify invite removal, unblock and repeat invite. Submit deletion only with a disposable account.
- [ ] Operator erasure, public policy and web hosting, moderation follow-through and upload terms remain release gates.

## Batch 23 · Club handoff and community rules

- [x] Owners can transfer a club from Members. Confirmation identifies the successor and explains the loss of owner permissions.
- [x] Test privacy notice and versioned consent before photo upload, club creation, profile edits, club record writes, scheduling, match and tournament management and awards.
- [ ] Test with two devices and a disposable club. Confirm publisher contact and retention, cover all remaining content routes and older clients before Play release.

## Batch 24 · Club review queue

- [x] Account → Privacy and safety → Review club reports for designated moderators. Paginated queue, on-demand preview, confirmation and version-checked removal.
- [ ] Pilot with two reviewers and verify refresh after a concurrent decision. Keep private operator oversight for escalations.

## Batch 25 · Bowling and retirement

- [x] Set overs per bowler and retirement runs in short pitch, custom, T5 and T10 matches and tournaments. Update the backend to V18 first.
- [x] Offline scoring, incoming batter choice, returns, commentary and scorecard labels.
- [ ] Validate on two devices, including an offline over-end retirement, undo and sync. Corrections to confirmed deliveries still require a connection.

## Batch 26 · Club cache, queued changes and scorecards

- [x] Persist account and server scoped pages in private device storage. Warm club directories and lists. Previously opened pages can be read during lost connectivity while the cached identity remains valid.
- [x] Retry player, team and venue creation and edits, roster additions, squad creation, match scheduling and tournament creation on the V19 backend. Review rejected changes before discarding them. New records must sync before dependent actions.
- [x] Avoid terms prompts for routine edits. Record consent during registration and check it before photo uploads.
- [x] Keep same-revision scores, merge reports into match details, add captain labels, player figures and per-ball over chips.
- [ ] Security and destructive actions, claims, roster removals, lineup changes, media and tournament progression still require live authorization. Exercise offline replay against the deployed server on two devices.

## Batch 27 · Offline team submissions

Open a scheduled match online to cache eligible players before travelling. Lineup changes, profile claims, withdrawal of submitted claims and tournament entries can be queued for a server advertising clubChangeVersion 2. Pending lineups include captain, vice-captain and substitutes. Resolve conflicts in saved changes before marking ready. Approval decisions, tournament progression and media transfers still require connectivity.

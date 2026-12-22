# Gully Cricket first Play release

The intended package is `com.gullycricket.app`. Confirm its availability and ownership before the first upload. Keep the existing .testing and .publictest installations isolated. Sync offline deliveries before switching apps. The Play install starts with a separate local database.

## 1. Registration and scope

- [ ] Publisher chooses the correct personal or organization account, completes verification in [Play Console](https://play.google.com/console/) and confirms the support email.
- [ ] Confirm initial countries, audience and languages. Proposed pilot is free, India, English. Decide how junior players and their photos are handled before enrolling clubs.
- [ ] Recruit 15–20 testers covering two clubs, organizers, captains, players, scorers and spectators. For a new personal account, keep at least 12 opted in continuously for 14 days on the closed track. Internal testing and direct APK installs do not count.

## 2. Service and privacy

- [ ] Confirm the deployed backend revision. Test the production HTTPS origin from an unrelated mobile network without private VPN access, including WebSocket scoring, verification mail and account recovery. Keep administration, logs and PostgreSQL private.
- [ ] Check rate limits, logs for personal data, heartbeat, backup restore and rollback. Confirm API compatibility with earlier app versions before server rollouts.
- [ ] Inventory data including account information, club rosters, media, match events, local queues, identifiers, diagnostics, backups and SDKs. Document purposes, sharing, retention and deletion.
- [ ] Publish a privacy policy in the app and on the web. Implement in-app and web deletion requests, ownership transfer, session revocation and deletion or anonymization of linked records. Verify with a test account.
- [ ] Require terms before uploads. Provide reporting, moderation and blocking appropriate to shared content. Test removal of a reported photo and visibility across clubs.
- [ ] Prepare reviewer credentials with seeded fictitious club data and reusable instructions. Keep credentials only in authorized secure storage and Play Console.

## 3. Build and signing

CI runs release lint, tests and bundle signing using a disposable key and an unreachable test origin. It never publishes a bundle. Review both CI jobs before promotion. On a trusted Linux machine with Java 17, Gradle 8.11.1 and Android SDK 36, create a dedicated PKCS12 upload key outside the repository once. Back up the keystore and password separately. Use Google Play App Signing. Never send a private key or password through chat.

```bash
keytool -genkeypair -keystore "$HOME/gully-upload.p12" -storetype PKCS12 -alias upload -keyalg RSA -keysize 3072 -validity 10000
```

Set GC_API_URL to the verified HTTPS origin, GC_VERSION_CODE to an unused increasing integer and GC_VERSION_NAME to a three-part release version. Run from the reviewed commit with a clean working tree. Allow jarsigner to prompt for the keystore password.

```bash
export GC_UPLOAD_STORE="$HOME/gully-upload.p12"
export GC_UPLOAD_ALIAS=upload
bash scripts/play-bundle.sh
```

- [ ] Record commit, origin, version code, SHA-256 and upload certificate fingerprint in the private release record. Upload only the verified GullyCricket bundle under app/build/play to the internal track.
- [ ] Check Play Console bundle analysis including device coverage, 16 KB page compatibility, permissions and pre-launch reports. Check signing identity and update installation. Promote the same tested artifact when possible.

## 4. Test and submit

| Scenario | Pass condition |
|---|---|
| First launch and returning user | No server setup required, sign-in survives restart, logout clears private views |
| Directory and photos | Create, edit, upload, replace, delete and verify initials, counts and dates |
| Membership | Member can claim, cannot self-approve or edit other profiles, independent reviewer can decide |
| Match lifecycle | Toss, both innings, undo, extras, wickets, result approval and published report agree |
| Offline | Score offline, kill app, restart, reconnect and verify every event applied once |
| Concurrent scoring | Two devices cannot overwrite each other, scorer handover preserves progress |
| Navigation | Back from Inbox restores origin, keyboard leaves messages visible, Android back gestures work |
| Devices | Test Android 8 and 16, large fonts, dark mode, small phones and tablets |
| Recovery | Restore backups in isolation and prove server rollback without data loss |

Record build, device, scenario, result and issue link for each test. Collect real tester feedback and document fixes without committing personal data.

- [ ] Complete store listing, original phone screenshots with synthetic data, icon, feature graphic, app access, content rating, audience, ads declaration, Data safety and deletion URL.
- [ ] Resolve crashes, data loss, permission leaks, scoring mismatches and release-blocking review findings before applying for production access.
- [ ] Submit after testing eligibility and approval. Monitor crashes, ANRs, service errors and failed scoring sync. Prepare a higher-version fix for a bad Play build.

[Testing rules](https://support.google.com/googleplay/android-developer/answer/14151465) · [Signing](https://developer.android.com/studio/publish/app-signing) · [Deletion](https://support.google.com/googleplay/android-developer/answer/13327111)

## Offline photo release checks

Use two signed-in devices on a test account with the V21 database update. Open Account online on both devices, then take device A offline. Save a new photo on A, restart A and confirm the preview survives. Replace the photo on B, reconnect A and verify the conflict. Discard A's draft and check that both devices display B's photo. Repeat with a removal. Check that a different account cannot see the queued preview. Verify a routine Account refresh with an unchanged revision skips the portrait download.

The CI bundle uses a disposable signing key and an invalid test endpoint. Use the production signing script and a verified public service for a Play upload.

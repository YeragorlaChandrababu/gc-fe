# Android development in GitHub Codespaces

This repository includes a repeatable Android development container for a real,
KVM-accelerated Android emulator. The environment is intended for private debug
development and interactive UI testing. It is independent of the production server.

## Create a Codespace

1. Open [the new Codespace form](https://github.com/codespaces/new?repo=1502249398),
   choose the `main` branch and the **Gully Cricket Android** development container.
2. Select the smallest offered machine (the configuration requests 4 CPU cores,
   16 GB RAM and 32 GB disk). Wait until the container finishes building.
   In an existing Codespace, select **Codespaces: Rebuild Container** in the
   command palette to apply this configuration. Close or stop other Codespaces
   to avoid spending your included compute quota.
3. In the VS Code terminal, run:

   ```sh
   bash scripts/cloud-emulator.sh doctor
   bash scripts/cloud-emulator.sh run
   ```

The first command checks SDK tools, storage and hardware acceleration. The second
starts Android, builds the debug APK, installs it and opens Gully Cricket Test.
The first SDK/Gradle downloads and initial Android boot can take several minutes.
If KVM cannot be used, the script stops before building or starting an emulator.
GitHub's existing Android CI job remains available for instrumented testing.

## View and interact with the Android device

Open the **Ports** panel in VS Code. Port **6080 (Gully Cricket emulator)** must have
**Private** visibility. Open its forwarded URL, then append
`/vnc.html?autoconnect=1&resize=scale` if needed. The startup command also prints
the complete browser URL. When prompted for the VNC password, obtain it locally:

```sh
bash scripts/cloud-emulator.sh password
```

The VNC password is generated on first startup and stored in the Codespace with
restricted permissions. Do not publish it, or make the forwarded port public.
The emulator and viewer are only accessible through the Codespace's private
forwarded port. VNC and websockify listen on loopback, and ADB ports are excluded
from automatic forwarding. The dev container uses privileged mode to expose the
VM's KVM device. Only use this development container with trusted project code.

## Daily development

Run any command from the repository root.

| Command (prefix with `bash scripts/cloud-emulator.sh`) | Purpose |
| --- | --- |
| `doctor` | Validate packages, disk and KVM. |
| `start` | Boot the configured Android 35 AOSP device and browser viewer. |
| `run` | Start, build, install and launch the test APK. |
| `build` | Build the debug APK without changing the running device. |
| `install` | Reinstall the existing APK while preserving its app data, then launch. |
| `status` | Show the service status and viewer link. |
| `screenshot` or `screenshot /tmp/screen.png` | Save a PNG for visual review. |
| `logcat` | Stream app-process logs. Press Ctrl+C to stop streaming. |
| `test` | Run connected debug instrumentation tests. Use a disposable test account. |
| `stop` | Stop Android and its browser display while keeping the AVD and app data. |

Raw device commands are available via `adb -s emulator-5554` for UI automation.
For test evidence, choose explicit screenshot paths and review screenshots and
logs for private data before sharing them. An ordinary stop preserves the AVD
disk. Deleting or rebuilding a Codespace can remove the home-directory device
data and its debug signing key. Synchronize or export any test data you need
before deleting or rebuilding it.

## Backend access

The emulator builds only the `debug` package (`com.gullycricket.app.testing`).
Nothing is deployed to gc-be. By default no API origin is embedded, so the app
asks for a trusted HTTPS origin on first launch. For an explicitly reachable
staging server, you can set:

```sh
GC_TEST_API_URL=https://your-staging.example bash scripts/cloud-emulator.sh run
```

The domain above is a placeholder. Use your actual isolated test API and test
account. A Codespace is outside your home network, so private Tailscale addresses
will not automatically resolve or route from this emulator. A secure, separately
authorized network connection or reachable test endpoint is required for backend
testing. Never commit credentials, disable TLS checks, or run destructive tests
against production data. Basic emulator and UI checks do not need backend access.

## Free usage and shutdown

A GitHub Free personal account includes 120 core-hours and 15 GB-month of storage
under GitHub's current included usage. A 4-core machine consumes four core-hours
per running hour, equivalent to up to 30 hours per month if the entire compute
quota is available. Confirm your remaining quota and set a stop-usage budget in
GitHub billing if a payment method is configured. Storage counts while a Codespace
exists, even when stopped.

```sh
bash scripts/cloud-emulator.sh stop
```

Then stop the Codespace from [Your codespaces](https://github.com/codespaces).
Stopping the emulator or closing its browser tab alone does not stop the
Codespace's compute usage. Delete an unused Codespace only after saving work
and any test data you need.

## Troubleshooting

- Missing or unusable `/dev/kvm`: rebuild using this dev container and rerun
  `doctor`. If KVM is still unavailable, use the GitHub Actions Android tests
  or a host with working virtualization.
- Startup failure: inspect `~/.local/state/gc-emulator/logs/` (or the directory
  under your configured XDG_STATE_HOME). Run `stop` before retrying.
- Browser connection: verify port 6080 is private and forwarded, then reopen
  the full viewer URL and enter the VNC password.
- APK changes: run `build` and `install`, or simply `run`. If Android reports
  a signing conflict, preserve test data before removing the older test app.

References: [Codespaces port forwarding](https://docs.github.com/en/codespaces/developing-in-a-codespace/forwarding-ports-in-your-codespace),
[GitHub included usage](https://docs.github.com/en/billing/reference/product-usage-included),
[Android emulator hardware acceleration](https://developer.android.com/studio/run/emulator-acceleration).

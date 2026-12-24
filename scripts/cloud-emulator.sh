#!/usr/bin/env bash
# Runs one isolated test emulator in a Codespace. No production API or secrets are configured.
set -Eeuo pipefail
umask 077

repo="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
state="${XDG_STATE_HOME:-$HOME/.local/state}/gc-emulator"
export ANDROID_AVD_HOME="$state/avd"
export XDG_RUNTIME_DIR="$state/runtime"
export DISPLAY=:91
serial=emulator-5554
avd=gc-api35
image='system-images;android-35;default;x86_64'
package=com.gullycricket.app.testing
apk="$repo/app/build/outputs/apk/debug/app-debug.apk"
mkdir -p "$state"/{avd,runtime,logs,screenshots}
chmod 700 "$state" "$XDG_RUNTIME_DIR"

message() { printf '%s\n' "$*"; }
fail() { message "Error: $*" >&2; exit 1; }

device() { adb -s "$serial" "$@"; }

# Prevent stale PID files from accidentally targeting an unrelated process.
process_token() {
    local stat rest
    stat=$(cat "/proc/$1/stat" 2>/dev/null) || return 1
    rest=${stat##*) }
    [[ ${rest%% *} != Z ]] || return 1
    awk '{print $20}' <<< "$rest"
}

running() {
    local pid token actual
    [[ -f "$state/$1.pid" ]] || return 1
    read -r pid token < "$state/$1.pid" || return 1
    [[ $pid =~ ^[0-9]+$ && -n $token ]] || return 1
    actual=$(process_token "$pid") || return 1
    [[ $actual == "$token" ]]
}

start_process() {
    local name=$1 pid token
    shift
    nohup "$@" > "$state/logs/$name.log" 2>&1 < /dev/null 9>&- &
    pid=$!
    token=$(process_token "$pid") || fail "$name exited; see $state/logs/$name.log"
    printf '%s %s\n' "$pid" "$token" > "$state/$name.pid"
}

stop_process() {
    local name=$1 pid token i
    if running "$name"; then
        read -r pid token < "$state/$name.pid"
        kill "$pid" 2>/dev/null || true
        for ((i=0; i<15; i++)); do
            running "$name" || break
            sleep 0.2
        done
        # The ownership and start time are checked again before a forced stop.
        if running "$name"; then kill -KILL "$pid" 2>/dev/null || true; fi
    fi
    rm -f "$state/$name.pid"
}

stop_services() {
    stop_process websockify
    stop_process vnc
    if running android; then
        timeout 10s adb -s "$serial" emu kill >/dev/null 2>&1 || true
        for ((i=0; i<30; i++)); do
            running android || break
            sleep 0.2
        done
    fi
    stop_process android
    stop_process window-manager
    stop_process display
}

doctor() {
    local tool missing=0
    for tool in java gradle sdkmanager avdmanager emulator adb Xvfb xdpyinfo openbox x11vnc websockify openssl flock timeout; do
        command -v "$tool" >/dev/null || { message "Missing: $tool"; missing=1; }
    done
    (( missing == 0 )) || return 1
    [[ -n ${ANDROID_HOME:-} ]] || { message "ANDROID_HOME is unset"; return 1; }
    [[ -d "$ANDROID_HOME/system-images/android-35/default/x86_64" ]] || {
        message "Android 35 system image is missing"; return 1;
    }
    message "Disk space:"
    df -h "$repo"
    if [[ ! -c /dev/kvm ]]; then
        message "KVM is unavailable in this container. Verify Codespaces virtualization support and rebuild with the repository's dev container."
        return 1
    fi
    if [[ ! -r /dev/kvm || ! -w /dev/kvm ]]; then
        # Grant only this developer access to the dedicated VM's KVM device.
        sudo -n setfacl -m "u:$(id -u):rw" /dev/kvm || return 1
    fi
    emulator -accel-check
}

make_avd() {
    if [[ ! -s "$ANDROID_AVD_HOME/$avd.avd/config.ini" ]]; then
        echo no | avdmanager create avd --force -n "$avd" -k "$image" -p "$ANDROID_AVD_HOME/$avd.avd"
    fi
    [[ -s "$ANDROID_AVD_HOME/$avd.avd/config.ini" ]] || fail "AVD configuration was not created"
    # Older avdmanager versions sometimes omit this pointer when -p is used.
    if [[ ! -s "$ANDROID_AVD_HOME/$avd.ini" ]]; then
        printf 'avd.ini.encoding=UTF-8\npath=%s\ntarget=android-35\n' "$ANDROID_AVD_HOME/$avd.avd" > "$ANDROID_AVD_HOME/$avd.ini"
    fi
    python3 - "$ANDROID_AVD_HOME/$avd.avd/config.ini" <<'PY'
from pathlib import Path
import sys
path = Path(sys.argv[1])
settings = {
    "hw.lcd.width": "720",
    "hw.lcd.height": "1280",
    "hw.lcd.density": "320",
    "hw.keyboard": "yes",
    "hw.camera.back": "none",
    "hw.camera.front": "none",
    "disk.dataPartition.size": "3G",
}
lines = [line for line in path.read_text().splitlines() if line.split("=", 1)[0].strip() not in settings]
path.write_text("\n".join(lines + [f"{key}={value}" for key, value in settings.items()]) + "\n")
PY
}

booted() {
    [[ "$(timeout 5s adb -s "$serial" shell getprop sys.boot_completed 2>/dev/null | tr -d '\r' || true)" == 1 ]]
}

port_ready() {
    (: >/dev/tcp/127.0.0.1/"$1") 2>/dev/null
}

wait_until() {
    local attempts=$1
    shift
    for ((i=0; i<attempts; i++)); do
        "$@" && return 0
        sleep 1
    done
    return 1
}

show_viewer() {
    if [[ -n ${CODESPACE_NAME:-} && -n ${GITHUB_CODESPACES_PORT_FORWARDING_DOMAIN:-} ]]; then
        message "Viewer: https://${CODESPACE_NAME}-6080.${GITHUB_CODESPACES_PORT_FORWARDING_DOMAIN}/vnc.html?autoconnect=1&resize=scale"
    else
        message "Viewer: http://127.0.0.1:6080/vnc.html?autoconnect=1&resize=scale"
    fi
    message "Keep forwarded port 6080 Private. Run: bash scripts/cloud-emulator.sh password"
}

start() (
    exec 9>"$state/lock"
    flock -x 9
    if running android && running display && running vnc && running websockify && booted && port_ready 6080; then
        message "Emulator is already running."
        show_viewer
        exit 0
    fi
    stop_services
    doctor || fail "Emulator prerequisites failed. See diagnostics above."
    # Never use a pre-existing endpoint; this script must own all its services.
    for port in 5554 5555 5901 6080; do
        if port_ready "$port"; then fail "Port $port is already occupied"; fi
    done
    if xdpyinfo >/dev/null 2>&1; then fail "X display $DISPLAY is already occupied"; fi
    make_avd
    trap 'rc=$?; if (( rc != 0 )); then message "Startup failed. Logs: $state/logs" >&2; stop_services; fi' EXIT
    start_process display Xvfb "$DISPLAY" -screen 0 900x1500x24 -nolisten tcp -ac
    wait_until 20 xdpyinfo >/dev/null 2>&1 || fail "X display did not start"
    start_process window-manager openbox
    if [[ ! -s "$state/viewer.password" ]]; then
        openssl rand -base64 6 > "$state/viewer.password"
    fi
    x11vnc -storepasswd "$(cat "$state/viewer.password")" "$state/vnc.auth" >/dev/null 2>&1
    chmod 600 "$state/viewer.password" "$state/vnc.auth"
    start_process vnc x11vnc -display "$DISPLAY" -localhost -rfbport 5901 -rfbauth "$state/vnc.auth" -forever -shared -noxdamage
    wait_until 20 port_ready 5901 || fail "VNC did not start"
    start_process websockify websockify --web=/usr/share/novnc 127.0.0.1:6080 127.0.0.1:5901
    wait_until 20 port_ready 6080 || fail "noVNC did not start"
    start_process android emulator "@$avd" -port 5554 -accel on -gpu swiftshader \
        -memory 3072 -cores 2 -no-snapshot -no-boot-anim -no-audio -no-skin
    message "Booting Android. Initial startup can take several minutes."
    end=$((SECONDS+300))
    until booted; do
        if ! running android || (( SECONDS >= end )); then
            tail -n 60 "$state/logs/android.log" >&2 || true
            fail "Android did not boot"
        fi
        sleep 2
    done
    device shell input keyevent 82 >/dev/null 2>&1 || true
    message "Android is ready."
    show_viewer
)

require_device() {
    running android && booted || fail "Start the cloud emulator first."
}

build() {
    # Ignore any production property in ~/.gradle/gradle.properties; the debug build
    # asks for an HTTPS origin on first launch unless a separate staging origin is supplied.
    (cd "$repo" && gradle --no-daemon :app:assembleDebug "-PGC_API_URL=${GC_TEST_API_URL:-}")
}

install_app() {
    require_device
    [[ -s "$apk" ]] || fail "No debug APK found; run build or run first."
    device install -r "$apk"
    device shell monkey -p "$package" -c android.intent.category.LAUNCHER 1
}

case "${1:-help}" in
    doctor) doctor ;;
    start) start ;;
    stop) (exec 9>"$state/lock"; flock -x 9; stop_services; message "Emulator stopped. Stop the Codespace itself to stop compute usage.") ;;
    status)
        for name in display window-manager vnc websockify android; do
            if running "$name"; then message "$name: running"; else message "$name: stopped"; fi
        done
        if running android && booted; then show_viewer; fi
        ;;
    password) [[ -s "$state/viewer.password" ]] || fail "Start the emulator first."; cat "$state/viewer.password" ;;
    build) build ;;
    install) install_app ;;
    run) start; build; install_app ;;
    screenshot)
        require_device
        file=${2:-"$state/screenshots/$(date -u +%Y%m%dT%H%M%SZ).png"}
        mkdir -p "$(dirname "$file")"
        # Only publish a nonempty PNG after a successful capture.
        temp="$(mktemp "$(dirname "$file")/.gc-screenshot.XXXXXX")"
        trap 'rm -f "$temp"' EXIT
        device exec-out screencap -p > "$temp"
        [[ "$(od -An -tx1 -N8 "$temp" | tr -d ' \n')" == 89504e470d0a1a0a ]] || fail "Invalid screenshot"
        mv -- "$temp" "$file"
        message "Saved $file"
        ;;
    logcat)
        require_device
        pid="$(device shell pidof "$package" | tr -d '\r' | awk '{print $1}')"
        [[ $pid =~ ^[0-9]+$ ]] || fail "Launch Gully Cricket Test first."
        device logcat --pid="$pid"
        ;;
    test)
        require_device
        (cd "$repo" && ANDROID_SERIAL="$serial" gradle --no-daemon :app:connectedDebugAndroidTest "-PGC_API_URL=${GC_TEST_API_URL:-}")
        ;;
    help|-h|--help)
        cat <<'HELP'
Usage: bash scripts/cloud-emulator.sh COMMAND
  doctor      Check tools, disk space and usable KVM
  start       Boot Android and start the password-protected browser display
  run         Start, build debug APK, install and launch
  build       Build the debug APK
  install     Update and launch the existing debug APK
  status      Check the services and print the viewer URL
  password    Print the private viewer password
  screenshot [path.png]   Capture the device screen
  logcat      Stream logs for the app's active process
  test        Run connected Android instrumentation tests
  stop        Stop emulator and display services; keep emulator data
HELP
        ;;
    *) fail "Unknown command; run with help." ;;
esac

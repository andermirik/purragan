#!/system/bin/sh
# One invocation reconciles the desired command with one exact OEM process.
# frida-inject exit is not proof of readiness; only the target's state is.
ROOT=/data/local/tmp/nyanplay-hook
PROC=/proc
APP_FILES1=/data/user/0/dev.univ.nyanplay/files
APP_FILES2=/data/data/dev.univ.nyanplay/files
PACKAGE=com.incall.apps.vehiclesetting
EXPECTED=e769a32b28aaa460ef8a8ec70d665d6cfa5cbb211f1b2bd3f7236d3088f26eae
VERSION=10
umask 077
exec 2>/dev/null
finish() { printf 'NYAN_HOOK %s\n' "$1"; exit 0; }
[ "$(id -u)" = 0 ] || finish ROOT_REQUIRED
[ "$#" = 2 ] || [ "$#" = 3 ] || [ "$#" = 4 ] || finish BAD_ARGS
assets=$1
desired=$2
sound=${3:-0}
bridge=${4:-0}
case "$bridge" in 0|1) :;; *) finish BAD_ARGS;; esac
case "$sound" in 0) sound_value=off;; 1) sound_value=overlay;; *) finish BAD_ARGS;; esac
script=hook.js
if [ "$desired" = hint ]; then
    [ "$#" = 2 ] || finish BAD_ARGS
    ROOT=/data/local/tmp/nyanplay-hints
    PACKAGE=com.iflytek.cutefly.speechclient.hmi
    EXPECTED=9d21a5795bda7a1de09cf1ef2ef1973e38da0005d490859b882ab19e8dfbf07e
    VERSION=3
    script=hint.js
    desired=1
fi
case "$desired" in 0) command=disabled;; 1) command=enabled;; *) finish BAD_ARGS;; esac
case "$assets" in "$APP_FILES1"|"$APP_FILES1"/*|"$APP_FILES2"|"$APP_FILES2"/*) :;; *) finish BAD_ASSETS;; esac
case "$assets" in *'/../'*|*'/..'|*'/./'*|*'
'*|*'
'*) finish BAD_ASSETS;; esac
[ -d "$assets" ] && [ ! -L "$assets" ] || finish BAD_ASSETS
files="frida-inject hook.js race-in.wav race-out.wav car-bridge.dex"
[ "$script" = hint.js ] && files="frida-inject hint.js"
for f in $files; do
    [ -f "$assets/$f" ] && [ ! -L "$assets/$f" ] || finish BAD_ASSETS
done
[ ! -L "$ROOT" ] || finish BAD_STATE
if [ -e "$ROOT" ]; then [ -d "$ROOT" ] || finish BAD_STATE; fi
mkdir -p "$ROOT" && chmod 0700 "$ROOT" && chown 0:0 "$ROOT" && chmod 0751 "$ROOT" || finish BAD_STATE
CONTROL="$ROOT/control"
[ ! -L "$CONTROL" ] || finish BAD_STATE
if [ -e "$CONTROL" ]; then [ -d "$CONTROL" ] || finish BAD_STATE; fi
mkdir -p "$CONTROL" && chown 1000:1000 "$CONTROL" && chmod 0700 "$CONTROL" || finish BAD_STATE
boot=$(cat "$PROC/sys/kernel/random/boot_id")
case "$boot" in ''|*[!0-9a-f-]*) finish BAD_PROCESS;; esac
[ "${#boot}" = 36 ] || finish BAD_PROCESS
start_time() {
    # comm in /proc/PID/stat can contain spaces and parentheses.
    sed 's/^[0-9][0-9]* (.*) //' "$PROC/$1/stat" | awk '{print $20}'
}
self_start=$(start_time "$$")
case "$self_start" in ''|*[!0-9]*) finish BAD_PROCESS;; esac
lock="$ROOT/lock.$boot"
reap="$ROOT/reap.$boot"
locked=0
release() {
    if [ "$locked" = 1 ]; then rm -f "$lock/owner"; rmdir "$lock"; fi
}
trap release EXIT
trap 'exit 1' HUP INT TERM
if ! mkdir "$lock"; then
    [ ! -L "$lock" ] && [ -f "$lock/owner" ] || finish LOCKED
    read owner owner_start < "$lock/owner"
    case "$owner:$owner_start" in *[!0-9:]*|:|:*|*:) finish LOCKED;; esac
    if kill -0 "$owner" && [ "$(start_time "$owner")" = "$owner_start" ]; then finish LOCKED; fi
    # Only one stale-owner reaper may replace the old lock. A new boot uses new names.
    mkdir "$reap" || finish LOCKED
    read check_owner check_start < "$lock/owner"
    if [ "$check_owner:$check_start" != "$owner:$owner_start" ]; then rmdir "$reap"; finish LOCKED; fi
    rm -f "$lock/owner"
    rmdir "$lock" && mkdir "$lock"
    acquired=$?
    rmdir "$reap"
    [ "$acquired" = 0 ] || finish LOCKED
fi
locked=1
printf '%s %s\n' "$$" "$self_start" > "$lock/owner" || finish BAD_STATE
write_sound() {
    [ ! -L "$CONTROL/race_sound" ] || return 1
    if [ -f "$CONTROL/race_sound" ] && [ "$(cat "$CONTROL/race_sound")" = "$1" ]; then return 0; fi
    printf '%s\n' "$1" > "$ROOT/race_sound.$$" &&
        chown 1000:1000 "$ROOT/race_sound.$$" && chmod 0640 "$ROOT/race_sound.$$" &&
        mv -f "$ROOT/race_sound.$$" "$CONTROL/race_sound"
}
write_command() {
    [ "$script" = hook.js ] || return 0
    [ ! -L "$CONTROL/command" ] || return 1
    if [ -f "$CONTROL/command" ] && [ "$(cat "$CONTROL/command")" = "$1" ]; then return 0; fi
    printf '%s\n' "$1" > "$ROOT/command.$$" &&
        chown 1000:1000 "$ROOT/command.$$" && chmod 0640 "$ROOT/command.$$" &&
        mv -f "$ROOT/command.$$" "$CONTROL/command"
}
if [ "$script" = hook.js ]; then
write_sound "$sound_value" || finish BAD_STATE
token_source="${assets%/*}/car-broker.token"
token_target="$CONTROL/car-token"
[ ! -L "$token_target" ] || finish BAD_STATE
if [ -e "$token_source" ]; then
    [ -f "$token_source" ] && [ ! -L "$token_source" ] || finish BAD_ASSETS
    [ "$(stat -c %s "$token_source")" = 64 ] || finish BAD_ASSETS
    LC_ALL=C grep -Eq '^[0-9a-f]{64}$' "$token_source" || finish BAD_ASSETS
    if ! cmp -s "$token_source" "$token_target"; then
        cp "$token_source" "$ROOT/car-token.$$" &&
            chown 1000:1000 "$ROOT/car-token.$$" && chmod 0400 "$ROOT/car-token.$$" &&
            mv -f "$ROOT/car-token.$$" "$token_target" || finish BAD_STATE
    fi
elif [ -e "$token_target" ]; then
    rm -f "$token_target" || finish BAD_STATE
fi
fi
# Disable immediately. Enable only after verifying the OEM build and resident version.
if [ "$desired" = 0 ]; then write_command disabled || finish BAD_STATE; fi
pids=$(pidof "$PACKAGE")
pid=
for candidate in $pids; do
    case "$candidate" in ''|*[!0-9]*) finish BAD_PROCESS;; esac
    name=$(tr '\000' '\n' < "$PROC/$candidate/cmdline" | head -n 1)
    if [ "$name" = "$PACKAGE" ]; then
        [ -z "$pid" ] || finish MULTIPLE_TARGETS
        pid=$candidate
    fi
done
[ -n "$pid" ] || finish WAIT_TARGET
started=$(start_time "$pid")
case "$started" in ''|*[!0-9]*) finish BAD_PROCESS;; esac
key="$boot.$pid.$started"
attempts="$ROOT/attempts"
[ ! -L "$attempts" ] || finish BAD_STATE
mkdir -p "$attempts" && chown 0:0 "$attempts" && chmod 0700 "$attempts" || finish BAD_STATE
marker="$attempts/$key"
[ ! -L "$marker" ] || finish BAD_STATE
new=0
if [ ! -e "$marker" ]; then new=1; else [ -d "$marker" ] || finish BAD_STATE; fi
apk_line=$(pm path "$PACKAGE")
case "$apk_line" in *'
'*|'') finish WRONG_BUILD;; package:*) apk=${apk_line#package:};; *) finish WRONG_BUILD;; esac
case "$apk" in /system/*.apk|/vendor/*.apk|/product/*.apk|/data/app/*.apk) :;; *) finish WRONG_BUILD;; esac
case "$apk" in *[!A-Za-z0-9_./=+-]*|*'/../'*) finish WRONG_BUILD;; esac
fingerprint=$(stat -c '%d:%i:%s:%Y' "$apk")
[ -n "$fingerprint" ] || finish WRONG_BUILD
identity="$apk|$fingerprint"
validated=
if [ -f "$marker/apk.identity" ] && [ ! -L "$marker/apk.identity" ]; then validated=$(cat "$marker/apk.identity"); fi
if [ "$identity" != "$validated" ]; then
    hash=$(sha256sum "$apk" | awk '{print $1}')
    if [ "$hash" != "$EXPECTED" ]; then write_command disabled; finish WRONG_BUILD; fi
    if [ "$new" = 0 ]; then printf '%s\n' "$identity" > "$marker/apk.identity" || finish BAD_STATE; fi
fi
state="$CONTROL/state.json"
read_state() {
    state_pid= state_version= state_ready= state_enabled= state_error=
    [ -f "$state" ] && [ ! -L "$state" ] || return
    [ "$(stat -c %s "$state")" -le 4096 ] || return
    json=$(tr -d '\r\n' < "$state")
    state_pid=$(printf '%s' "$json" | sed -n 's/.*"pid"[[:space:]]*:[[:space:]]*\([0-9][0-9]*\).*/\1/p')
    state_version=$(printf '%s' "$json" | sed -n 's/.*"hookVersion"[[:space:]]*:[[:space:]]*\([0-9][0-9]*\).*/\1/p')
    if printf '%s' "$json" | grep -q '"ready"[[:space:]]*:[[:space:]]*true'; then state_ready=1; fi
    if printf '%s' "$json" | grep -q '"enabled"[[:space:]]*:[[:space:]]*true'; then state_enabled=1
    elif printf '%s' "$json" | grep -q '"enabled"[[:space:]]*:[[:space:]]*false'; then state_enabled=0; fi
    if printf '%s' "$json" | grep -Eq '"error"[[:space:]]*:[[:space:]]*(null|"")'; then state_error=0; else state_error=1; fi
}
state_result() {
    read_state
    if [ "$state_pid" = "$pid" ] && [ -n "$state_version" ] && [ "$state_version" != "$VERSION" ]; then
        write_command disabled
        finish UPDATE_REBOOT
    fi
    # A previous process can reuse a PID. Only trust state after this key was attempted.
    if [ -f "$marker/attempted" ] && [ "$state_pid" = "$pid" ] && [ "$state_version" = "$VERSION" ] &&
            [ "$state_ready" = 1 ] && [ "$state_error" = 0 ] &&
            [ "$state_enabled" = "$desired" ]; then
        [ "$desired" = 1 ] && finish READY_ENABLED
        finish READY_DISABLED
    fi
}
# The launcher owns the process identity separately from JS's human-readable status.
# Old-boot status is not evidence that a hook exists in a reused PID.
if [ -f "$ROOT/resident.key" ] && [ ! -L "$ROOT/resident.key" ]; then
    resident=$(cat "$ROOT/resident.key")
    if [ "$resident" != "$key" ]; then
        [ ! -L "$state" ] || finish BAD_STATE
        rm -f "$state"
    fi
fi
# Detect a resident incompatible version before starting another injector.
read_state
if [ "$state_pid" = "$pid" ] && [ -n "$state_version" ] && [ "$state_version" != "$VERSION" ]; then
    write_command disabled
    finish UPDATE_REBOOT
fi
write_command "$command" || finish BAD_STATE
if [ "$new" = 0 ]; then
    state_result
    finish UNCERTAIN
fi
# Disabled on a fresh process requires no injection.
[ "$desired" = 1 ] || [ "$bridge" = 1 ] || finish DISABLED
[ ! -L "$ROOT/resident.key" ] || finish BAD_STATE
printf '%s\n' "$key" > "$ROOT/resident.key" && chmod 0600 "$ROOT/resident.key" && chown 0:0 "$ROOT/resident.key" || finish BAD_STATE
# An old status must never acknowledge this new process instance.
[ ! -L "$state" ] || finish BAD_STATE
rm -f "$state"
if [ "$script" = hook.js ]; then
rm -f "$CONTROL/launch-request.json" "$CONTROL/launch-state.json"
# Both sounds must be ready before any new hook can run. A partial copy cannot
# acknowledge readiness or trigger injection; a fresh process retries the pair.
audio_files="race-in.wav race-out.wav car-bridge.dex"
for f in $audio_files; do
    cp "$assets/$f" "$ROOT/$f.$$" && chmod 0640 "$ROOT/$f.$$" && chown 0:1000 "$ROOT/$f.$$" &&
        mv -f "$ROOT/$f.$$" "$ROOT/$f" || finish BAD_ASSETS
done
fi
# Only cache the immutable large asset. Both identities must still match.
binary="$ROOT/frida-inject"
stamp="$ROOT/binary.identity"
[ ! -L "$binary" ] && [ ! -L "$stamp" ] || finish BAD_STATE
src=$(stat -c '%d:%i:%s:%Y:%Z' "$assets/frida-inject") || finish BAD_ASSETS
dst=
if [ -f "$binary" ]; then dst=$(stat -c '%d:%i:%s:%Y:%Z' "$binary"); fi
if [ -z "$dst" ] || [ ! -f "$stamp" ] || [ "$(cat "$stamp")" != "$src|$dst" ]; then
    cp "$assets/frida-inject" "$ROOT/inject.$$" && chmod 0750 "$ROOT/inject.$$" &&
        chown 0:1000 "$ROOT/inject.$$" && mv -f "$ROOT/inject.$$" "$binary" || finish BAD_ASSETS
    dst=$(stat -c '%d:%i:%s:%Y:%Z' "$binary") || finish BAD_ASSETS
    printf '%s
' "$src|$dst" > "$stamp" || finish BAD_STATE
fi
cp "$assets/$script" "$ROOT/hook.$$" && chmod 0640 "$ROOT/hook.$$" && chown 0:1000 "$ROOT/hook.$$" &&
    mv -f "$ROOT/hook.$$" "$ROOT/hook.js" || finish BAD_ASSETS
[ "$(start_time "$pid")" = "$started" ] &&
    [ "$(tr '\000' '\n' < "$PROC/$pid/cmdline" | head -n 1)" = "$PACKAGE" ] || finish PROCESS_CHANGED
# The attempt marker is committed before running code. A timeout cannot cause a retry.
mkdir "$marker" && printf '%s\n' "$identity" > "$marker/apk.identity" &&
    printf '%s\n' "$VERSION" > "$marker/attempted" || finish BAD_STATE
timeout 10 "$ROOT/frida-inject" -p "$pid" -s "$ROOT/hook.js" -e >/dev/null 2>&1
[ "$(start_time "$pid")" = "$started" ] || finish PROCESS_CHANGED
# Give Java.perform and the command watcher a bounded interval to publish readiness.
count=0
while [ "$count" -lt 6 ]; do
    state_result
    count=$((count+1))
    [ "$count" -lt 6 ] && sleep 0.2
done
finish UNCERTAIN

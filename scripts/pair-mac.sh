#!/bin/sh
# Links the connected phone to this Mac: transcripts then arrive on their own, for Claude to read.
# Installs a small receiver that starts at login. To undo: ./scripts/pair-mac.sh remove
set -eu
PKG=fr.hugoblanc.recorder
LABEL=fr.hugoblanc.recorder-sync
PORT=47653
DIR="$HOME/.recorder-sync"
PLIST="$HOME/Library/LaunchAgents/$LABEL.plist"
ROOT=$(cd "$(dirname "$0")/.." && pwd)

if [ "${1:-}" = remove ]; then
    launchctl bootout "gui/$(id -u)/$LABEL" 2>/dev/null || true
    rm -f "$PLIST"
    rm -rf "$DIR"
    adb shell "run-as $PKG rm -rf files/mac" || echo "Téléphone non branché : l'app garde l'ancien lien."
    echo "Lien supprimé. Les transcriptions déjà reçues restent sur le Mac."
    exit 0
fi

adb get-state >/dev/null 2>&1 || { echo "Branche le téléphone, puis relance."; exit 1; }
host="${RECORDER_HOST:-$(scutil --get LocalHostName).local}"
case "$host" in *[!0-9.]*) name="DNS:$host" ;; *) name="IP:$host" ;; esac

umask 077
mkdir -p "$DIR" "$(dirname "$PLIST")"
# Copied out of the project: macOS keeps background services out of ~/Documents.
cp "$ROOT/mac/receiver.py" "$DIR/receiver.py"
openssl rand -hex 32 > "$DIR/token"
openssl req -x509 -newkey rsa:2048 -nodes -days 3650 \
    -subj "/CN=recorder" -addext "subjectAltName=$name" \
    -keyout "$DIR/key.pem" -out "$DIR/cert.pem" 2>/dev/null

cat > "$PLIST" <<PLIST_END
<?xml version="1.0" encoding="UTF-8"?>
<!DOCTYPE plist PUBLIC "-//Apple//DTD PLIST 1.0//EN" "http://www.apple.com/DTDs/PropertyList-1.0.dtd">
<plist version="1.0">
<dict>
    <key>Label</key><string>$LABEL</string>
    <key>ProgramArguments</key>
    <array><string>/usr/bin/python3</string><string>$DIR/receiver.py</string></array>
    <key>EnvironmentVariables</key><dict><key>RECORDER_PORT</key><string>$PORT</string></dict>
    <key>RunAtLoad</key><true/>
    <key>KeepAlive</key><true/>
    <key>StandardErrorPath</key><string>$DIR/receiver.log</string>
</dict>
</plist>
PLIST_END
launchctl bootout "gui/$(id -u)/$LABEL" 2>/dev/null || true
launchctl bootstrap "gui/$(id -u)" "$PLIST"

# Without the token, a working receiver answers 401.
tries=0
until [ "$(curl -s -o /dev/null -w '%{http_code}' --noproxy '*' --cacert "$DIR/cert.pem" \
    --connect-to "$host:$PORT:127.0.0.1:$PORT" -X POST "https://$host:$PORT/transcripts")" = 401 ]; do
    tries=$((tries + 1))
    [ "$tries" -lt 10 ] || { echo "Le récepteur ne démarre pas : voir $DIR/receiver.log"; exit 1; }
    sleep 1
done

put() { adb shell "run-as $PKG sh -c 'umask 077; mkdir -p files/mac; cat > files/mac/$1'"; }
put cert.pem < "$DIR/cert.pem"
put token < "$DIR/token"
printf 'https://%s:%s' "$host" "$PORT" | put url
adb shell pm grant "$PKG" android.permission.ACCESS_LOCAL_NETWORK
echo "Téléphone relié à $host. Ouvre Recorder : les transcriptions en attente partent toutes seules."

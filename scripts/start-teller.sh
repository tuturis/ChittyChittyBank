#!/usr/bin/env bash
# Start the packaged teller demo on the dev container's shared desktop.
set -euo pipefail
cd "$(dirname "$0")/.."
: "${DISPLAY:?Open this terminal in the Codespaces teller desktop container}"

export CHITTY_BANK_SERVER_URL=http://127.0.0.1:8080
mkdir -p "$HOME/.cache/chitty-chitty-bank"
exec 9>"$HOME/.cache/chitty-chitty-bank/teller.lock"
if ! flock -n 9; then
    echo "The teller launcher is already running. Open port 6080 to use it." >&2
    exit 1
fi
if (: > /dev/tcp/127.0.0.1/8080) 2>/dev/null; then
    echo "Port 8080 is already in use. Stop that server before starting the teller." >&2
    exit 1
fi

server_pid=
client_pid=
stop_demo() {
    local pid
    for pid in "$client_pid" "$server_pid"; do
        if [[ -n $pid ]]; then kill "$pid" 2>/dev/null || true; fi
    done
    wait || true
}
trap stop_demo EXIT
trap 'exit 130' INT
trap 'exit 143' TERM
trap 'exit 129' HUP

./mvnw -B -ntp -DskipTests package
server_log=target/teller-server.log
java -jar target/ChittyChittyBank-0.0.1-server.jar \
    --server.address=127.0.0.1 --server.port=8080 > "$server_log" 2>&1 &
server_pid=$!
echo "Waiting for the server and MySQL. Server log: $server_log"
ready() {
    curl --silent --fail --max-time 2 --output /dev/null \
        -X POST -H 'Content-Type: application/json' "$CHITTY_BANK_SERVER_URL/ticker"
}
deadline=$((SECONDS + 120))
until ready; do
    if ! kill -0 "$server_pid" 2>/dev/null || (( SECONDS >= deadline )); then
        echo "The teller API did not become ready." >&2
        tail -n 35 "$server_log" >&2
        exit 1
    fi
    sleep 1
done

echo "Open Ports → Teller desktop (6080) → Open in Browser. Press Ctrl+C here to stop."
java -Dprism.order=sw -jar target/ChittyChittyBank-0.0.1-client.jar &
client_pid=$!
wait -n "$server_pid" "$client_pid"

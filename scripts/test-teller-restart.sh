#!/usr/bin/env bash
# Exercise the normal launcher against a disposable Compose project.
set -euo pipefail
cd "$(dirname "$0")/.."
api=http://127.0.0.1:8080
receipt=target/restart-customer.json

if [[ ${1:-} == verify ]]; then
    dni=$(jq -er .dni "$receipt")
    curl -fsS --retry-connrefused --retry 60 --retry-delay 2 --retry-max-time 150 \
        "$api/teller/customers?dni=$dni" | jq -se --slurpfile saved "$receipt" '.[0] == $saved[0]'
    echo "Customer $dni survived MySQL container replacement"
    exit 0
fi

log=target/restart-launcher.log
./scripts/start-teller.sh > "$log" 2>&1 &
launcher=$!
cleanup() {
    result=$?
    if [[ -n $launcher ]]; then
        kill -TERM "$launcher" 2>/dev/null || true
        wait "$launcher" 2>/dev/null || true
    fi
    if (( result != 0 )); then tail -n 80 "$log" >&2; fi
}
trap cleanup EXIT

window_open() {
    local windows
    windows=$(xwininfo -root -tree) || return 1
    [[ $windows == *'"Chitty Chitty Bank"'* ]]
}
for (( attempt=0; attempt<150; attempt++ )); do
    if window_open; then break; fi
    kill -0 "$launcher"
    sleep 1
done
window_open || { echo 'Teller window did not appear on the desktop' >&2; exit 1; }

if timeout 10s ./scripts/start-teller.sh > target/restart-duplicate.log 2>&1; then
    echo 'A second launcher unexpectedly succeeded' >&2
    exit 1
else
    status=$?
    [[ $status == 1 ]] && grep -iq 'already running' target/restart-duplicate.log || {
        cat target/restart-duplicate.log >&2
        exit 1
    }
fi

request_id=$(cat /proc/sys/kernel/random/uuid)
dni="smoke-$request_id"
office=$(curl -fsS -X POST -H 'Content-Type: application/json' "$api/bank" | jq -er '.branches[0].id')
jq -n --arg dni "$dni" --arg id "$request_id" --argjson office "$office" \
    '{dni: $dni, requestId: $id, name: "Persistence check", officeId: $office, amount: 1000}' |
    curl -fsS --header 'Content-Type: application/json' --data-binary @- "$api/teller/customers" > "$receipt"
jq -e --arg dni "$dni" '.id != null and .dni == $dni and (.accounts | length) == 1 and .accounts[0].balance == 1000' "$receipt"

kill -TERM "$launcher"
status=0
wait "$launcher" || status=$?
launcher=
[[ $status == 143 ]]
if window_open || curl -sS -o /dev/null --max-time 2 "$api/customer" 2>/dev/null; then
    echo 'A teller window or server remained after launcher shutdown' >&2
    exit 1
fi
echo 'Teller launcher showed the window, refused a duplicate, and stopped both JARs'

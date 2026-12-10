#!/usr/bin/env bash
# Run inside the dev container with a fresh, disposable MySQL schema.
set -euo pipefail
cd "$(dirname "$0")/.."
: "${SPRING_DATASOURCE_URL:?Supply the JDBC URL of the disposable smoke database}"
: "${SPRING_DATASOURCE_USERNAME:?Supply the smoke database user}"
: "${SPRING_DATASOURCE_PASSWORD:?Supply the smoke database password}"

server=target/ChittyChittyBank-0.0.1-server.jar
client=target/ChittyChittyBank-0.0.1-client.jar
scratch=$(mktemp -d)
pid=
cleanup() {
    status=$?
    if [[ -n $pid ]]; then
        kill "$pid" 2>/dev/null || true
        wait "$pid" 2>/dev/null || true
    fi
    if (( status != 0 )); then
        for log in "$scratch"/*.log; do
            if [[ -f $log ]]; then tail -n 100 "$log" >&2; fi
        done
    fi
    rm -rf "$scratch"
}
trap cleanup EXIT

check_launcher() {
    if [[ ! -s $1 ]]; then echo "Missing packaged JAR: $1" >&2; return 1; fi
    unzip -p "$1" META-INF/MANIFEST.MF | tr -d '\r' > "$scratch/manifest"
    grep -Fx "Start-Class: $2" "$scratch/manifest"
    grep -Fx 'Main-Class: org.springframework.boot.loader.JarLauncher' "$scratch/manifest"
}
check_launcher "$server" com.ChittyBankService.ChittyChittyBankApplication
check_launcher "$client" com.ChittyBankService.Client.Main
jar tf "$client" > "$scratch/contents"
while IFS= read -r resource; do
    grep -Fx "BOOT-INF/classes/com/${resource#*/com/}" "$scratch/contents"
done < <(find src/main -type f \( -name '*.fxml' -o -name '*.css' \))

# A non-default port also exercises the client URL override.
export SERVER_PORT=18080
export CHITTY_BANK_SERVER_URL="http://127.0.0.1:$SERVER_PORT"
java -jar "$server" > "$scratch/server.log" 2>&1 &
pid=$!
post() {
    curl --silent --show-error --fail --max-time 10 -X POST -H 'Content-Type: application/json' "$CHITTY_BANK_SERVER_URL/$1"
}
for (( attempt=0; attempt<90; attempt++ )); do
    if post ticker > "$scratch/before.json" 2>/dev/null; then break; fi
    kill -0 "$pid"
    sleep 1
done
if [[ ! -s $scratch/before.json ]]; then
    echo "The server did not respond on $CHITTY_BANK_SERVER_URL" >&2
    exit 1
fi
jq -e 'length == 0' "$scratch/before.json" > /dev/null
post bank > "$scratch/first.json"
post bank > "$scratch/second.json"
jq -e -s '.[0].id != null and .[0].id == .[1].id and
    all(.[]; .name == "Chitty Chitty Bank" and (.branches | length) == 1)' \
    "$scratch/first.json" "$scratch/second.json" > /dev/null
post ticker | jq -e 'length == 1 and .[0].curreny == "GBP"' > /dev/null
curl -fsS "$CHITTY_BANK_SERVER_URL/customer/find/234" |
    jq -e '.dni == "234" and any(.accounts[]; .currency == "EUR" and .balance == 9000)' > /dev/null
echo 'MySQL smoke passed: first and repeat bank requests, GBP ticker, seeded customer'

mkdir "$scratch/classes"
javac -d "$scratch/classes" scripts/ClientSmoke.java
printf 'Premain-Class: ClientSmoke\n' > "$scratch/agent.mf"
jar cfm "$scratch/ui-test.jar" "$scratch/agent.mf" -C "$scratch/classes" .
timeout 120s xvfb-run -a java -Dprism.order=sw "-javaagent:$scratch/ui-test.jar" -jar "$client" > "$scratch/client.log" 2>&1
grep -F 'PASS: ' "$scratch/client.log"
grep -F 'Desktop smoke passed:' "$scratch/client.log"

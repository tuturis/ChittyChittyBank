#!/usr/bin/env bash
# Run on the Docker host with the Codespaces Compose project up and both JARs built.
set -euo pipefail
cd "$(dirname "$0")/.."
export COMPOSE_FILE=${COMPOSE_FILE:-.devcontainer/compose.yaml}
app=$(docker compose ps -q app)
: "${app:?Start the Codespaces container before testing the upgrade}"
workspace=/workspaces/ChittyChittyBank
jar=ChittyChittyBank-0.0.1-server.jar
# Last master release with the integer office fee and two-decimal ticker rate.
legacy=a4457dbe18fbdf5cee2c7e3f540984f54a0320ea
git cat-file -e "$legacy^{commit}" || { echo 'Fetch repository history for the legacy release.' >&2; exit 1; }
app_run() { docker exec --user vscode "$app" "$@"; }
app_run test -s "$workspace/target/$jar"
scratch=$(app_run mktemp -d /tmp/teller-upgrade-XXXXXXXX)
run=$(basename "$scratch" | tr '[:upper:]' '[:lower:]')
db="$run-mysql"
api="$run-server"
created_db=
created_api=
image=$(docker inspect -f '{{.Image}}' "$app")
network=$(docker inspect -f '{{range $name, $value := .NetworkSettings.Networks}}{{println $name}}{{end}}' "$app" | head -n 1)

cleanup() {
    result=$?
    if [[ -n $created_api ]]; then
        if (( result != 0 )); then docker logs --tail 60 "$api" >&2; fi
        docker rm -f "$api" >/dev/null
    fi
    if [[ -n $created_db ]]; then docker rm -f -v "$db" >/dev/null; fi
    app_run rm -rf -- "$scratch"
}
trap cleanup EXIT

# All writes go to a new disposable instance on the project's private network.
docker run -d --name "$db" --network "$network" --tmpfs /var/lib/mysql \
    -e MYSQL_RANDOM_ROOT_PASSWORD=yes -e MYSQL_DATABASE=upgrade \
    -e MYSQL_USER=chitty -e MYSQL_PASSWORD=chittychitty mysql:5.7.44 >/dev/null
created_db=1
sql() {
    docker exec "$db" sh -c 'MYSQL_PWD="$MYSQL_PASSWORD" exec mysql --protocol=tcp -h127.0.0.1 -u"$MYSQL_USER" -D"$MYSQL_DATABASE" -N -B -e "$1"' sh "$1"
}
git archive "$legacy" .mvn mvnw pom.xml src | docker exec --user vscode -i "$app" tar xf - -C "$scratch"
app_run bash -c 'cd "$1" && bash mvnw -B -ntp -DskipTests package' bash "$scratch"
for (( attempt=0; attempt<90; attempt++ )); do
    if sql 'select 1' >/dev/null 2>&1; then break; fi
    sleep 1
done
sql 'select 1' >/dev/null

start_server() {
    local from=$1
    docker create --name "$api" --network "$network" \
        -e "SPRING_DATASOURCE_URL=jdbc:mysql://$db:3306/upgrade?useSSL=false" \
        -e SPRING_DATASOURCE_USERNAME=chitty -e SPRING_DATASOURCE_PASSWORD=chittychitty \
        --entrypoint /opt/liberica-jdk8/bin/java "$image" -jar "/tmp/$jar" >/dev/null
    created_api=1
    docker cp "$app:$from/$jar" - | docker cp - "$api:/tmp"
    docker start "$api" >/dev/null
    for (( attempt=0; attempt<90; attempt++ )); do
        if api_call ticker -X POST -H 'Content-Type: application/json' >/dev/null 2>&1; then return; fi
        [[ $(docker inspect -f '{{.State.Running}}' "$api") == true ]] || return 1
        sleep 1
    done
    echo 'The upgrade test server did not start' >&2
    return 1
}
api_call() {
    local endpoint=$1
    shift
    app_run curl --noproxy '*' -fsS --max-time 10 "$@" "http://$api:8080/$endpoint"
}
snapshot() {
    sql 'select id, name, dni from Customer order by id;
         select id, branch_id, customer_id, currency from Account order by id;
         select id, account_id, ammount, details, timestamp from Transaction order by id;
         select account_id, sum(ammount) from Transaction group by account_id order by account_id;
         select id, curreny, cast(rate as decimal(19,2)) from Ticker order by id;
         select id, cast(fee as decimal(10,2)) from Branch order by id'
}
column_scale() {
    sql "select numeric_scale from information_schema.columns where table_schema=database()
         and table_name='$1' and column_name='$2'"
}

start_server "$scratch/target"
api_call bank -X POST -H 'Content-Type: application/json' >/dev/null
sql "insert into Ticker (id, curreny, rate) values (-1, 'CHF', 0.53)"
[[ $(column_scale Branch fee) == 0 && $(column_scale Ticker rate) == 2 ]]
[[ $(sql 'select count(*) from Transaction') == 4 ]]
account=$(sql "select a.id from Account a join Customer c on a.customer_id=c.id where c.dni='234'")
office=$(sql 'select id from Branch')
[[ $(sql "select sum(ammount) from Transaction where account_id=$account") == 9000.00 ]]
[[ $(sql "select sum(t.ammount) from Transaction t join Account a on t.account_id=a.id where a.currency='GBP' and a.branch_id=$office") == 1000000.00 ]]
before=$(snapshot)
docker rm -f "$api" >/dev/null
created_api=

start_server "$workspace/target"
after=$(snapshot)
diff -u <(echo "$before") <(echo "$after")
[[ $(column_scale Branch fee) -ge 1 && $(column_scale Ticker rate) -ge 6 ]] || {
    echo 'The upgrade did not widen the fee and rate columns.' >&2
    exit 1
}
api_call 'teller/customers?dni=234' | docker exec -i "$app" jq -e --argjson id "$account" --argjson office "$office" \
    '.dni == "234" and any(.accounts[]; .id == $id and .officeId == $office and (.balance|tonumber) == 9000)' >/dev/null
sql "update Branch set fee=2.5 where id=$office; update Ticker set rate=0.679479 where curreny='GBP'"
customer=$(sql "select id from Customer where dni='234'")
api_call "teller/customers/$customer/accounts/$account/exchange/quote" -H 'Content-Type: application/json' \
    -d "{\"officeId\":$office,\"direction\":\"BUY\",\"currency\":\"GBP\",\"quantity\":1000}" | docker exec -i "$app" jq -e \
    '(.rate|tonumber) == 0.679479 and (.feePercent|tonumber) == 2.5 and (.total|tonumber) == 696.47' >/dev/null
echo 'MySQL upgrade passed: the seeded accounts, stock, balances, rates and four ledger entries survived; the upgraded quote used a six-place rate and fractional office fee.'

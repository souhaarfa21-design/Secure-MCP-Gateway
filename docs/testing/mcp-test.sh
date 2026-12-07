# Helpers for the Secure MCP Gateway test plan. Load them with:  source docs/testing/mcp-test.sh
# Needs curl, jq and docker. Set DEMO_PASSWORD first (the value in gateway/.env).
GW=${GW:-http://localhost:8080}
AG=${AG:-http://localhost:8081}

# token <user> [password]  -> prints a JWT (empty if the login fails)
token() {
  curl -s -X POST "$GW/token" -H 'Content-Type: application/json' \
    -d "{\"username\":\"$1\",\"password\":\"${2:-$DEMO_PASSWORD}\",\"agent\":\"manual-test\"}" | jq -r '.access_token // empty'
}

# _mcp <token> '<json-rpc request>'  -> opens an MCP session, sends the request, prints the JSON answer
_mcp() {
  local T=$1 REQ=$2 SID
  local H=(-H "Authorization: Bearer $T" -H 'Content-Type: application/json' -H 'Accept: application/json, text/event-stream')
  SID=$(curl -s -D - -o /dev/null -X POST "$GW/mcp" "${H[@]}" \
    -d '{"jsonrpc":"2.0","id":1,"method":"initialize","params":{"protocolVersion":"2025-06-18","capabilities":{},"clientInfo":{"name":"manual-test","version":"1"}}}' \
    | grep -i '^mcp-session-id' | cut -d' ' -f2 | tr -d '\r')
  if [ -z "$SID" ]; then echo "no MCP session: HTTP 401 (missing, bad or expired token)" >&2; return 1; fi
  curl -s -o /dev/null -X POST "$GW/mcp" "${H[@]}" -H "Mcp-Session-Id: $SID" \
    -d '{"jsonrpc":"2.0","method":"notifications/initialized"}'
  curl -s -X POST "$GW/mcp" "${H[@]}" -H "Mcp-Session-Id: $SID" -d "$REQ" | sed 's/^data: *//' | grep '^{'
}

# mcp <token> <tool> '<json arguments>'  -> prints "isError=true|false" then the tool's text answer
mcp() {
  local ARGS=${3:-'{}'}
  _mcp "$1" "{\"jsonrpc\":\"2.0\",\"id\":2,\"method\":\"tools/call\",\"params\":{\"name\":\"$2\",\"arguments\":$ARGS}}" \
    | jq -r '.result | "isError=\(.isError // false)\n\(.content[0].text)"'
}

# mcp_list <token>  -> names of the tools the gateway offers
mcp_list() {
  _mcp "$1" '{"jsonrpc":"2.0","id":2,"method":"tools/list"}' | jq -r '.result.tools[].name'
}

# admin_get <path>, admin_post <path>  -> REST calls with the token in $ADMIN; prints body + HTTP code
admin_get()  { curl -s -w '\nHTTP %{http_code}\n' "$GW$1" -H "Authorization: Bearer $ADMIN"; }
admin_post() { curl -s -w '\nHTTP %{http_code}\n' -X POST "$GW$1" -H "Authorization: Bearer $ADMIN"; }

# chat <token> "<question>"  -> asks the agent app (port 8081) and prints its answer
chat() {
  curl -s -X POST "$AG/api/chat" -H "Authorization: Bearer $1" -H 'Content-Type: application/json' \
    -d "$(jq -n --arg m "$2" '{message:$m}')" | jq -r '.answer // .'
}

# sql "<query>"  -> runs SQL in Postgres as the owner login (test setup and checks)
sql() { docker exec -i mcp-gateway-postgres psql -U gateway -d gateway -At -c "$1"; }

# ro "<query>"  -> runs SQL as the read-only login the gateway uses for the agent's queries
ro() { docker exec -e PGPASSWORD="${READONLY_DB_PASSWORD:-readonlypass}" mcp-gateway-postgres \
         psql -h localhost -U gateway_readonly -d gateway -At -c "$1"; }

# last_audit [n]  -> the n newest audit rows (default 3)
last_audit() { sql "SELECT id, username, tool, decision, coalesce(control,'-'), left(coalesce(reason,''),70), row_count FROM audit_log ORDER BY id DESC LIMIT ${1:-3}"; }

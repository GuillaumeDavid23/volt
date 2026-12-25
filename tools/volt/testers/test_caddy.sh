#!/bin/sh
# The deploy/*.inc files with a real Caddy and the real server, on local ports: sh test_caddy.sh /path/to/caddy
set -eu
caddy=$1 here=$(cd "$(dirname "$0")" && pwd) d=$(mktemp -d)
trap 'kill $(cat "$d"/*.pid) 2>/dev/null; rm -rf "$d"' EXIT
mkdir -p "$d/files/updates/v1/apk" "$d/files/maps/1"
head -c 100000 /dev/urandom > "$d/files/maps/1/A.mwm"
echo apk > "$d/files/updates/v1/apk/VoltNav-200-a-arm64.apk"
cd "$here"
DB_PATH=$d/t.db python3 - > "$d/ids" <<'P'
import os, uuid
from store import Store
st = Store(os.environ["DB_PATH"])
st.put_release({"version_code": 200, "name": "x", "channel": "alpha", "state": "active", "file": "VoltNav-200-a-arm64.apk", "size": 4, "sha256": "0" * 64})
_, code = st.create_invitation("A", max_uses=9)
dev, key, _ = st.enroll(code, str(uuid.uuid4()), "Camille", age_15=True)
print(dev["id"], key, code, st.ticket(200))
P
read -r dev key code ticket < "$d/ids"
DB_PATH=$d/t.db PORT=18091 TRUST_PROXY=1 python3 server.py 2>"$d/server.log" & echo $! > "$d/server.pid"
sed 's/voltnav-testers:8091/127.0.0.1:18091/' deploy/voltnav-testers.inc > "$d/testers.inc"
sed 's/voltnav-testers:8091/127.0.0.1:18091/' deploy/voltnav-private-files.inc > "$d/private.inc"
hash=$("$caddy" hash-password --plaintext shared)
cat > "$d/Caddyfile" <<C
{
	admin off
	auto_https off
}
http://127.0.0.1:18080 {
	import $d/testers.inc
	@private path /updates/* /maps/*
	handle @private {
		import $d/private.inc
		basic_auth @voltshared {
			phone $hash
		}
		root * $d/files
		file_server
	}
	handle {
		respond "site" 200
	}
}
C
"$caddy" run --config "$d/Caddyfile" 2>"$d/caddy.log" & echo $! > "$d/caddy.pid"
sleep 2
u=http://127.0.0.1:18080 bad=0
want() { got=$(curl -s -o "$d/out" -D "$d/head" -w '%{http_code}' "$@"); if [ "$got" = "$code_wanted" ]; then echo "ok   $what"; else echo "FAIL $what: $got, wanted $code_wanted"; bad=1; fi; }
t() { code_wanted=$1 what=$2; shift 2; want "$@"; }
t 200 "site untouched" $u/
t 308 "admin redirect" $u/testeurs/admin
t 200 "admin page" $u/testeurs/admin/
t 200 "admin script" $u/testeurs/admin/app.js
t 404 "auth door closed from outside" $u/testeurs/internal/auth
t 404 "same, encoded" "$u/testeurs/%69nternal/auth"
t 404 "same, double slash" --path-as-is "$u/testeurs//internal/auth"
t 200 "invitation read" -H 'Content-Type: application/json' -d "{\"code\":\"$code\"}" $u/testeurs/api/v1/invitation
t 401 "map without access" $u/maps/1/A.mwm
grep -qi '^www-authenticate: basic' "$d/head" || { echo "FAIL no WWW-Authenticate"; bad=1; }
t 401 "map with a wrong key" -u "$dev:wrong" $u/maps/1/A.mwm
t 200 "map with the phone's access" -u "$dev:$key" $u/maps/1/A.mwm
t 200 "map with the shared password" -u phone:shared $u/maps/1/A.mwm
t 401 "map with a wrong password" -u phone:wrong $u/maps/1/A.mwm
t 206 "map piece" -u "$dev:$key" -H 'Range: bytes=512-1023' $u/maps/1/A.mwm
[ "$(wc -c < "$d/out")" = 512 ] || { echo "FAIL piece size"; bad=1; }
t 200 "APK with a ticket, no access" "$u/updates/v1/apk/VoltNav-200-a-arm64.apk?t=$ticket"
t 403 "same ticket on a map" "$u/maps/1/A.mwm?t=$ticket"
t 401 "forged forwarded address does not help" -H 'X-Forwarded-Uri: /updates/v1/apk/VoltNav-200-a-arm64.apk?t='"$ticket" $u/maps/1/A.mwm
head -c 5000000 /dev/zero > "$d/big"
t 413 "body too large" -H 'Content-Type: application/json' -H 'Expect:' --data-binary @"$d/big" -m 10 $u/testeurs/api/v1/enroll
if grep -q "$key\|$ticket\|$code" "$d/server.log" "$d/caddy.log"; then echo "FAIL a secret in a log"; bad=1; else echo "ok   no secret in the logs"; fi
exit $bad

#!/usr/bin/env bash
# agenda.sh: made-up appointments in the calendar of the phone. Android's own question allows it, the address is found
# in the map and its trip opens in one tap, planned to be there on time; a place without a number opens the search.
. "$(dirname "$0")/../scenario.sh"
empty_garage
SYNC='caller_is_syncadapter=true&account_name=volt&account_type=LOCAL'
content() { adb shell "content $*" < /dev/null | tr -d '\r'; }
forget() { content "delete --uri 'content://com.android.calendar/calendars?$SYNC' --where \"account_name='volt'\"" > /dev/null; }
appointment() { # appointment <title> <place> <hours ahead>
  local start=$(( ($(adb shell date +%s | tr -d '\r') + $3 * 3600) * 1000 ))
  content "insert --uri content://com.android.calendar/events --bind calendar_id:i:$CALENDAR --bind title:s:'$1'" \
    "--bind eventLocation:s:'$2' --bind dtstart:l:$start --bind dtend:l:$((start + 3600000))" \
    "--bind eventTimezone:s:Europe/Paris"
}
forget
content "insert --uri 'content://com.android.calendar/calendars?$SYNC' --bind name:s:volt --bind account_name:s:volt" \
  "--bind account_type:s:LOCAL --bind ownerAccount:s:volt --bind calendar_displayName:s:volt" \
  "--bind calendar_access_level:i:700 --bind visible:i:1 --bind sync_events:i:1"
CALENDAR=$(content "query --uri content://com.android.calendar/calendars --projection _id --where \"account_name='volt'\"" \
  | sed -n 's/.*_id=\([0-9]*\).*/\1/p' | head -1)
[ -n "$CALENDAR" ] || { say "FAIL $NAME: no calendar on the phone"; fail=1; exit; }
appointment Workshop "16 rue Pasteur 80550 Le Crotoy" 6
appointment Library "Bibliotheque Abbeville" 30
# The tests install the app with every permission: back to a phone where nobody was asked.
adb shell pm revoke "$VOLT_PKG" android.permission.READ_CALENDAR
adb shell pm clear-permission-flags "$VOLT_PKG" android.permission.READ_CALENDAR user-set user-fixed
flow "calendar allowed, trip to an address in one tap" scenarios/agenda-address.yaml
flow "shortcut on the map, then a place to pick in the search" scenarios/agenda-named.yaml
forget

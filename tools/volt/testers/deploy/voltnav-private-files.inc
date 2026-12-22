# Step 2 of the switch, once every phone in use has been imported (manage.py import-access) and checked: put
# `import /etc/caddy/sites/voltnav-private-files.inc` in place of the `basic_auth` block of /updates/* and of
# voltnav-data.inc. One access per phone instead of a shared one. The app keeps sending the same Basic header, and
# Range requests go through untouched. Going back = putting the basic_auth block back and reloading.
forward_auth voltnav-testers:8091 {
	uri /internal/auth
}

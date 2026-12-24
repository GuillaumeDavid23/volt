# Step 2 of the switch (switch.sh private): imported just before the `basic_auth` of /updates/* and of voltnav-data.inc, which
# becomes `basic_auth @voltshared`. Each request goes through exactly one door: an invited phone, whose login starts with
# "d-" ("ZC" once encoded), or a download ticket of the invitation page, asks the tester service; anything else needs the
# shared password as before, so that no phone in use loses its access. Range requests go through untouched.
# Going back = switch.sh shared.
@voltinvited expression `header({'Authorization': 'Basic ZC*'}) || query({'t': '*'})`
@voltshared expression `!(header({'Authorization': 'Basic ZC*'}) || query({'t': '*'}))`
forward_auth @voltinvited voltnav-testers:8091 {
	uri /internal/auth
}

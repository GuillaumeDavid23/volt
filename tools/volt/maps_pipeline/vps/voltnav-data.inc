# Main Caddy (mana-metric-caddy-1): import INSIDE the existing volt.hexoria.fr { } block, before the site's
# catch-all handle, e.g. `import /etc/caddy/sites/voltnav-data.inc`. The .inc extension keeps it out of an
# `import sites/*.caddy` glob (it is not a site). Nothing else in the block changes.
# Testers: /etc/caddy/sites/voltnav-testers.users, one "user <bcrypt hash>" line each, the same accounts as
# /updates (on the VPS only, never in Git or a log). The files themselves: container voltnav-data.
@voltdata path /meta.json /data_version.json /zones.json /catalog.json /catalog.json.sig /maps/* /packs/*
handle @voltdata {
	basic_auth {
		import /etc/caddy/sites/voltnav-testers.users
	}
	reverse_proxy voltnav-data:80 {
		header_up -Authorization
	}
}

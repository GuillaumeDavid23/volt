# Main Caddy: replaces voltnav-data.inc INSIDE the volt.hexoria.fr { } block when the maps open to everyone
# (option A of 22/12). No basic_auth; limits and integrity are in the voltnav-maps container. Reload, never recreate.
@voltdata path /meta.json /data_version.json /zones.json /catalog.json /catalog.json.sig /maps/* /packs/*
handle @voltdata {
	reverse_proxy voltnav-maps:80 {
		header_up -Authorization
		flush_interval -1
	}
}

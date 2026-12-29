# Main Caddy, INSIDE the volt.hexoria.fr { } block and BEFORE the @voltdata handle that asks for a tester account:
# what everyone may read (27/12, /packs/XV/ on 29/12). The container behind it filters again. Reload, never recreate.
@voltpublic {
	method GET HEAD
	path /maps/261223/* /maps/261226/* /maps/LICENSE.txt /catalog.json /catalog.json.sig /packs/FR/* /packs/XV/*
}
handle @voltpublic {
	reverse_proxy voltnav-maps:80 {
		header_up -Authorization
		flush_interval -1
	}
}

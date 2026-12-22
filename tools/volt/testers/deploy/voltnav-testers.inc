# Import INSIDE the volt.hexoria.fr { } block, before the site's catch-all handle, then `caddy validate` and `caddy reload`
# (never recreate the main Caddy container: it serves every other site).
# Step 1 of the switch: this file alone. The shared password of /updates, /maps and /packs keeps working.
redir /testeurs/admin /testeurs/admin/ 308
handle /testeurs/internal/* {
	respond 404
}
handle_path /testeurs/* {
	request_body {
		max_size 3MB
	}
	reverse_proxy voltnav-testers:8091
}

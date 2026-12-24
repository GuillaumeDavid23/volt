"""The only bridge between the tester programme and the telemetry service, over their private Docker network.

Provisioning creates or erases a telemetry client; it cannot read a record. Reading uses another token, for the
aggregates of the back office. The telemetry service never receives a name: only the random device id made here.
"""

import json
import threading
import time
import urllib.error
import urllib.parse
import urllib.request


class TelemetryLink:
    CACHE_S = 60

    def __init__(self, base, provision_token, reader_token, timeout=10):
        self.base, self.provision, self.reader, self.timeout = (base or "").rstrip("/"), provision_token, reader_token, timeout
        self.cache, self.lock = {}, threading.Lock()

    def _call(self, method, path, token, body=None):
        data = None if body is None else json.dumps(body).encode()
        req = urllib.request.Request(self.base + path, data=data, method=method, headers={
            "Authorization": "Bearer " + token, "Content-Type": "application/json"})
        opener = urllib.request.build_opener(urllib.request.ProxyHandler({}))
        with opener.open(req, timeout=self.timeout) as r:
            return json.loads(r.read())

    def create(self, device):
        """(client id, token) for this device, or None when the telemetry is away: enrolling must still work."""
        if not (self.base and self.provision):
            return None
        try:
            r = self._call("POST", "/v1/clients", self.provision, {"label": device})
            return r["id"], r["token"]
        except (OSError, ValueError, KeyError):
            return None

    def revoke(self, client, erase=False):
        """True once done. The caller keeps the client id and tries again when it is not."""
        return self._done(client, "DELETE", "?erase=1" if erase else "")

    def end_programme(self, client, since):
        """Turns off what was shared for the tests (telemetry store.py, end_programme). True once done."""
        return self._done(client, "POST", "/programme-end", {"since": since})

    def _done(self, client, method, path, body=None):
        if not client:
            return True
        if not (self.base and self.provision):
            return False
        try:
            self._call(method, "/v1/clients/%s%s" % (urllib.parse.quote(client), path), self.provision, body)
            return True
        except urllib.error.HTTPError as e:
            return e.code == 404
        except (OSError, ValueError):
            return False

    def read(self, path):
        """A read-only answer of the telemetry service, kept a minute; None when it is away."""
        if not (self.base and self.reader):
            return None
        with self.lock:
            hit = self.cache.get(path)
            if hit and time.monotonic() - hit[0] < self.CACHE_S:
                return hit[1]
        try:
            value = self._call("GET", path, self.reader)
        except (OSError, ValueError):
            return None
        with self.lock:
            if len(self.cache) > 100:
                self.cache.clear()
            self.cache[path] = (time.monotonic(), value)
        return value

"""The only bridge between the tester programme and the telemetry service, over their private Docker network.

Provisioning creates or erases a telemetry client; it cannot read a record. Reading uses another token, for the
aggregates of the back office. The telemetry service never receives a name: only the random device id made here.
"""

import json
import threading
import time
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

    # A phone gets a new client each time its token is renewed. Everything below therefore names the phone, never a
    # client: the telemetry finds all those it ever had, and only its own answer counts as done.
    def close(self, device, erase=False):
        """Ends every access of this phone, its records too with [erase]. True once the telemetry has confirmed."""
        return self._done(device, "DELETE", "?erase=1" if erase else "")

    def end_programme(self, device, since):
        """Turns off what was shared for the tests (telemetry store.py, end_programme). True once confirmed."""
        return self._done(device, "POST", "/programme-end", {"since": since})

    def _done(self, device, method, path, body=None):
        if not (self.base and self.provision):
            return not device["telemetry_client"]  # no telemetry service here: true only if this phone never had an access
        try:
            return "clients" in self._call(method, "/v1/phones/%s%s" % (urllib.parse.quote(device["id"], safe=""), path), self.provision, body)
        except (OSError, ValueError, TypeError):
            return False

    def clients(self):
        """What the telemetry holds for this service: client, phone, dates, number of records. None when it is away."""
        if not (self.base and self.provision):
            return None
        try:
            return self._call("GET", "/v1/clients", self.provision)["clients"]
        except (OSError, ValueError, KeyError, TypeError):
            return None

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

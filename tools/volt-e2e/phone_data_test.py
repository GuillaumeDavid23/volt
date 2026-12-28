#!/usr/bin/env python3
"""python3 tools/volt-e2e/phone_data_test.py"""

import gzip
import hashlib
import json
import unittest
from pathlib import Path
from tempfile import TemporaryDirectory
from unittest import mock

import phone_data

MAP, PACK = b"a map" * 100, b"a pack" * 100


def countries(version=261226, content=MAP):
    short = hashlib.sha1(content).hexdigest()
    return {"v": version, "id": "Countries", "g": [
        {"id": "France", "g": [{"id": "France_Upper Normandy", "s": len(content), "h": short}]}]}


def manifest(content=PACK):
    return json.dumps({"files": [
        {"id": "places/FR-76", "mwm": ["France_Upper Normandy"], "installed_size": len(content),
         "installed_sha256": hashlib.sha256(content).hexdigest(), "url": "https://x/places-FR-76.sqlite.gz"},
        {"id": "places/FR-01", "mwm": ["France_Ain"], "installed_size": 1, "installed_sha256": "",
         "url": "https://x/1"},
    ]}).encode()


def files(version=261226, a_map=MAP, a_pack=PACK):
    raw = manifest(a_pack)
    catalog = {"packs": [{"url": "https://x/manifest.json", "sha256": hashlib.sha256(raw).hexdigest()}]}
    names = ["France_Upper Normandy"]
    maps = phone_data.listed_maps(countries(version, a_map), names)
    return maps + phone_data.listed_packs(catalog, names, lambda _: raw)


class Server:
    def __init__(self, broken=0):
        self.asked, self.broken = [], broken

    def __call__(self, url):
        self.asked.append(url)
        if self.broken:
            self.broken -= 1
            return b"cut short"
        return gzip.compress(PACK) if url.endswith(".gz") else MAP


class PhoneDataTest(unittest.TestCase):
    def setUp(self):
        tmp = TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.root = Path(tmp.name)
        # The module blake3 is not there when the tests run: any other hash shows the same.
        hashed = mock.patch.object(phone_data, "map_hash", lambda path: hashlib.sha1(path.read_bytes()).hexdigest())
        hashed.start()
        self.addCleanup(hashed.stop)

    def test_only_what_goes_with_the_maps_asked_is_fetched_unpacked_where_the_app_looks(self):
        self.assertEqual((0, 2), phone_data.fetch(self.root, files(), Server()))
        self.assertEqual(MAP, (self.root / "maps/261226/France_Upper Normandy.mwm").read_bytes())
        self.assertEqual(PACK, (self.root / "places/places-FR-76.sqlite").read_bytes())

    def test_a_space_in_a_name_is_written_as_the_server_wants_it(self):
        self.assertEqual("https://volt.hexoria.fr/maps/261226/France_Upper%20Normandy.mwm", files()[0]["url"])

    def test_what_is_whole_is_not_downloaded_again(self):
        phone_data.fetch(self.root, files(), Server())
        server = Server()
        self.assertEqual((2, 0), phone_data.fetch(self.root, files(), server))
        self.assertEqual([], server.asked)

    def test_a_cache_damaged_with_the_right_size_is_downloaded_again(self):
        phone_data.fetch(self.root, files(), Server())
        (self.root / "maps/261226/France_Upper Normandy.mwm").write_bytes(b"x" * len(MAP))
        self.assertEqual((1, 1), phone_data.fetch(self.root, files(), Server()))
        self.assertEqual(MAP, (self.root / "maps/261226/France_Upper Normandy.mwm").read_bytes())

    def test_a_download_cut_short_is_tried_again_then_refused_and_nothing_stays(self):
        self.assertEqual((0, 2), phone_data.fetch(self.root, files(), Server(broken=2)))
        phone_data.fetch(self.root, [], Server())
        with self.assertRaises(phone_data.Damaged):
            phone_data.fetch(self.root, files(), Server(broken=9))
        self.assertEqual([], [p for p in self.root.rglob("*") if p.is_file()])

    def test_a_new_version_changes_the_cache_and_the_old_map_goes(self):
        phone_data.fetch(self.root, files(), Server())
        self.assertNotEqual(phone_data.key(files()), phone_data.key(files(version=270101)))
        phone_data.fetch(self.root, files(version=270101), Server())
        self.assertFalse((self.root / "maps/261226/France_Upper Normandy.mwm").exists())

    def test_the_same_version_with_other_contents_changes_the_cache_too(self):
        self.assertEqual(phone_data.key(files()), phone_data.key(files()[::-1]))
        self.assertNotEqual(phone_data.key(files()), phone_data.key(files(a_map=MAP + b"!")))
        self.assertNotEqual(phone_data.key(files()), phone_data.key(files(a_pack=PACK + b"!")))

    def test_a_manifest_that_is_not_the_one_of_the_catalog_is_refused(self):
        catalog = {"packs": [{"url": "https://x/manifest.json", "sha256": "0" * 64}]}
        with self.assertRaises(phone_data.Damaged):
            phone_data.listed_packs(catalog, ["France_Upper Normandy"], lambda _: manifest())

    def test_a_map_the_app_does_not_know_stops_everything(self):
        with self.assertRaises(SystemExit):
            phone_data.listed_maps(countries(), ["France_Atlantis"])


if __name__ == "__main__":
    unittest.main()

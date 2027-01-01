"""Tests on a small hand-written DATEX II v2 document (not feed data). Run: python3 traffic_relay_test.py"""
import gzip
import json
import os
import tempfile
import unittest

import traffic_relay as tr

NOW = 1_800_000_000


def doc(records, feed=100):
    body = "".join(records)
    return ('<?xml version="1.0"?><soap:Envelope xmlns:soap="http://www.w3.org/2003/05/soap-envelope"><soap:Body>'
            '<d2LogicalModel xmlns:ns2="http://datex2.eu/schema/2/2_0"><ns2:payloadPublication '
            'xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance" xsi:type="ns2:SituationPublication">'
            '<feedType xmlns="http://datex2.eu/schema/2/2_0">%d</feedType>%s</ns2:payloadPublication>'
            '</d2LogicalModel></soap:Body></soap:Envelope>' % (feed, body)).encode()


def rec(rid, version="1", xtype="RoadOrCarriagewayOrLaneManagement", kind="roadClosed", start="2027-01-15T07:00:00Z",
        end="", status="definedByValidityTimeSpec", prob="certain", points=((50.1, 1.8),), note=False):
    pts = "".join('<ns2:pointCoordinates><ns2:latitude>%s</ns2:latitude><ns2:longitude>%s</ns2:longitude>'
                  '</ns2:pointCoordinates>' % p for p in points)
    endt = "<ns2:overallEndTime>%s</ns2:overallEndTime>" % end if end else ""
    internal = ('<ns2:generalPublicComment><ns2:comment><ns2:values><ns2:value>secret</ns2:value></ns2:values>'
                '</ns2:comment><ns2:commentType>internalNote</ns2:commentType></ns2:generalPublicComment>') if note else ""
    return ('<ns2:situation id="s-%s" version="%s"><ns2:overallSeverity>high</ns2:overallSeverity>'
            '<ns2:situationRecord xsi:type="ns2:%s" id="%s" version="%s">'
            '<ns2:situationRecordObservationTime>2027-01-15T06:00:00Z</ns2:situationRecordObservationTime>'
            '<ns2:probabilityOfOccurrence>%s</ns2:probabilityOfOccurrence>'
            '<ns2:source><ns2:sourceIdentification>Direction interdépartementale des routes/DIR Nord</ns2:sourceIdentification></ns2:source>'
            '<ns2:validity><ns2:validityStatus>%s</ns2:validityStatus><ns2:validityTimeSpecification>'
            '<ns2:overallStartTime>%s</ns2:overallStartTime>%s</ns2:validityTimeSpecification></ns2:validity>%s'
            '<ns2:generalPublicComment><ns2:comment><ns2:values><ns2:value>près\tde  Abbeville</ns2:value></ns2:values>'
            '</ns2:comment><ns2:commentType>locationDescriptor</ns2:commentType></ns2:generalPublicComment>'
            '<ns2:groupOfLocations><ns2:tpegDirection>northBound</ns2:tpegDirection>%s'
            '<ns2:linearElement><ns2:roadNumber>A0016</ns2:roadNumber></ns2:linearElement></ns2:groupOfLocations>'
            '<ns2:impact><ns2:numberOfLanesRestricted>1</ns2:numberOfLanesRestricted></ns2:impact>'
            '<ns2:roadOrCarriagewayOrLaneManagementType>%s</ns2:roadOrCarriagewayOrLaneManagementType>'
            '</ns2:situationRecord></ns2:situation>') % (rid, version, xtype, rid, version, prob, status, start, endt,
                                                         internal, pts, kind)


class ParseTest(unittest.TestCase):
    def test_closure_is_normalised(self):
        recs, feed = tr.parse(doc([rec("r1")]), "bf-b", NOW)
        self.assertEqual(feed, 100)
        r = recs["r1"]
        self.assertEqual((r["category"], r["kind"], r["closed"], r["certainty"]), ("lanes", "roadClosed", "1", "certain"))
        self.assertEqual((r["producer"], r["road"], r["direction"], r["lanes_restricted"]), ("DIR Nord", "A0016", "northBound", "1"))
        self.assertEqual(r["points"], "50.10000,1.80000")
        self.assertEqual(r["location"], "près de Abbeville")

    def test_status_planned_suspended_ended(self):
        recs, _ = tr.parse(doc([
            rec("p", start="2027-02-01T00:00:00Z"),
            rec("s", status="suspended"),
            rec("e", start="2026-01-01T00:00:00Z", end="2026-01-02T00:00:00Z"),
        ]), "bf-b", NOW)
        self.assertEqual(recs["p"]["status"], "planned")
        self.assertEqual(recs["s"]["status"], "suspended")
        self.assertNotIn("e", recs)  # ended: never published

    def test_record_without_coordinates_is_dropped(self):
        recs, _ = tr.parse(doc([rec("x", points=())]), "bf-b", NOW)
        self.assertEqual(recs, {})

    def test_internal_note_never_published(self):
        recs, _ = tr.parse(doc([rec("n", note=True)]), "bf-b", NOW)
        self.assertNotIn("secret", json.dumps(recs))

    def test_linear_keeps_both_ends_once(self):
        recs, _ = tr.parse(doc([rec("l", points=((50.1, 1.8), (50.2, 1.9), (50.1, 1.8)))]), "bf-b", NOW)
        self.assertEqual(recs["l"]["points"], "50.10000,1.80000|50.20000,1.90000")


    def test_linear_points_go_from_then_to(self):
        loc = ('<ns2:tpegLinearLocation><ns2:to><ns2:pointCoordinates><ns2:latitude>50.2</ns2:latitude>'
               '<ns2:longitude>1.9</ns2:longitude></ns2:pointCoordinates></ns2:to><ns2:from><ns2:pointCoordinates>'
               '<ns2:latitude>50.1</ns2:latitude><ns2:longitude>1.8</ns2:longitude></ns2:pointCoordinates></ns2:from>'
               '</ns2:tpegLinearLocation>')
        recs, _ = tr.parse(doc([rec("l", points=()).replace("<ns2:linearElement>", loc + "<ns2:linearElement>")]),
                           "bf-b", NOW)
        self.assertEqual(recs["l"]["points"], "50.10000,1.80000|50.20000,1.90000")

class MergeTest(unittest.TestCase):
    def test_highest_version_then_restricted_feed_wins(self):
        a = tr.parse(doc([rec("r", version="2")]), "dir-open", NOW)[0]
        b = tr.parse(doc([rec("r", version="2", kind="laneClosures")]), "bf-b", NOW)[0]
        c = tr.parse(doc([rec("q", version="5")]), "dir-open", NOW)[0]
        d = tr.parse(doc([rec("q", version="4")]), "bf-b", NOW)[0]
        merged = {r["id"]: r for r in tr.merge({"dir-open": {**a, **c}, "bf-b": {**b, **d}})}
        self.assertEqual(merged["r"]["source"], "bf-b")
        self.assertEqual(merged["q"]["version"], "5")


class WriteTest(unittest.TestCase):
    def test_index_names_a_complete_file_and_old_files_go(self):
        with tempfile.TemporaryDirectory() as out:
            recs, _ = tr.parse(doc([rec("r1")]), "bf-b", NOW)
            for i in range(5):
                idx = tr.write(out, tr.merge({"bf-b": recs}), [], NOW + i)
            files = sorted(f for f in os.listdir(out) if f.endswith(".tsv.gz"))
            self.assertEqual(len(files), tr.KEEP_FILES)
            self.assertEqual(idx["file"], files[-1])
            with open(os.path.join(out, idx["file"]), "rb") as f:
                data = f.read()
            import hashlib
            self.assertEqual(hashlib.sha256(data).hexdigest(), idx["sha256"])
            lines = gzip.decompress(data).decode().splitlines()
            self.assertTrue(lines[0].startswith("#volt-traffic-1\t"))
            self.assertEqual(lines[1].split("\t"), tr.COLUMNS)
            self.assertEqual(len(lines), 3)
            self.assertEqual(idx["valid_until_s"], NOW + 4 + tr.VALID_FOR_S)


class CheckTest(unittest.TestCase):
    def test_check_levels(self):
        with tempfile.TemporaryDirectory() as out:
            self.assertEqual(tr.check(out, NOW)[0], 2)
            recs, _ = tr.parse(doc([rec("r1")]), "bf-b", NOW)
            tr.write(out, tr.merge({"bf-b": recs}), [{"id": "bf-b", "ok": True, "last_success_s": NOW}], NOW)
            self.assertEqual(tr.check(out, NOW + 10)[0], 0)
            tr.write(out, tr.merge({"bf-b": recs}), [{"id": "bf-b", "ok": False, "last_success_s": NOW}], NOW + 60)
            self.assertEqual(tr.check(out, NOW + 70)[0], 1)
            self.assertEqual(tr.check(out, NOW + 60 + tr.VALID_FOR_S + 1)[0], 2)


class FakeFetch:
    def __init__(self, files):
        self.files = files
        self.calls = []

    def get(self, url, auth, etag=None):
        self.calls.append(url)
        name = url.rsplit("/", 1)[-1]
        if name not in self.files:
            return 404, None, etag
        if name == "content.xml" and etag == "E1":
            return 304, None, etag
        return 200, self.files[name], "E1" if name == "content.xml" else None


class CycleTest(unittest.TestCase):
    def test_snapshot_then_increments_then_snapshot_drops_vanished(self):
        files = {"content.xml": doc([rec("a"), rec("b")], feed=10), "index.txt": b"12", "11.xml": doc([rec("c")])}
        feed = tr.Feed("bf-b", "https://x", False)
        fetch = FakeFetch(files)
        with tempfile.TemporaryDirectory() as out:
            last = tr.cycle([feed], fetch, out, NOW, 0)
            self.assertEqual(set(feed.records), {"a", "b"})
            tr.cycle([feed], fetch, out, NOW + 60, last)
            self.assertEqual(set(feed.records), {"a", "b", "c"})
            self.assertEqual(feed.next_increment, 12)
            files["content.xml"] = doc([rec("a")], feed=20)
            feed.etag = None
            tr.cycle([feed], fetch, out, NOW + 400, last)
            self.assertEqual(set(feed.records), {"a"})
            with open(os.path.join(out, "traffic-FR.json")) as f:
                self.assertEqual(json.load(f)["events"], 1)

    def test_broken_feed_keeps_events_only_while_valid(self):
        feed = tr.Feed("bf-c", "https://x", False)
        fetch = FakeFetch({"content.xml": doc([rec("a")])})
        with tempfile.TemporaryDirectory() as out:
            tr.cycle([feed], fetch, out, NOW, 0)
            fetch.files = {}
            tr.cycle([feed], fetch, out, NOW + tr.SNAPSHOT_S, NOW)
            self.assertFalse(feed.ok)
            self.assertEqual(set(feed.records), {"a"})
            tr.cycle([feed], fetch, out, NOW + tr.VALID_FOR_S + 1, NOW)
            self.assertEqual(feed.records, {})


if __name__ == "__main__":
    unittest.main()

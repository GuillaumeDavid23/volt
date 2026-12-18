#!/usr/bin/env python3
"""VoltNav map production pipeline.

Runs the Organic Maps generator (tools/python/maps_generator) zone by zone, so that a France build
fits a small machine, resumes after an interruption, validates the result and publishes it
atomically while keeping the last good release. Standard library only.

Commands (see README.md):
  plan       split the regions into zones that fit the memory budget
  fetch      download or update the OSM extract (o5m)
  generate   build all zones, one zone, or a list of regions (resumable)
  validate   check a staged release before publication
  publish    copy a validated release to its target and switch "current" atomically
  run        fetch + generate + validate + publish, for cron/systemd
  status     print the status file
"""

import argparse
import datetime as dt
import fcntl
import hashlib
import json
import math
import os
import shutil
import subprocess
import sys
import time

HERE = os.path.dirname(os.path.abspath(__file__))
DEFAULT_CONFIG = os.path.join(HERE, "voltmaps.example.json")

# Sections every published regional mwm must contain. Altitudes are required because the energy
# model reads them; cross_mwm because a region without transitions breaks routing across borders.
REQUIRED_SECTIONS = [
    "header", "features", "geom0", "trg0", "idx", "sdx", "addr", "centers", "routing",
    "cross_mwm", "altitudes", "maxspeeds", "restrictions", "roadaccess", "city_roads",
]


# ----------------------------------------------------------------------------------------- utils
def now_iso():
    return dt.datetime.now(dt.timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ")


def load_config(path):
    with open(path) as f:
        cfg = json.load(f)
    work = cfg["work_dir"]
    cfg.setdefault("osm_dir", os.path.join(work, "osm"))
    cfg.setdefault("zones_dir", os.path.join(work, "zones"))
    cfg.setdefault("builds_dir", os.path.join(work, "builds"))
    cfg.setdefault("staging_dir", os.path.join(work, "staging"))
    cfg.setdefault("state_dir", os.path.join(work, "state"))
    cfg.setdefault("buffer_deg", 0.25)
    cfg.setdefault("keep_releases", 3)
    cfg.setdefault("max_size_change", 0.15)
    return cfg


class Status:
    """Status file read by the dashboard: one JSON document rewritten atomically."""

    def __init__(self, path):
        self.path = path
        self.data = {}
        if os.path.exists(path):
            try:
                with open(path) as f:
                    self.data = json.load(f)
            except ValueError:
                self.data = {}

    def update(self, **kw):
        self.data.update(kw)
        self.data["updated"] = now_iso()
        tmp = self.path + ".tmp"
        os.makedirs(os.path.dirname(self.path), exist_ok=True)
        with open(tmp, "w") as f:
            json.dump(self.data, f, ensure_ascii=False, indent=1)
        os.replace(tmp, self.path)

    def event(self, kind, **kw):
        line = dict(time=now_iso(), event=kind, **kw)
        with open(os.path.join(os.path.dirname(self.path), "events.jsonl"), "a") as f:
            f.write(json.dumps(line, ensure_ascii=False) + "\n")
        print(json.dumps(line, ensure_ascii=False), flush=True)


class Lock:
    """Only one pipeline at a time per work dir (cron overlap, manual run)."""

    def __init__(self, path):
        os.makedirs(os.path.dirname(path), exist_ok=True)
        self.f = open(path, "w")

    def __enter__(self):
        try:
            fcntl.flock(self.f, fcntl.LOCK_EX | fcntl.LOCK_NB)
        except BlockingIOError:
            sys.exit("another voltmaps run holds the lock")
        return self

    def __exit__(self, *a):
        fcntl.flock(self.f, fcntl.LOCK_UN)


def run(cmd, log=None, env=None, nice=True, cwd=None):
    """Runs cmd under /usr/bin/time; returns (rc, seconds, max_rss_kb)."""
    prefix = []
    if nice:
        prefix = ["nice", "-n", "15"] + (["ionice", "-c", "3"] if shutil.which("ionice") else [])
    timefile = (log or "/tmp/voltmaps") + ".time"
    full = prefix + ["/usr/bin/time", "-f", "%e %M", "-o", timefile] + cmd
    start = time.time()
    with open(log, "a") if log else open(os.devnull, "w") as out:
        rc = subprocess.call(full, stdout=out, stderr=subprocess.STDOUT, env=env, cwd=cwd)
    seconds, rss = time.time() - start, 0
    try:
        with open(timefile) as f:
            parts = f.read().split()
            seconds, rss = float(parts[-2]), int(parts[-1])
    except (OSError, ValueError, IndexError):
        pass
    return rc, seconds, rss


def sha1(path):
    h = hashlib.sha1()
    with open(path, "rb") as f:
        for chunk in iter(lambda: f.read(1 << 20), b""):
            h.update(chunk)
    return h.hexdigest()


# ------------------------------------------------------------------------------------ mwm parsing
def read_varuint(b, i):
    shift = value = 0
    while True:
        byte = b[i]
        i += 1
        value |= (byte & 0x7F) << shift
        if byte < 0x80:
            return value, i
        shift += 7


def mwm_sections(path):
    """Returns {tag: size} from the FilesContainer table at the end of an mwm."""
    with open(path, "rb") as f:
        head = f.read(8)
        table_offset = int.from_bytes(head, "little")
        f.seek(table_offset)
        b = f.read()
    count, i = read_varuint(b, 0)
    sections = {}
    for _ in range(count):
        n, i = read_varuint(b, i)
        tag = b[i:i + n].decode()
        i += n
        _, i = read_varuint(b, i)  # offset
        size, i = read_varuint(b, i)
        sections[tag] = size
    return sections


# ------------------------------------------------------------------------------------------ zones
def read_poly_bbox(path):
    xs, ys = [], []
    with open(path) as f:
        for line in f:
            p = line.split()
            if len(p) == 2:
                try:
                    x, y = float(p[0]), float(p[1])
                except ValueError:
                    continue
                xs.append(x)
                ys.append(y)
    return min(xs), min(ys), max(xs), max(ys), sum(ys) / len(ys), sum(xs) / len(xs)


def plan_zones(regions, weights, max_weight):
    """Greedy split: latitude bands, then longitude inside each band, so zones stay compact.

    regions: {name: (minx, miny, maxx, maxy, cy, cx)}; weights: {name: weight}.
    Returns a list of lists of region names, each list weighing at most max_weight unless one
    region alone exceeds it.
    """
    total = sum(weights[r] for r in regions)
    nzones = max(1, math.ceil(total / max_weight))
    nbands = max(1, round(math.sqrt(nzones)))
    by_lat = sorted(regions, key=lambda r: -regions[r][4])
    bands, acc, band = [], 0.0, []
    for r in by_lat:
        band.append(r)
        acc += weights[r]
        if acc >= total / nbands and len(bands) < nbands - 1:
            bands.append(band)
            band, acc = [], 0.0
    if band:
        bands.append(band)
    zones = []
    for band in bands:
        band.sort(key=lambda r: regions[r][5])
        zone, acc = [], 0.0
        for r in band:
            if zone and acc + weights[r] > max_weight:
                zones.append(zone)
                zone, acc = [], 0.0
            zone.append(r)
            acc += weights[r]
        if zone:
            zones.append(zone)
    return zones


def zone_bbox(regions, names, buffer_deg):
    return (min(regions[n][0] for n in names) - buffer_deg, min(regions[n][1] for n in names) - buffer_deg,
            max(regions[n][2] for n in names) + buffer_deg, max(regions[n][3] for n in names) + buffer_deg)


def cmd_plan(cfg, args):
    borders = os.path.join(cfg["omim_path"], "data", "borders")
    names = [l.strip() for l in open(cfg["regions_file"]) if l.strip() and not l.startswith("#")]
    regions = {n: read_poly_bbox(os.path.join(borders, n + ".poly")) for n in names}
    # Weight = size of the region in the last release when known, else its bounding box area.
    weights = {}
    last = os.path.join(cfg["publish_dir"], "current") if cfg.get("publish_dir") else ""
    for n in names:
        mwm = os.path.join(last, n + ".mwm")
        if last and os.path.exists(mwm):
            weights[n] = os.path.getsize(mwm) / 1e6
        else:
            b = regions[n]
            weights[n] = (b[2] - b[0]) * (b[3] - b[1]) * 60.0
    zones = plan_zones(regions, weights, cfg["zone_max_weight"])
    out = []
    for i, z in enumerate(zones, 1):
        out.append({"id": i, "regions": z, "bbox": zone_bbox(regions, z, cfg["buffer_deg"]),
                    "weight": round(sum(weights[n] for n in z))})
    os.makedirs(cfg["state_dir"], exist_ok=True)
    with open(os.path.join(cfg["state_dir"], "zones.json"), "w") as f:
        json.dump(out, f, indent=1)
    for z in out:
        print(z["id"], len(z["regions"]), z["weight"], ",".join(r.split("_")[-1] for r in z["regions"]))
    return 0


def load_zones(cfg):
    with open(os.path.join(cfg["state_dir"], "zones.json")) as f:
        return json.load(f)


# ------------------------------------------------------------------------------------------ fetch
def cmd_fetch(cfg, args, status):
    os.makedirs(cfg["osm_dir"], exist_ok=True)
    o5m = os.path.join(cfg["osm_dir"], "source.o5m")
    if os.path.exists(o5m) and cfg.get("update_with_osmupdate", True) and not args.full:
        # Incremental: apply the replication diffs since the file's timestamp (minutes, hours, days).
        tmp = o5m + ".new"
        cmd = [os.path.join(cfg["osmctools"], "osmupdate"), o5m, tmp, "--day", "--hour",
               "-B=" + cfg["source_poly"], "--keep-tempfiles", "--tempfiles=" + os.path.join(cfg["osm_dir"], "osmupdate")]
        if cfg.get("osmupdate_base_url"):
            # Regional diffs (Geofabrik) are ~100x smaller than planet diffs.
            cmd.append("--base-url=" + cfg["osmupdate_base_url"])
        rc, sec, rss = run(cmd, os.path.join(cfg["state_dir"], "fetch.log"))
        status.event("fetch_update", rc=rc, seconds=round(sec), rss_kb=rss)
        if rc == 0:
            os.replace(tmp, o5m)
            return 0
        if rc == 21:  # osmupdate: already up to date
            return 0
        status.event("fetch_update_failed_fallback_full")
    pbf = os.path.join(cfg["osm_dir"], "source.osm.pbf")
    rc, sec, _ = run(["curl", "-sSfL", "--retry", "5", "-C", "-", "-o", pbf, cfg["source_pbf_url"]],
                     os.path.join(cfg["state_dir"], "fetch.log"), nice=False)
    if rc != 0:
        status.event("fetch_failed", rc=rc)
        return rc
    if cfg.get("source_md5_url"):
        md5 = subprocess.run(["curl", "-sSfL", cfg["source_md5_url"]], capture_output=True, text=True).stdout.split()[0]
        h = hashlib.md5()
        with open(pbf, "rb") as f:
            for chunk in iter(lambda: f.read(1 << 20), b""):
                h.update(chunk)
        if h.hexdigest() != md5:
            status.event("fetch_bad_md5")
            os.remove(pbf)
            return 2
    rc, sec2, rss = run([os.path.join(cfg["osmctools"], "osmconvert"), pbf, "-o=" + o5m + ".new"],
                        os.path.join(cfg["state_dir"], "fetch.log"))
    if rc == 0:
        os.replace(o5m + ".new", o5m)
        os.remove(pbf)
    status.event("fetch_full", rc=rc, download_s=round(sec), convert_s=round(sec2), rss_kb=rss)
    return rc


# --------------------------------------------------------------------------------------- generate
INI_TEMPLATE = """[Developer]
OMIM_PATH: {omim}
BUILD_PATH: {build}
[Main]
DEBUG: 0
MAIN_OUT_PATH: {out}
[Generator tool]
USER_RESOURCE_PATH: {omim}/data
THREADS_COUNT_FEATURES_STAGE: {threads}
[Osm tools]
OSM_TOOLS_PATH: {osmctools}
OSM_TOOLS_SRC_PATH: {omim}/tools/osmctools
[Logging]
LOG_FILE_PATH: {out}/generation.log
[External]
PLANET_URL: file://{planet}
PLANET_MD5_URL: file://{planet}.md5
PLANET_COASTS_URL: file://{coasts}/
NEED_BUILD_WORLD_ROADS: false
SRTM_PATH: {srtm}
[Stages]
NEED_PLANET_UPDATE: 0
DATA_ARCHIVE_DIR: ${{Generator tool:USER_RESOURCE_PATH}}
DIFF_VERSION_DEPTH: 2
[Common]
THREADS_COUNT: {threads}
[Stats]
STATS_TYPES_CONFIG: {omim}/tools/python/maps_generator/var/etc/stats_types_config.txt
"""


def adaptive_workers(cfg):
    """Regions built at the same time: bounded by CPUs and by memory (measured RSS per region)."""
    cpus = cfg.get("cpus") or os.cpu_count() or 1
    mem_gb = cfg.get("memory_gb")
    if not mem_gb:
        with open("/proc/meminfo") as f:
            mem_gb = int(f.readline().split()[1]) / 1048576
    per_region = cfg.get("memory_per_region_gb", 1.0)
    return max(1, min(cpus, int(mem_gb // per_region)))


def cmd_generate(cfg, args, status):
    zones = load_zones(cfg)
    if args.regions:
        wanted = set(args.regions.split(","))
        selected = []
        for z in zones:
            rs = [r for r in z["regions"] if r in wanted]
            if rs:
                selected.append(dict(z, regions=rs))
    elif args.zone:
        selected = [z for z in zones if z["id"] in [int(x) for x in args.zone.split(",")]]
    else:
        selected = zones
    version = args.version or dt.date.today().strftime("%y%m%d")
    stage_dir = os.path.join(cfg["staging_dir"], version)
    os.makedirs(stage_dir, exist_ok=True)
    o5m = os.path.join(cfg["osm_dir"], "source.o5m")
    workers = adaptive_workers(cfg)
    leaps_threads = max(1, (cfg.get("cpus") or os.cpu_count() or 1) // workers)
    status.update(state="generating", version=version, zones_total=len(selected), workers=workers)
    measures = []
    for n, z in enumerate(selected, 1):
        done_marker = os.path.join(cfg["state_dir"], f"zone{z['id']}-{version}.done")
        if os.path.exists(done_marker) and not args.regions:
            status.event("zone_skip_done", zone=z["id"])
            continue
        status.update(zone=z["id"], zone_index=n, zone_regions=z["regions"], zone_started=now_iso())
        zdir = os.path.join(cfg["zones_dir"], f"zone{z['id']}")
        os.makedirs(zdir, exist_ok=True)
        zo5m = os.path.join(zdir, "zone.o5m")
        bbox = ",".join("%.3f" % v for v in z["bbox"])
        stamp = os.path.join(zdir, "zone.src")
        src_id = f"{os.path.getmtime(o5m)}:{os.path.getsize(o5m)}:{bbox}"
        # Reuse the zone extract when neither the source nor the bbox changed.
        if not (os.path.exists(zo5m) and os.path.exists(stamp) and open(stamp).read() == src_id):
            rc, sec, rss = run([os.path.join(cfg["osmctools"], "osmconvert"), o5m, "-b=" + bbox, "--complete-ways",
                                "--complete-multipolygons", "--out-o5m", "-o=" + zo5m],
                               os.path.join(zdir, "extract.log"))
            measures.append(dict(zone=z["id"], step="extract", seconds=round(sec), rss_kb=rss, rc=rc))
            if rc != 0:
                status.event("zone_extract_failed", zone=z["id"], rc=rc)
                return rc
            with open(stamp, "w") as f:
                f.write(src_id)
        out = os.path.join(cfg["builds_dir"], f"zone{z['id']}")
        os.makedirs(out, exist_ok=True)
        ini = os.path.join(cfg["omim_path"], "tools/python/maps_generator/var/etc/map_generator.ini")
        with open(ini, "w") as f:
            f.write(INI_TEMPLATE.format(omim=cfg["omim_path"], build=cfg["build_path"], out=out,
                                        threads=workers, osmctools=cfg["osmctools"], planet=zo5m,
                                        coasts=cfg["coasts_dir"], srtm=cfg["srtm_dir"]))
        env = dict(os.environ, VOLT_LEAPS_THREADS=str(leaps_threads))
        cmd = [sys.executable, "-m", "maps_generator", "--countries=" + ",".join(z["regions"]),
               "--without_countries=World*"]
        # Resume the zone's unfinished build (maps_generator keeps per-region, per-stage status files).
        builds = sorted(d for d in os.listdir(out) if d.startswith("20") and not d.endswith(".finished"))
        if builds and not os.path.exists(os.path.join(out, builds[-1] + ".finished")):
            cmd.append("--continue=" + builds[-1])
        rc, sec, rss = run(cmd, os.path.join(zdir, "generate.log"), env=env,
                           cwd=os.path.join(cfg["omim_path"], "tools", "python"))
        measures.append(dict(zone=z["id"], step="generate", seconds=round(sec), rss_kb=rss, rc=rc))
        status.event("zone_generated", zone=z["id"], rc=rc, seconds=round(sec), rss_kb=rss)
        if rc != 0:
            status.update(state="failed", failed_zone=z["id"])
            return rc
        build = os.path.join(out, sorted(d for d in os.listdir(out) if d.startswith("20") and not d.endswith(".finished"))[-1])
        open(build + ".finished", "w").close()
        mwm_dir = [d for d in os.listdir(build) if d.isdigit()][0]
        for r in z["regions"]:
            shutil.copy2(os.path.join(build, mwm_dir, r + ".mwm"), stage_dir)
        open(done_marker, "w").close()
        if not cfg.get("keep_intermediate", True):
            shutil.rmtree(os.path.join(build, "intermediate_data"), ignore_errors=True)
    with open(os.path.join(cfg["state_dir"], f"measures-{version}.jsonl"), "a") as f:
        for m in measures:
            f.write(json.dumps(m) + "\n")
    write_countries_txt(cfg, stage_dir, version)
    status.update(state="generated")
    return 0


def write_countries_txt(cfg, stage_dir, version):
    sys.path.insert(0, os.path.join(cfg["omim_path"], "tools", "python"))
    from post_generation.hierarchy_to_countries import hierarchy_to_countries  # noqa: E402

    data = os.path.join(cfg["omim_path"], "data")
    countries = hierarchy_to_countries(os.path.join(data, "old_vs_new.csv"), os.path.join(data, "borders_vs_osm.csv"),
                                       os.path.join(data, "countries_synonyms.csv"),
                                       os.path.join(data, "hierarchy.txt"), stage_dir, int(version))
    with open(os.path.join(stage_dir, "countries.txt"), "w") as f:
        json.dump(countries, f, ensure_ascii=False, indent=1)


# --------------------------------------------------------------------------------------- validate
def validate_release(stage_dir, previous_dir, regions, max_change, min_cross_mwm=20000, cross_mwm_exempt=()):
    """Returns a list of problems; empty list = publishable."""
    problems = []
    for r in regions:
        path = os.path.join(stage_dir, r + ".mwm")
        if not os.path.exists(path):
            problems.append(f"{r}: missing")
            continue
        try:
            sec = mwm_sections(path)
        except Exception as e:  # noqa: BLE001 — any parse error is a broken file
            problems.append(f"{r}: unreadable ({e})")
            continue
        for tag in REQUIRED_SECTIONS:
            if not sec.get(tag):
                problems.append(f"{r}: section {tag} missing or empty")
        # A region cut at its own border has almost no transitions (see the Somme measurement).
        if r not in cross_mwm_exempt and sec.get("cross_mwm", 0) < min_cross_mwm:
            problems.append(f"{r}: cross_mwm only {sec.get('cross_mwm', 0)} bytes")
        prev = os.path.join(previous_dir, r + ".mwm") if previous_dir else ""
        if prev and os.path.exists(prev):
            a, b = os.path.getsize(prev), os.path.getsize(path)
            if abs(b - a) > max_change * a:
                problems.append(f"{r}: size {b} vs {a} in the last release")
    if not os.path.exists(os.path.join(stage_dir, "countries.txt")):
        problems.append("countries.txt missing")
    return problems


def run_benches(cfg, stage_dir):
    """Optional smoke benches (routing + search) on the staged release; returns problems."""
    problems = []
    bench = cfg.get("benches") or {}
    if bench.get("routing_scenarios") and os.path.exists(os.path.join(cfg["build_path"], "volt_routing_bench")):
        out = os.path.join(stage_dir, "..", "bench_routing.jsonl")
        data_root = os.path.dirname(stage_dir)
        with open(out, "w") as f:
            rc = subprocess.call([os.path.join(cfg["build_path"], "volt_routing_bench"), "--data_path=" + data_root,
                                  "--resources_path=" + cfg["bench_resources"],
                                  "--scenarios=" + bench["routing_scenarios"], "--launches=1", "--profile=fast",
                                  "--label=candidate"], stdout=f, stderr=subprocess.DEVNULL)
        ok = sum(1 for l in open(out) if '"NoError"' in l)
        total = sum(1 for l in open(bench["routing_scenarios"]) if l.strip() and not l.startswith("#"))
        if rc != 0 or ok < bench.get("routing_min_ok", 0.95) * total:
            problems.append(f"routing bench: {ok}/{total} routes, rc={rc}")
    return problems


def cmd_validate(cfg, args, status):
    version = args.version
    stage_dir = os.path.join(cfg["staging_dir"], version)
    regions = [f[:-4] for f in os.listdir(stage_dir) if f.endswith(".mwm")]
    prev = os.path.join(cfg["publish_dir"], "current") if cfg.get("publish_dir") else ""
    problems = validate_release(stage_dir, prev, regions, cfg["max_size_change"],
                                cfg.get("min_cross_mwm_bytes", 20000), cfg.get("cross_mwm_exempt", []))
    problems += run_benches(cfg, stage_dir)
    with open(os.path.join(stage_dir, "..", f"validation-{version}.json"), "w") as f:
        json.dump({"version": version, "problems": problems, "regions": len(regions)}, f, indent=1)
    status.update(state="validated" if not problems else "validation_failed", problems=problems[:50])
    status.event("validate", version=version, problems=len(problems))
    return 0 if not problems else 3


# ---------------------------------------------------------------------------------------- publish
def publish_local(stage_dir, publish_dir, version, keep):
    """releases/<version> then an atomic switch of the "current" symlink; old releases pruned."""
    releases = os.path.join(publish_dir, "releases")
    target = os.path.join(releases, version)
    os.makedirs(releases, exist_ok=True)
    tmp = target + ".partial"
    shutil.rmtree(tmp, ignore_errors=True)
    shutil.copytree(stage_dir, tmp)
    manifest = {f: {"size": os.path.getsize(os.path.join(tmp, f)), "sha1": sha1(os.path.join(tmp, f))}
                for f in sorted(os.listdir(tmp))}
    with open(os.path.join(tmp, "manifest.json"), "w") as f:
        json.dump({"version": version, "files": manifest}, f, indent=1)
    shutil.rmtree(target, ignore_errors=True)
    os.rename(tmp, target)
    link_tmp = os.path.join(publish_dir, ".current.tmp")
    if os.path.lexists(link_tmp):
        os.remove(link_tmp)
    os.symlink(os.path.join("releases", version), link_tmp)
    os.replace(link_tmp, os.path.join(publish_dir, "current"))
    kept = sorted(d for d in os.listdir(releases) if not d.endswith(".partial"))
    for old in kept[:-keep]:
        shutil.rmtree(os.path.join(releases, old), ignore_errors=True)
    return target


def cmd_publish(cfg, args, status):
    version = args.version
    stage_dir = os.path.join(cfg["staging_dir"], version)
    report = os.path.join(stage_dir, "..", f"validation-{version}.json")
    if not os.path.exists(report) or json.load(open(report))["problems"]:
        status.event("publish_refused", version=version)
        return 4
    remote = cfg.get("publish_remote")
    if remote:
        # Publication on the VPS: rsync to releases/<version>.partial, then a remote atomic switch.
        dest = f"{remote['host']}:{remote['dir']}/releases/{version}.partial/"
        rc = subprocess.call(["rsync", "-a", "--partial", "--bwlimit=" + str(remote.get("bwlimit_kbps", 0)),
                              stage_dir + "/", dest])
        if rc == 0:
            script = (f"set -e; cd {remote['dir']}; rm -rf releases/{version}; "
                      f"mv releases/{version}.partial releases/{version}; "
                      f"ln -sfn releases/{version} .current.tmp; mv -T .current.tmp current; "
                      f"ls -1 releases | grep -v partial | sort | head -n -{cfg['keep_releases']} | "
                      f"sed 's#^#releases/#' | xargs -r rm -rf")
            rc = subprocess.call(["ssh", remote["host"], script])
    else:
        publish_local(stage_dir, cfg["publish_dir"], version, cfg["keep_releases"])
        rc = 0
    status.update(state="published" if rc == 0 else "publish_failed", published=version if rc == 0 else None)
    status.event("publish", version=version, rc=rc)
    return rc


# -------------------------------------------------------------------------------------------- run
def cmd_run(cfg, args, status):
    status.update(state="started", started=now_iso())
    for step in (cmd_fetch, cmd_generate, cmd_validate, cmd_publish):
        rc = step(cfg, args, status)
        if rc != 0:
            status.event("run_stopped", step=step.__name__, rc=rc)
            return rc
    return 0


def main(argv=None):
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--config", default=os.environ.get("VOLTMAPS_CONFIG", DEFAULT_CONFIG))
    ap.add_argument("command", choices=["plan", "fetch", "generate", "validate", "publish", "run", "status"])
    ap.add_argument("--zone", help="zone ids, comma separated")
    ap.add_argument("--regions", help="region names, comma separated (targeted build)")
    ap.add_argument("--version", help="release version YYMMDD (default: today)")
    ap.add_argument("--full", action="store_true", help="fetch: download the whole extract again")
    args = ap.parse_args(argv)
    cfg = load_config(args.config)
    if not args.version:
        args.version = dt.date.today().strftime("%y%m%d")
    status = Status(os.path.join(cfg["state_dir"], "status.json"))
    if args.command == "status":
        print(json.dumps(status.data, ensure_ascii=False, indent=1))
        return 0
    if args.command == "plan":
        return cmd_plan(cfg, args)
    with Lock(os.path.join(cfg["state_dir"], "voltmaps.lock")):
        return {"fetch": cmd_fetch, "generate": cmd_generate, "validate": cmd_validate,
                "publish": cmd_publish, "run": cmd_run}[args.command](cfg, args, status)


if __name__ == "__main__":
    sys.exit(main())

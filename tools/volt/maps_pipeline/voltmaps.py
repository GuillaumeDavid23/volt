#!/usr/bin/env python3
"""VoltNav map production pipeline.

Runs the Organic Maps generator (tools/python/maps_generator) zone by zone, so that a France build
fits a small machine, resumes after an interruption, validates the result and publishes it
atomically while keeping the last good release. Standard library only.

Commands (see README.md):
  plan       split the regions into zones that fit the memory budget
  fetch      download or update the OSM extract (o5m)
  generate   build all zones, one zone, or a list of regions (resumable)
  sections   rebuild volt_tags and feature_to_osm on the staged maps of a version (builder fix, no new generation)
  validate   check a staged release before publication
  manifest   write manifest.json of a validated version, to be signed outside the container
  publish    check (or make) the signature, upload, let the VPS verify and switch "current" atomically
  rollback   serve the previous valid release again
  resources  print the CPUs/memory the pipeline will use (container limits included)
  run        fetch + generate + validate + publish, for cron/systemd; resumes an interrupted release
  due        exit 0 if a monthly release is due (scheduler catch-up)
  status     print the status file
"""

import argparse
import datetime as dt
import fcntl
import hashlib
import json
import math
import os
import re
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
# Added by volt_sections after the generation (decided 26/12); check_release.py --expect asks for them too.
VOLT_SECTIONS = ["volt_tags", "feature_to_osm"]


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
    # Resources of the image (Dockerfile copies data/ there): packed_polygons.bin, classificator, etc.
    cfg.setdefault("bench_resources", "/opt/omim/data/")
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


def region_names(cfg):
    return [l.strip() for l in open(cfg["regions_file"]) if l.strip() and not l.startswith("#")]


def plan_missing(cfg, zones):
    """Regions added to the regions file after the plan: extra zones appended with new ids, so the
    zones already generated (and their done markers) keep their numbers."""
    planned = {r for z in zones for r in z["regions"]}
    missing = [n for n in region_names(cfg) if n not in planned]
    if not missing:
        return zones, []
    borders = os.path.join(cfg["omim_path"], "data", "borders")
    regions = {n: read_poly_bbox(os.path.join(borders, n + ".poly")) for n in missing}
    weights = {n: (b[2] - b[0]) * (b[3] - b[1]) * 60.0 for n, b in regions.items()}
    next_id = max((z["id"] for z in zones), default=0) + 1
    added = []
    for i, z in enumerate(plan_zones(regions, weights, cfg["zone_max_weight"])):
        added.append({"id": next_id + i, "regions": z, "bbox": zone_bbox(regions, z, cfg["buffer_deg"]),
                      "weight": round(sum(weights[n] for n in z))})
    zones = zones + added
    with open(os.path.join(cfg["state_dir"], "zones.json"), "w") as f:
        json.dump(zones, f, indent=1)
    return zones, added


def cmd_plan(cfg, args):
    borders = os.path.join(cfg["omim_path"], "data", "borders")
    names = region_names(cfg)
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
    rc, sec2, rss = run([os.path.join(cfg["osmctools"], "osmconvert"), pbf, "--out-o5m", "-o=" + o5m + ".new",
                         "-t=" + os.path.join(cfg["osm_dir"], "osmconvert_tmp")],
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


def cgroup_limits():
    """(cpus, memory_gb) allowed by the container (docker --cpus/--memory), None when unlimited."""
    cpus = mem = None
    try:  # cgroup v2
        quota, period = open("/sys/fs/cgroup/cpu.max").read().split()
        if quota != "max":
            cpus = int(quota) / int(period)
    except (OSError, ValueError):
        try:  # cgroup v1
            quota = int(open("/sys/fs/cgroup/cpu/cpu.cfs_quota_us").read())
            period = int(open("/sys/fs/cgroup/cpu/cpu.cfs_period_us").read())
            if quota > 0:
                cpus = quota / period
        except (OSError, ValueError):
            pass
    for path in ("/sys/fs/cgroup/memory.max", "/sys/fs/cgroup/memory/memory.limit_in_bytes"):
        try:
            v = open(path).read().strip()
            if v != "max" and int(v) < (1 << 60):
                mem = int(v) / (1 << 30)
                break
        except (OSError, ValueError):
            continue
    return cpus, mem


def resources(cfg):
    """CPUs and memory the pipeline may use: config (or VOLTMAPS_CPUS/VOLTMAPS_MEM_GB), capped by
    the container limits and the machine."""
    host_cpus = len(os.sched_getaffinity(0)) if hasattr(os, "sched_getaffinity") else (os.cpu_count() or 1)
    with open("/proc/meminfo") as f:
        host_mem = int(f.readline().split()[1]) / 1048576
    cg_cpus, cg_mem = cgroup_limits()
    cpus = float(os.environ.get("VOLTMAPS_CPUS") or cfg.get("cpus") or host_cpus)
    mem = float(os.environ.get("VOLTMAPS_MEM_GB") or cfg.get("memory_gb") or host_mem)
    cpus = min(cpus, host_cpus, cg_cpus or host_cpus)
    mem = min(mem, host_mem, cg_mem or host_mem)
    return max(1, int(cpus)), mem


def adaptive_workers(cfg):
    """Regions built at the same time: bounded by CPUs and by memory (measured RSS per region)."""
    cpus, mem_gb = resources(cfg)
    per_region = cfg.get("memory_per_region_gb", 1.0)
    return max(1, min(cpus, int(mem_gb // per_region)))


def cmd_generate(cfg, args, status):
    if not os.path.exists(os.path.join(cfg["state_dir"], "zones.json")):
        cmd_plan(cfg, args)  # first run on a new machine
    zones, added = plan_missing(cfg, load_zones(cfg))
    for z in added:
        status.event("zone_added", zone=z["id"], regions=z["regions"])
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
    leaps_threads = max(1, resources(cfg)[0] // workers)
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
                                "--complete-multipolygons", "--out-o5m", "-o=" + zo5m, "-t=" + os.path.join(zdir, "osmconvert_tmp")],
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
        env = dict(os.environ, VOLT_LEAPS_THREADS=str(leaps_threads), VOLT_ALL_BORDERS="1")
        cmd = [sys.executable, "-m", "maps_generator", "--countries=" + ",".join(z["regions"]),
               "--without_countries=World*"]
        # Resume the zone's unfinished build (maps_generator keeps per-region, per-stage status files).
        builds = sorted(d for d in os.listdir(out) if d.startswith("20") and not d.endswith(".finished"))
        if builds and not os.path.exists(os.path.join(out, builds[-1] + ".finished")):
            cmd.append("--continue=" + builds[-1])
        # osmfilter/osmconvert write temporary files in the working directory: use the zone dir.
        env["PYTHONPATH"] = os.path.join(cfg["omim_path"], "tools", "python")
        rc, sec, rss = run(cmd, os.path.join(zdir, "generate.log"), env=env, cwd=zdir)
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
            if cfg.get("volt_sections", True):
                rc = volt_sections(cfg, build, zo5m, r, stage_dir, version, status)
                if rc != 0:
                    status.update(state="failed", failed_zone=z["id"], failed_region=r)
                    return rc
        open(done_marker, "w").close()
        if not cfg.get("keep_intermediate", True):
            shutil.rmtree(os.path.join(build, "intermediate_data"), ignore_errors=True)
    with open(os.path.join(cfg["state_dir"], f"measures-{version}.jsonl"), "a") as f:
        for m in measures:
            f.write(json.dumps(m) + "\n")
    write_countries_json(cfg, stage_dir, version)
    status.update(state="generated")
    return 0


def cmd_sections(cfg, args, status):
    """Rebuilds volt_tags and feature_to_osm (and their field check) on the staged maps of a version, from the
    zone extracts and .osm2ft of its generation: a builder fix needs no new generation. The maps must be validated
    again afterwards (validate)."""
    zones = load_zones(cfg)
    wanted = set(args.regions.split(",")) if args.regions else None
    stage_dir = os.path.join(cfg["staging_dir"], args.version)
    done = 0
    for z in zones:
        if args.zone and z["id"] not in [int(x) for x in args.zone.split(",")]:
            continue
        zo5m = os.path.join(cfg["zones_dir"], f"zone{z['id']}", "zone.o5m")
        out = os.path.join(cfg["builds_dir"], f"zone{z['id']}")
        regions = [r for r in z["regions"] if (wanted is None or r in wanted)
                   and os.path.exists(os.path.join(stage_dir, r + ".mwm"))]
        if not regions:
            continue
        builds = sorted(d for d in os.listdir(out) if d.startswith("20") and not d.endswith(".finished"))
        if not builds or not os.path.exists(zo5m):
            status.event("sections_no_sources", zone=z["id"])
            return 2
        for r in regions:
            rc = volt_sections(cfg, os.path.join(out, builds[-1]), zo5m, r, stage_dir, args.version, status)
            if rc != 0:
                return rc
            done += 1
    # The maps changed size: the generator's countries.json, which catalog_countries.py checks them against, too.
    if done:
        write_countries_json(cfg, stage_dir, args.version)
    status.event("sections_rebuilt", version=args.version, regions=done)
    return 0


def sources_dir(cfg, version):
    """What a later section can be rebuilt from without a new generation: the regions' .osm2ft (xz) and
    borders, with the field checks. The OSM source itself is osm_dir/source.o5m; archive copies both."""
    return os.path.join(cfg["staging_dir"], f"sources-{version}")


def volt_sections(cfg, build, zo5m, region, stage_dir, version, status):
    """Adds volt_tags and feature_to_osm to the staged map, keeps its sources, then checks its fields
    against the extract (field_check.py). The map is changed in a work copy, then replaces the staged one."""
    src = sources_dir(cfg, version)
    os.makedirs(os.path.join(src, "field_check"), exist_ok=True)
    osm2ft = os.path.join(build, "osm2ft", region + ".mwm.osm2ft")
    poly = os.path.join(cfg["omim_path"], "data", "borders", region + ".poly")
    # .osm2ft is sorted ids: xz keeps a ninth of it (Somme 22.8 MB -> 2.5 MB).
    with open(os.path.join(src, region + ".mwm.osm2ft.xz"), "wb") as f:
        subprocess.check_call(["xz", "-6", "-T2", "-c", osm2ft], stdout=f)
    shutil.copy2(poly, src)
    work = os.path.join(src, "work")
    os.makedirs(work, exist_ok=True)
    mwm = os.path.join(work, region + ".mwm")
    shutil.copy2(os.path.join(stage_dir, region + ".mwm"), mwm)
    shutil.copy2(osm2ft, mwm + ".osm2ft")
    rc, sec, rss = run([os.path.join(cfg["build_path"], "generator_tool"), "--data_path=" + work,
                        "--user_resource_path=" + os.path.join(cfg["omim_path"], "data"), "--output=" + region,
                        "--volt_tags_o5m=" + zo5m, "--make_volt_osm_ids"], os.path.join(work, region + ".log"))
    status.event("volt_sections", region=region, rc=rc, seconds=round(sec), rss_kb=rss)
    if rc != 0:
        return rc
    clip = os.path.join(work, region + ".osm.pbf")
    rc, _, _ = run(["osmium", "extract", "-s", "complete_ways", "-p", poly, zo5m, "-o", clip, "-O"],
                   os.path.join(work, region + ".log"))
    if rc != 0:
        return rc
    report = os.path.join(src, "field_check", region + ".tsv")
    rc = subprocess.call([sys.executable, os.path.join(HERE, "field_check.py"), "--osm", clip, "--mwm", mwm,
                          "--out", report], stdout=subprocess.DEVNULL)
    status.event("field_check", region=region, rc=rc)
    shutil.move(mwm, os.path.join(stage_dir, region + ".mwm"))
    for f in (mwm + ".osm2ft", clip):
        os.remove(f)
    return 0  # a failed field check is a validation problem (field_check_problems), not a generation failure


def field_check_problems(cfg, version, regions):
    problems = []
    for r in regions:
        if r in ("World", "WorldCoasts"):
            continue
        report = os.path.join(sources_dir(cfg, version), "field_check", r + ".tsv")
        if not os.path.exists(report):
            problems.append(f"{r}: no field check (field_check.py)")
            continue
        with open(report) as f:
            for line in f:
                cols = line.rstrip("\n").split("\t")
                if cols[-1] == "FAIL":
                    problems.append(f"{r}: field {cols[1]} kept {cols[3]} of {cols[2]}")
    return problems


def write_countries_json(cfg, stage_dir, version):
    sys.path.insert(0, os.path.join(cfg["omim_path"], "tools", "python"))
    from post_generation.hierarchy_to_countries import hierarchy_to_countries  # noqa: E402

    data = os.path.join(cfg["omim_path"], "data")
    countries = hierarchy_to_countries(os.path.join(data, "old_vs_new.csv"), os.path.join(data, "borders_vs_osm.csv"),
                                       os.path.join(data, "countries_synonyms.csv"),
                                       os.path.join(data, "hierarchy.txt"), stage_dir, int(version))
    with open(os.path.join(stage_dir, "countries.json"), "w") as f:
        json.dump(countries, f, ensure_ascii=False, indent=1)


# --------------------------------------------------------------------------------------- validate
def validate_release(stage_dir, previous_dir, regions, max_change, min_cross_mwm=20000, cross_mwm_exempt=(),
                     expect=()):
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
        # World and WorldCoasts (ours since Alpha 6, build_world_fr.sh) have no routing graph of their own.
        world = r in ("World", "WorldCoasts")
        for tag in ("features",) if world else REQUIRED_SECTIONS + list(expect):
            if not sec.get(tag):
                problems.append(f"{r}: section {tag} missing or empty")
        # A region cut at its own border has almost no transitions (see the Somme measurement).
        if not world and r not in cross_mwm_exempt and sec.get("cross_mwm", 0) < min_cross_mwm:
            problems.append(f"{r}: cross_mwm only {sec.get('cross_mwm', 0)} bytes")
        prev = os.path.join(previous_dir, r + ".mwm") if previous_dir else ""
        if prev and os.path.exists(prev):
            a, b = os.path.getsize(prev), os.path.getsize(path)
            if abs(b - a) > max_change * a:
                problems.append(f"{r}: size {b} vs {a} in the last release")
    if not os.path.exists(os.path.join(stage_dir, "countries.json")):
        problems.append("countries.json missing (COUNTRIES_FILE read by the app)")
    return problems


def run_benches(cfg, stage_dir):
    """Optional smoke benches (routing + search) on the staged release; returns problems."""
    problems = []
    bench = cfg.get("benches") or {}
    if bench.get("routing_scenarios") and os.path.exists(os.path.join(cfg["build_path"], "volt_routing_bench")):
        res = cfg["bench_resources"]
        if not os.path.exists(os.path.join(res, "packed_polygons.bin")):
            # volt_routing_bench would stop on a CHECK (country_info_getter) and report 0 routes.
            return problems + [f"bench_resources {res}: packed_polygons.bin missing (use /opt/omim/data/ in the image)"]
        out = os.path.join(stage_dir, "..", f"bench_routing-{os.path.basename(stage_dir)}.jsonl")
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
    # Never publish an incomplete version: every region of the regions file must be there.
    problems = [f"{r}: region not generated" for r in region_names(cfg) if r not in regions]
    problems += validate_release(stage_dir, prev, regions, cfg["max_size_change"],
                                 cfg.get("min_cross_mwm_bytes", 20000), cfg.get("cross_mwm_exempt", []),
                                 VOLT_SECTIONS if cfg.get("volt_sections", True) else ())
    if cfg.get("volt_sections", True):
        problems += field_check_problems(cfg, version, regions)
    problems += run_benches(cfg, stage_dir)
    with open(os.path.join(stage_dir, "..", f"validation-{version}.json"), "w") as f:
        json.dump({"version": version, "problems": problems, "regions": len(regions)}, f, indent=1)
    status.update(state="validated" if not problems else "validation_failed", problems=problems[:50])
    status.event("validate", version=version, problems=len(problems))
    return 0 if not problems else 3


# ---------------------------------------------------------------------------------------- publish
def sha256(path):
    h = hashlib.sha256()
    with open(path, "rb") as f:
        for chunk in iter(lambda: f.read(1 << 20), b""):
            h.update(chunk)
    return h.hexdigest()


def osm_timestamp(cfg):
    """Replication timestamp of the OSM source (the catalogue's source_date), None if unknown."""
    o5m = os.path.join(cfg.get("osm_dir", ""), "source.o5m")
    if not os.path.exists(o5m):
        return None
    try:
        out = subprocess.run([os.path.join(cfg["osmctools"], "osmconvert"), o5m, "--out-timestamp"],
                             capture_output=True, text=True, timeout=120).stdout.strip()
    except (OSError, subprocess.SubprocessError):
        return None
    return out if re.match(r"^\d{4}-\d{2}-\d{2}T", out) else None


def write_signed_manifest(stage_dir, version, key, extra=None):
    """manifest.json (size + SHA-256 of every file) and manifest.json.sig (Ed25519, openssl).

    Checked by vps/voltmaps_vps.py before anything is served; the app can check the same
    signature with the pinned public key."""
    files = {f: {"size": os.path.getsize(os.path.join(stage_dir, f)), "sha256": sha256(os.path.join(stage_dir, f))}
             for f in sorted(os.listdir(stage_dir))
             if not f.startswith(".") and f not in ("manifest.json", "manifest.json.sig")}
    man = os.path.join(stage_dir, "manifest.json")
    with open(man, "w") as f:
        json.dump(dict({"version": version, "created": now_iso(), "files": files}, **(extra or {})), f, indent=1)
    if not key:
        return False
    rc = subprocess.call(["openssl", "pkeyutl", "-sign", "-inkey", key, "-rawin", "-in", man, "-out", man + ".sig"])
    return rc == 0


def publish_local(stage_dir, publish_dir, version, keep):
    """releases/<version> then an atomic switch of the "current" symlink; old releases pruned."""
    releases = os.path.join(publish_dir, "releases")
    target = os.path.join(releases, version)
    os.makedirs(releases, exist_ok=True)
    tmp = target + ".partial"
    shutil.rmtree(tmp, ignore_errors=True)
    shutil.copytree(stage_dir, tmp)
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


def ssh_cmd(remote):
    cmd = ["ssh", "-o", "BatchMode=yes", "-o", "ConnectTimeout=20"]
    if remote.get("port"):
        cmd += ["-p", str(remote["port"])]
    if remote.get("identity"):
        cmd += ["-i", remote["identity"], "-o", "IdentitiesOnly=yes"]
    if remote.get("known_hosts"):
        cmd += ["-o", "UserKnownHostsFile=" + remote["known_hosts"], "-o", "StrictHostKeyChecking=yes"]
    return cmd


def publish_remote(cfg, stage_dir, version, status):
    """rsync into releases/<version>.partial on the VPS, then the VPS verifies and switches."""
    remote = cfg["publish_remote"]
    ssh = ssh_cmd(remote)
    dest = f"{remote['host']}:{remote['dir']}/releases/{version}.partial/"
    rsync = ["rsync", "-a", "--partial", "--delay-updates", "-e", " ".join(ssh)]
    if remote.get("bwlimit_kbps"):
        rsync.append("--bwlimit=" + str(remote["bwlimit_kbps"]))
    rc = 1
    for attempt in range(remote.get("retries", 3)):
        rc, sec, _ = run(rsync + [stage_dir + "/", dest], os.path.join(cfg["state_dir"], "publish.log"), nice=False)
        status.event("upload", version=version, rc=rc, seconds=round(sec), attempt=attempt + 1)
        if rc == 0:
            break
        time.sleep(60 * (attempt + 1))
    if rc != 0:
        return rc
    # The VPS refuses an unsigned or altered release and keeps serving the previous one.
    return subprocess.call(ssh + [remote["host"], remote.get("activate_cmd", "voltmaps-vps") + " activate " + version])


def archive(cfg, stage_dir, version, status):
    """Optional copy to the NAS (mounted path or rsync target), the history the VPS does not keep:
    <target>/<version>/ the maps as published, <target>/<version>/sources/ the OSM source (source.o5m and its
    SHA-256), the .osm2ft.xz and borders of every region and the field checks. A section can be added to
    these maps later from them alone (docs/volt/maps/ARCHIVES.md). Never blocks the publication."""
    target = cfg.get("archive_target")
    if not target:
        return 0
    dest = f"{target.rstrip('/')}/{version}"
    log = os.path.join(cfg["state_dir"], "archive.log")
    rc, sec, _ = run(["rsync", "-a", "--partial", "--mkpath", stage_dir + "/", dest + "/"], log, nice=False)
    src = sources_dir(cfg, version)
    o5m = os.path.join(cfg["osm_dir"], "source.o5m")
    if rc == 0 and os.path.isdir(src):
        with open(os.path.join(src, "source.o5m.sha256"), "w") as f:
            f.write(f"{sha256(o5m)}  source.o5m\n")
        rc, s2, _ = run(["rsync", "-a", "--partial", "--mkpath", "--exclude", "work/", src + "/", o5m, dest + "/sources/"],
                        log, nice=False)
        sec += s2
    status.event("archive", version=version, rc=rc, seconds=round(sec))
    return rc


def validated(cfg, version):
    """True when the version passed validate with no problem and nothing changed since."""
    stage_dir = os.path.join(cfg["staging_dir"], version)
    report = os.path.join(stage_dir, "..", f"validation-{version}.json")
    if not os.path.exists(report) or json.load(open(report))["problems"]:
        return False
    newest = max((os.path.getmtime(os.path.join(stage_dir, f)) for f in os.listdir(stage_dir) if f.endswith(".mwm")),
                 default=0)
    return os.path.getmtime(report) >= newest


def cmd_manifest(cfg, args, status):
    """Writes manifest.json of a validated version, for a signature made outside the container
    (pc/data_key.sh sign: the private key never enters it). A previous signature is removed."""
    version = args.version
    stage_dir = os.path.join(cfg["staging_dir"], version)
    if not validated(cfg, version):
        status.event("manifest_refused", version=version)
        return 4
    # zones.json (ISO zones <-> map regions, docs/volt/DATA_CONTRACT.md) travels with the maps it describes.
    zones_file = cfg.get("zones_file", os.path.join(os.path.dirname(os.path.abspath(__file__)), "zones.json"))
    if os.path.exists(zones_file):
        shutil.copyfile(zones_file, os.path.join(stage_dir, "zones.json"))
    sig = os.path.join(stage_dir, "manifest.json.sig")
    if os.path.exists(sig):
        os.remove(sig)
    write_signed_manifest(stage_dir, version, None, {"osm_timestamp": cfg.get("_osm_timestamp") or osm_timestamp(cfg),
                                                     "generator": cfg.get("generator_commit")})
    status.event("manifest", version=version)
    print(os.path.join(stage_dir, "manifest.json"))
    return 0


def signed_problems(stage_dir, pubkey):
    """Same checks as the VPS before it serves a version (vps/voltmaps_vps.py verify_release)."""
    sys.path.insert(0, os.path.join(os.path.dirname(os.path.abspath(__file__)), "vps"))
    from voltmaps_vps import verify_release  # noqa: E402

    return verify_release(stage_dir, pubkey)


def cmd_publish(cfg, args, status):
    version = args.version
    stage_dir = os.path.join(cfg["staging_dir"], version)
    if not validated(cfg, version):
        status.event("publish_refused", version=version)
        return 4
    if cfg.get("signing_key"):
        # Key available to the container (tests, servers without a separate signer).
        rc = cmd_manifest(cfg, args, status)
        man = os.path.join(stage_dir, "manifest.json")
        signed = rc == 0 and subprocess.call(["openssl", "pkeyutl", "-sign", "-inkey", cfg["signing_key"], "-rawin",
                                              "-in", man, "-out", man + ".sig"]) == 0
    elif cfg.get("signing_pubkey") and not os.path.exists(os.path.join(stage_dir, "manifest.json.sig")):
        # Two-step publication: write the manifest and stop; pc/data_key.sh signs it, then publish again.
        cmd_manifest(cfg, args, status)
        status.update(state="awaiting_signature", version=version)
        status.event("awaiting_signature", version=version)
        return 5
    elif cfg.get("signing_pubkey"):
        # Signed outside the container (pc/data_key.sh): the manifest must still describe the files exactly
        # and carry a good signature, as the VPS will check.
        problems = signed_problems(stage_dir, cfg["signing_pubkey"])
        signed = not problems
        if problems:
            status.event("publish_refused_signature", version=version, problems=problems[:10])
            return 4
    else:
        cmd_manifest(cfg, args, status)
        signed = False
    if cfg.get("publish_remote") and not signed:
        status.event("publish_refused_unsigned", version=version)
        return 4
    if cfg.get("publish_remote"):
        rc = publish_remote(cfg, stage_dir, version, status)
    else:
        publish_local(stage_dir, cfg["publish_dir"], version, cfg["keep_releases"])
        rc = 0
    if rc == 0:
        archive(cfg, stage_dir, version, status)
        with open(os.path.join(cfg["state_dir"], "last_published"), "w") as f:
            f.write(version)
    status.update(state="published" if rc == 0 else "publish_failed", published=version if rc == 0 else None)
    status.event("publish", version=version, rc=rc)
    return rc


def cmd_rollback(cfg, args, status):
    """Serve the previous valid release again (VPS), e.g. after a bad report from the field."""
    remote = cfg.get("publish_remote")
    if not remote:
        status.event("rollback_unsupported_local")
        return 2
    rc = subprocess.call(ssh_cmd(remote) + [remote["host"], remote.get("activate_cmd", "voltmaps-vps") + " rollback"])
    status.event("rollback", rc=rc)
    return rc


# -------------------------------------------------------------------------------------------- run
def cmd_run(cfg, args, status):
    """fetch → generate → validate → publish, resumable across days.

    The first run of a release writes state/run_version; a run started later (next day, after the
    PC was off) finds it and continues the same release: same OSM data, finished zones skipped,
    unfinished regions resumed from their last stage. It is removed once published."""
    pin = os.path.join(cfg["state_dir"], "run_version")
    steps = [cmd_fetch, cmd_generate, cmd_validate, cmd_publish]
    if os.path.exists(pin) and not args.explicit_version:
        args.version = open(pin).read().strip()
        steps = steps[1:]  # never mix two OSM states in one release
        status.event("run_resumed", version=args.version)
    status.update(state="started", started=now_iso(), version=args.version)
    for step in steps:
        rc = step(cfg, args, status)
        if rc != 0:
            status.event("run_stopped", step=step.__name__, rc=rc)
            return rc
        if step is cmd_fetch:
            with open(pin, "w") as f:
                f.write(args.version)
    if os.path.exists(pin):
        os.remove(pin)
    return 0


def cmd_due(cfg, args, status):
    """Exit 0 when a monthly release is due (none published this month), 1 otherwise. Used by the
    daily scheduler trigger, so a PC that was off on the 1st catches up on the next start."""
    pin = os.path.join(cfg["state_dir"], "run_version")
    if os.path.exists(pin):
        return 0  # an interrupted run must be finished
    last = os.path.join(cfg["state_dir"], "last_published")
    month = dt.date.today().strftime("%y%m")
    if os.path.exists(last) and open(last).read().strip()[:4] == month:
        return 1
    return 0 if dt.date.today().day >= cfg.get("run_from_day", 1) else 1


def main(argv=None):
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--config", default=os.environ.get("VOLTMAPS_CONFIG", DEFAULT_CONFIG))
    ap.add_argument("command", choices=["plan", "fetch", "generate", "sections", "validate", "manifest", "publish", "rollback", "run",
                                        "status", "resources", "due"])
    ap.add_argument("--zone", help="zone ids, comma separated")
    ap.add_argument("--regions", help="region names, comma separated (targeted build)")
    ap.add_argument("--version", help="release version YYMMDD (default: today)")
    ap.add_argument("--full", action="store_true", help="fetch: download the whole extract again")
    args = ap.parse_args(argv)
    cfg = load_config(args.config)
    args.explicit_version = bool(args.version)
    if not args.version:
        args.version = dt.date.today().strftime("%y%m%d")
    status = Status(os.path.join(cfg["state_dir"], "status.json"))
    if args.command == "status":
        print(json.dumps(status.data, ensure_ascii=False, indent=1))
        return 0
    if args.command == "plan":
        return cmd_plan(cfg, args)
    if args.command == "due":
        return cmd_due(cfg, args, status)
    if args.command == "resources":
        cpus, mem = resources(cfg)
        print(json.dumps({"cpus": cpus, "memory_gb": round(mem, 1), "regions_in_parallel": adaptive_workers(cfg),
                          "cgroup": cgroup_limits()}))
        return 0
    with Lock(os.path.join(cfg["state_dir"], "voltmaps.lock")):
        return {"fetch": cmd_fetch, "generate": cmd_generate, "sections": cmd_sections, "validate": cmd_validate,
                "manifest": cmd_manifest, "publish": cmd_publish, "rollback": cmd_rollback, "run": cmd_run}[args.command](cfg, args, status)


if __name__ == "__main__":
    sys.exit(main())

"""Route quality indicators from volt_routing_bench --geojson_dir files.
usage: route_quality.py <geo dir> [label]  -> one JSON line per route on stdout"""
import json, math, os, sys
def hav(a, b):
    la1, lo1, la2, lo2 = map(math.radians, (a[1], a[0], b[1], b[0]))
    h = math.sin((la2-la1)/2)**2 + math.cos(la1)*math.cos(la2)*math.sin((lo2-lo1)/2)**2
    return 12742000*math.asin(math.sqrt(h))
def bearing(a, b):
    return math.degrees(math.atan2((b[0]-a[0])*math.cos(math.radians(a[1])), b[1]-a[1]))
def analyse(path):
    g = json.load(open(path)); pts = g["features"][1:]
    xy = [p["geometry"]["coordinates"] for p in pts]; pr = [p["properties"] for p in pts]
    d = [0.0]
    for i in range(1, len(xy)): d.append(d[-1] + hav(xy[i-1], xy[i]))
    total = d[-1] or 1
    # roundabout flags: segment i is in a roundabout between EnterRoundAbout and LeaveRoundAbout turns
    inra = [False]*len(xy); on = False
    for i, p in enumerate(pr):
        if p["turn"] == "EnterRoundAbout": on = True; continue
        inra[i] = on
        if p["turn"] == "LeaveRoundAbout": on = False
    r = dict(service_mid_m=0.0, parking_mid_m=0.0, residential_mid_m=0.0, reversals=[], loops=[])
    for i in range(1, len(xy)):
        seg = d[i]-d[i-1]; mid = min(d[i], total-d[i-1])
        c = pr[i].get("cls", "")
        if c.startswith("service") and mid > 300:
            r["service_mid_m"] += seg
            if "parking" in c or "drive" in c: r["parking_mid_m"] += seg
        if (c.startswith("residential") or c.startswith("living_street")) and mid > 500: r["residential_mid_m"] += seg
    # reversals: heading change > 150 degrees between consecutive stretches of >= 5 m, outside roundabouts
    k = [i for i in range(1, len(xy)) if d[i]-d[i-1] >= 5]
    for a, b in zip(k, k[1:]):
        if inra[b] or inra[a]: continue
        h1 = bearing(xy[a-1], xy[a]); h2 = bearing(xy[b-1], xy[b])
        dh = abs((h2-h1+180) % 360 - 180)
        if dh > 150 and d[b-1]-d[a] < 30:
            r["reversals"].append([round(xy[a][1], 6), round(xy[a][0], 6), round(dh)])
    # loops: back within 25 m of a point passed 100 m to 2 km before, outside roundabouts
    j0 = 0
    for i in range(len(xy)):
        if inra[i]: continue
        while d[i]-d[j0] > 2000: j0 += 1
        for j in range(j0, i):
            if d[i]-d[j] < 100: break
            if not inra[j] and hav(xy[i], xy[j]) < 25 and abs(d[i]-d[j]) < 2000:
                r["loops"].append([round(xy[i][1], 6), round(xy[i][0], 6), round(d[i]-d[j])]); break
    # keep one loop entry per 200 m of route
    lp = []; last = -1e9
    for L in r["loops"]:
        lp.append(L)
    r["loops"] = lp[:20]
    for k2 in ("service_mid_m", "parking_mid_m", "residential_mid_m"): r[k2] = round(r[k2])
    r["length_m"] = round(total)
    return r
if __name__ == "__main__":
    gdir = sys.argv[1]
    for f in sorted(os.listdir(gdir)):
        if not f.endswith(".geojson") or f.endswith("_notoll.geojson"): continue
        rid = f[f.index("_")+1:-len(".geojson")]
        print(json.dumps(dict(id=rid, **analyse(os.path.join(gdir, f)))))

def suspicious_loops(path):
    """Loops (back within 25 m after 100 m - 2 km) whose path uses minor roads: disguised U-turns."""
    g = json.load(open(path)); pts = g["features"][1:]
    xy = [p["geometry"]["coordinates"] for p in pts]; pr = [p["properties"] for p in pts]
    d = [0.0]
    for i in range(1, len(xy)): d.append(d[-1] + hav(xy[i-1], xy[i]))
    minor = ("service", "residential", "living_street", "unclassified", "track")
    out = []; j0 = 0; last_i = -1
    for i in range(len(xy)):
        while d[i] - d[j0] > 2000: j0 += 1
        for j in range(j0, i):
            if d[i] - d[j] < 100: break
            if hav(xy[i], xy[j]) < 25:
                cls = {pr[k].get("cls", "").split("-")[0] for k in range(j + 1, i + 1)}
                rb = any(pr[k]["turn"] in ("EnterRoundAbout", "LeaveRoundAbout", "StayOnRoundAbout") for k in range(j, i + 1))
                if cls & set(minor) and not rb and i - last_i > 5 and min(d[j], d[-1] - d[i]) > 300:
                    out.append(dict(lat=round(xy[i][1], 6), lon=round(xy[i][0], 6), loop_m=round(d[i] - d[j]), cls=sorted(cls)))
                    last_i = i
                break
    return out

#!/usr/bin/env python3
"""Convert GPX routes (and OpenStreetMap streets around them) for RunPath.

  gpx2watch.py run.gpx --bundle mine --osm area.json   offline, saved map data
  gpx2watch.py run.gpx --bundle mine --fetch-map       downloads the streets
  gpx2watch.py run.gpx --json out.json                 protocol messages only

--fetch-map sends the area around your route to the public Overpass server
(overpass-api.de). Nothing is sent anywhere without it.
The binary format is described in docs/PROTOCOL.md. Standard library only.
"""
import argparse, base64, hashlib, json, math, re, struct, sys, urllib.parse, urllib.request
import xml.etree.ElementTree as ET
from pathlib import Path

M_PER_DEG = 111194.93
MAX_POINTS, CELL, PART, MAX_PARTS = 1000, 250, 6000, 8
PATH, STREET, MAIN, WATER, RAIL, BUILDING, GREEN, LAKE = range(8)
KIND = {**dict.fromkeys("motorway trunk primary secondary tertiary".split(), MAIN),
        **dict.fromkeys("unclassified residential living_street pedestrian road service".split(), STREET),
        **dict.fromkeys("footway path track cycleway steps bridleway".split(), PATH)}
GREENS = set("wood scrub grassland heath forest meadow grass orchard vineyard cemetery village_green "
             "recreation_ground park garden pitch golf_course".split())
AREAS = {BUILDING: (30, 1.2), GREEN: (300, 3.0), LAKE: (60, 2.5)}   # smallest m2, tolerance in m
# Areas are drawn first and must come first in a cell; streets go on top of water.
DRAW_ORDER = [GREEN, LAKE, BUILDING, WATER, RAIL, PATH, STREET, MAIN]
# When the map is too big, detail goes in this order; streets go last.
DROP_ORDER = [BUILDING, RAIL, PATH, GREEN, WATER, LAKE, STREET, MAIN]
# Buildings kept while the map is too big: within this distance, of at least this many m2.
BUILDING_STEPS = [(200, 0), (150, 0), (150, 100), (120, 200), (120, 400), (0, 0)]


def read_gpx(path):
    root = ET.parse(path).getroot()
    tag = lambda e: e.tag.rsplit("}", 1)[-1]
    name = next((e.text.strip() for e in root.iter() if tag(e) == "name" and e.text), Path(path).stem)
    for kind in ("trkpt", "rtept", "wpt"):
        pts = [(float(e.get("lat")), float(e.get("lon"))) for e in root.iter() if tag(e) == kind]
        if len(pts) > 1:
            return name, pts
    sys.exit(f"{path}: no track or route points found")


class Projection:
    """Same flat projection as Geo in source/Route.mc."""
    def __init__(self, pts):
        la, lo = [p[0] for p in pts], [p[1] for p in pts]
        self.lat7 = round((min(la) + max(la)) / 2 * 1e7)
        self.lon7 = round((min(lo) + max(lo)) / 2 * 1e7)
        self.lat, self.lon = self.lat7 / 1e7, self.lon7 / 1e7
        self.k = M_PER_DEG * math.cos(math.radians(self.lat))

    def __call__(self, lat, lon):
        return ((lon - self.lon) * self.k, (lat - self.lat) * M_PER_DEG)


def seg_dist(p, a, b):
    dx, dy = b[0] - a[0], b[1] - a[1]
    l2 = dx * dx + dy * dy
    f = 0 if l2 == 0 else max(0, min(1, ((p[0] - a[0]) * dx + (p[1] - a[1]) * dy) / l2))
    return math.hypot(p[0] - a[0] - f * dx, p[1] - a[1] - f * dy)


def simplify(pts, tol):
    """Douglas-Peucker without recursion."""
    keep = {0, len(pts) - 1}
    stack = [(0, len(pts) - 1)]
    while stack:
        a, b = stack.pop()
        best, at = tol, None
        for i in range(a + 1, b):
            d = seg_dist(pts[i], pts[a], pts[b])
            if d > best:
                best, at = d, i
        if at is not None:
            keep.add(at)
            stack += [(a, at), (at, b)]
    return [pts[i] for i in sorted(keep)]


def encode_route(xy):
    tol = 2.0
    pts = simplify(xy, tol)
    while len(pts) > MAX_POINTS:
        tol *= 1.08
        pts = simplify(xy, tol)
    out = []
    for x, y in pts:
        p = (round(x), round(y))
        if max(abs(p[0]), abs(p[1])) > 32000:
            sys.exit("Route extends more than 32 km from its centre: split it into parts")
        if not out or p != out[-1]:
            out.append(p)
    return out


def length(pts):
    return sum(math.dist(a, b) for a, b in zip(pts, pts[1:]))


def fetch_osm(pts, corridor, simple):
    la, lo = [p[0] for p in pts], [p[1] for p in pts]
    dlat = corridor / M_PER_DEG
    dlon = dlat / math.cos(math.radians(la[0]))
    box = f"{min(la)-dlat:.5f},{min(lo)-dlon:.5f},{max(la)+dlat:.5f},{max(lo)+dlon:.5f}"
    q = (f"[out:json][timeout:60];(way[highway]({box});way[waterway~'river|canal|stream']({box});"
         f"way[railway=rail]({box});wr[natural=water]({box});"
         + ("" if simple else f"wr[building]({box});wr[natural]({box});wr[landuse]({box});wr[leisure]({box});")
         + ");out geom;")
    req = urllib.request.Request("https://overpass-api.de/api/interpreter",
                                 urllib.parse.urlencode({"data": q}).encode(), {"User-Agent": "gpx2watch/1"})
    with urllib.request.urlopen(req, timeout=90) as r:
        return json.load(r)


def kind_of(tags):
    h = tags.get("highway")
    if h:
        h = h.removesuffix("_link")
        if h == "service" and tags.get("service") in ("parking_aisle", "driveway"):
            return None
        if h == "footway" and tags.get("footway") in ("sidewalk", "crossing"):
            return None
        return KIND.get(h)
    if tags.get("waterway") or tags.get("natural") == "water":
        return WATER
    return RAIL if tags.get("railway") == "rail" else None


def area_of(tags):
    if tags.get("building", "no") != "no":
        return BUILDING
    if tags.get("natural") == "water":
        return LAKE
    return GREEN if any(tags.get(k) in GREENS for k in ("natural", "landuse", "leisure")) else None


def rings(w):
    """Closed outlines of a way or multipolygon, without the repeated last point."""
    if w.get("type") != "relation":
        g = [(p["lat"], p["lon"]) for p in w.get("geometry", []) if p]
        return [g[:-1]] if len(g) > 3 and g[0] == g[-1] else []
    parts = [[(p["lat"], p["lon"]) for p in m.get("geometry", []) if p]
             for m in w.get("members", []) if m.get("role") == "outer"]
    parts = [p for p in parts if len(p) > 1]
    out = []
    while parts:
        cur = parts.pop(0)
        while cur[0] != cur[-1]:
            i = next((i for i, p in enumerate(parts) if cur[-1] in (p[0], p[-1])), None)
            if i is None:
                break
            p = parts.pop(i)
            cur = cur + (p[1:] if p[0] == cur[-1] else p[-2::-1])
        if len(cur) > 3 and cur[0] == cur[-1]:
            out.append(cur[:-1])
    return out


def surface(p):
    s = 0.0
    for a, b in zip(p, p[1:] + p[:1]):
        s += a[0] * b[1] - b[0] * a[1]
    return abs(s) / 2


def clip(poly, x0, y0):
    """The part of an outline inside one cell (Sutherland-Hodgman)."""
    for k, lim, sign in ((0, x0, 1), (0, x0 + CELL, -1), (1, y0, 1), (1, y0 + CELL, -1)):
        out = []
        for a, b in zip(poly, poly[1:] + poly[:1]):
            ia, ib = (a[k] - lim) * sign >= 0, (b[k] - lim) * sign >= 0
            if ia:
                out.append(a)
            if ia != ib:
                f = (lim - a[k]) / (b[k] - a[k])
                out.append((a[0] + f * (b[0] - a[0]), a[1] + f * (b[1] - a[1])))
        poly = out
        if len(poly) < 3:
            return []
    return poly


def add_area(cells, near, k, ring):
    least, tol0 = AREAS[k]
    if surface(ring) < least:
        return
    xs, ys = [p[0] for p in ring], [p[1] for p in ring]
    x0, x1 = math.floor(min(xs) / CELL), math.floor(max(xs) / CELL)
    y0, y1 = math.floor(min(ys) / CELL), math.floor(max(ys) / CELL)
    for c, d in near.items():
        if not (x0 <= c[0] <= x1 and y0 <= c[1] <= y1) or (k == BUILDING and d > 260):
            continue
        part = clip(ring, c[0] * CELL, c[1] * CELL)
        if len(part) < 3 or surface(part) < 20:
            continue
        tol = tol0
        while True:
            q = []
            for x, y in simplify(part + part[:1], tol)[:-1]:
                p = (min(250, max(0, round(x - c[0] * CELL))), min(250, max(0, round(y - c[1] * CELL))))
                if not q or p != q[-1]:
                    q.append(p)
            if len(q) <= 31:
                break
            tol *= 1.4
        if len(q) > 2:
            cells.setdefault(c, []).append((k, q))


def split_cells(line):
    """Cut a polyline at cell borders: yields (cell, points)."""
    cur, cell = [], None
    for a, b in zip(line, line[1:]):
        cuts = {0.0, 1.0}
        for k in (0, 1):
            d = b[k] - a[k]
            if d:
                lo, hi = sorted((a[k], b[k]))
                for g in range(math.floor(lo / CELL) + 1, math.ceil(hi / CELL)):
                    cuts.add((g * CELL - a[k]) / d)
        cuts = sorted(cuts)
        for f, g in zip(cuts, cuts[1:]):
            p = tuple(a[k] + f * (b[k] - a[k]) for k in (0, 1))
            q = tuple(a[k] + g * (b[k] - a[k]) for k in (0, 1))
            c = tuple(math.floor((p[k] + q[k]) / 2 / CELL) for k in (0, 1))
            if c != cell:
                if len(cur) > 1:
                    yield cell, cur
                cur, cell = [p], c
            cur.append(q)
    if len(cur) > 1:
        yield cell, cur


def build_map(osm, proj, route, corridor, simple):
    near = {}   # cells touched by the corridor, with their distance to the route
    reach = math.ceil(corridor / CELL) + 1
    for a, b in zip(route, route[1:]):
        steps = max(1, int(math.dist(a, b) // 50))
        for s in range(steps + 1):
            x, y = (a[k] + s / steps * (b[k] - a[k]) for k in (0, 1))
            cx, cy = math.floor(x / CELL), math.floor(y / CELL)
            for i in range(-reach, reach + 1):
                for j in range(-reach, reach + 1):
                    c = (cx + i, cy + j)
                    d = math.hypot((c[0] + .5) * CELL - x, (c[1] + .5) * CELL - y)
                    near[c] = min(near.get(c, 1e9), d)
    near = {c: d for c, d in near.items() if d < corridor + CELL * .7}
    cells = {}
    for w in osm.get("elements", []):
        a = area_of(w.get("tags", {}))
        outlines = rings(w) if a is not None else []
        if outlines:
            if a == LAKE or not simple:
                for g in outlines:
                    add_area(cells, near, a, [proj(*p) for p in g])
            continue
        k = kind_of(w.get("tags", {}))
        if k is None or "geometry" not in w:
            continue
        line = [proj(g["lat"], g["lon"]) for g in w["geometry"] if g]
        if len(line) < 2:
            continue
        for c, part in split_cells(simplify(line, 2.5)):
            if c not in near:
                continue
            q = []
            for x, y in part:
                p = (min(250, max(0, round(x - c[0] * CELL))), min(250, max(0, round(y - c[1] * CELL))))
                if not q or p != q[-1]:
                    q.append(p)
            if len(q) > 1:
                cells.setdefault(c, []).append((k, q))
    return cells, near


def encode_cell(c, lines):
    body = bytearray()
    for k, q in sorted(lines, key=lambda l: DRAW_ORDER.index(l[0])):
        if k >= BUILDING:
            body.append(k << 5 | len(q))
            for x, y in q:
                body += bytes((x, y))
            continue
        i = 0
        while i < len(q) - 1:
            part = q[i:i + 31]
            body.append(k << 5 | len(part))
            for x, y in part:
                body += bytes((x, y))
            i += 30
    return struct.pack(">hhH", *c, len(body)) + body


def split_cell(c, lines):
    """A cell bigger than one message is trimmed to its most useful lines."""
    lines = sorted(lines, key=lambda l: (-DROP_ORDER.index(l[0]), -len(l[1])))
    while len(encode_cell(c, lines)) > PART:
        lines = lines[:-1]
    return encode_cell(c, lines)


def pack_map(cells, near, max_bytes):
    notes = []
    enc = lambda: {c: split_cell(c, l) for c, l in cells.items() if l}
    out = enc()
    for limit, least in BUILDING_STEPS:
        if sum(map(len, out.values())) <= max_bytes:
            break
        cells = {c: [l for l in v if l[0] != BUILDING or near[c] < limit and surface(l[1]) >= least] for c, v in cells.items()}
        notes.append(f"buildings within {limit} m, from {least} m2")
        out = enc()
    for limit in (300, 200, 120):
        for k in DROP_ORDER[1:6]:
            if sum(map(len, out.values())) <= max_bytes:
                break
            cells = {c: [l for l in v if l[0] != k or near[c] < limit] for c, v in cells.items()}
            notes.append(f"less {('paths','streets','main roads','water','rail','buildings','green','lakes')[k]} beyond {limit} m")
            out = enc()
    order = sorted(out, key=lambda c: near[c])
    while sum(len(out[c]) for c in order) > max_bytes:
        order.pop()
        notes.append("outer cell removed")
    parts = []
    for c in sorted(order):
        if not parts or len(parts[-1]) + len(out[c]) > PART:
            parts.append(bytearray())
        parts[-1] += out[c]
    if len(parts) > MAX_PARTS + 4:
        parts = parts[:MAX_PARTS + 4]
    return [bytes(p) for p in parts], notes


def messages(path, args):
    name, ll = read_gpx(path)
    proj = Projection(ll)
    pts = encode_route([proj(*p) for p in ll])
    if len(pts) < 2:
        sys.exit(f"{path}: route is too short")
    raw = b"".join(struct.pack(">hh", *p) for p in pts)
    parts, notes = [], []
    osm = json.loads(Path(args.osm).read_text()) if args.osm else fetch_osm(ll, args.corridor, args.simple) if args.fetch_map else None
    if osm:
        cells, near = build_map(osm, proj, pts, args.corridor, args.simple)
        parts, notes = pack_map(cells, near, args.map_kb * 1024)
    b64 = lambda b: base64.b64encode(b).decode()
    # Stable id: sending the same route again replaces it on the watch.
    rid = int.from_bytes(hashlib.sha256(name.encode()).digest()[:4], "big") % 900000000 + 1
    clean = re.sub(r"[^\w .,'()+-]", "", args.name or name)[:24] or "Route"
    msgs = [{"t": "route", "v": 1, "id": rid, "name": clean, "len": round(length(pts)),
             "lat": proj.lat7, "lon": proj.lon7, "pts": b64(raw), "turns": "", "maps": len(parts)}]
    msgs += [{"t": "map", "id": rid, "i": i, "d": b64(p)} for i, p in enumerate(parts)]
    msgs.append({"t": "end", "id": rid, "sel": True})
    print(f"{clean}: {length(pts)/1000:.2f} km, {len(ll)} -> {len(pts)} points, "
          f"map {sum(map(len, parts))/1024:.1f} KB in {len(parts)} parts" + (f" ({len(notes)} reductions)" if notes else ""))
    return msgs


def bundle(where, msgs):
    base = Path(__file__).resolve().parent.parent / "bundled" / where
    res = base / "resources" / "bundled"
    res.mkdir(parents=True, exist_ok=True)
    for old in res.glob("*"):
        old.unlink()
    xml = ["<resources>"]
    for i, m in enumerate(msgs):
        (res / f"m{i}.json").write_text(json.dumps(m, ensure_ascii=True))
        xml.append(f'    <jsonData id="Bundle{i}" filename="m{i}.json"/>')
    (res / "bundled.xml").write_text("\n".join(xml + ["</resources>\n"]))
    ver = hashlib.sha256(json.dumps(msgs).encode()).hexdigest()[:12]
    cases = "".join(f"            case {i}: return Application.loadResource(Rez.JsonData.Bundle{i}) as Dictionary;\n" for i in range(len(msgs)))
    (base / "Bundled.mc").write_text(f"""import Toybox.Application;
import Toybox.Lang;

//! Generated by tools/gpx2watch.py. Do not edit.
module Bundled {{
    const VERSION = "{ver}";
    function count() as Number {{ return {len(msgs)}; }}
    function message(i as Number) as Dictionary? {{
        switch (i) {{
{cases}        }}
        return null;
    }}
}}
""")
    print(f"Bundled into bundled/{where}; now run scripts/build.sh " + ("tests" if where == "test" else "device"))


def main():
    a = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    a.add_argument("gpx", nargs="+")
    a.add_argument("--name", help="name shown on the watch (one route only)")
    a.add_argument("--osm", help="Overpass JSON file ('out geom')")
    a.add_argument("--fetch-map", action="store_true", help="download streets from overpass-api.de")
    a.add_argument("--simple", action="store_true", help="simple map: no buildings and green areas")
    a.add_argument("--corridor", type=int, default=300, help="metres of map each side of the route")
    a.add_argument("--map-kb", type=int, default=44, help="largest map per route")
    a.add_argument("--bundle", choices=["mine", "test"], help="compile the routes into the app, or into the unit tests")
    a.add_argument("--json", help="write the protocol messages to a file")
    args = a.parse_args()
    if args.map_kb > 48:
        a.error("--map-kb: at most 48, the watch keeps the map in memory")
    msgs = [m for g in args.gpx for m in messages(g, args)]
    if args.json:
        Path(args.json).write_text(json.dumps(msgs, indent=1))
    if args.bundle:
        bundle(args.bundle, msgs)


if __name__ == "__main__":
    main()

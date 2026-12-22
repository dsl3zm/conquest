#!/usr/bin/env python3
"""Builds the real-geography maps in app/src/main/resources/maps (standard library only).

Usage: python3 tools/build_maps.py DATA_DIR [SVG_DIR]

DATA_DIR must hold two files that are not kept in this repo:
  countries-50m.json  https://cdn.jsdelivr.net/npm/world-atlas@2/countries-50m.json  (Natural Earth, public domain)
  states-10m.json     https://cdn.jsdelivr.net/npm/us-atlas@3/states-10m.json        (US Census Bureau)

Countries/states are painted onto a grid, grouped (or split) into territories, and the borders are traced
back into smoothed outlines, so neighbours always share exactly the same border. Territories are the game's
own regions, chosen for play; they aren't statements about real-world boundaries.
"""
import json, math, os, sys

W = 2000            # grid cells across; the map is W/2 units wide
R = math.radians


# ---------------------------------------------------------------- input

def unwrap(ring):
    """Makes longitudes continuous for outlines that cross the date line."""
    out, off = [ring[0]], 0
    for (px, _), (x, y) in zip(ring, ring[1:]):
        if x - px > 180: off -= 360
        elif x - px < -180: off += 360
        out.append((x + off, y))
    if sum(p[0] for p in out) / len(out) < -180: out = [(x + 360, y) for x, y in out]
    return out


def load(path, key):
    topo = json.load(open(path))
    (sx, sy), (tx, ty) = topo["transform"]["scale"], topo["transform"]["translate"]
    arcs = []
    for a in topo["arcs"]:
        x = y = 0
        pts = []
        for dx, dy in a:
            x += dx; y += dy
            pts.append((x * sx + tx, y * sy + ty))
        arcs.append(pts)

    def ring(ids):
        out = []
        for i in ids:
            pts = arcs[i] if i >= 0 else arcs[~i][::-1]
            out += pts[1:] if out else pts
        return out

    shapes = {}
    for g in topo["objects"][key]["geometries"]:
        polys = [g["arcs"]] if g["type"] == "Polygon" else g.get("arcs", [])
        shapes[g["properties"]["name"]] = [[unwrap(ring(r)) for r in p] for p in polys]
    if "France" in shapes:  # French Guiana plays as part of South America
        shapes["French Guiana"] = [p for p in shapes["France"] if max(x for x, _ in p[0]) < -50]
        shapes["France"] = [p for p in shapes["France"] if min(x for x, _ in p[0]) > -10]
    return shapes


# ---------------------------------------------------------------- projections

def gall(lon, lat):
    return R(lon) / math.sqrt(2), -(1 + math.sqrt(2) / 2) * math.tan(R(lat) / 2)


def albers(p1, p2, lat0, lon0):
    n = (math.sin(R(p1)) + math.sin(R(p2))) / 2
    c = math.cos(R(p1)) ** 2 + 2 * n * math.sin(R(p1))
    r0 = math.sqrt(c - 2 * n * math.sin(R(lat0))) / n

    def f(lon, lat):
        r = math.sqrt(c - 2 * n * math.sin(R(lat))) / n
        t = n * R(lon - lon0)
        return r * math.sin(t), -(r0 - r * math.cos(t))
    return f


# ---------------------------------------------------------------- map build

class Grid:
    def __init__(self, x0, y0, x1, y1):
        self.x0, self.y0 = x0, y0
        self.k = W / (x1 - x0)
        self.h = int((y1 - y0) * self.k) + 1
        self.rows = [[-1] * W for _ in range(self.h)]

    def to(self, p):
        return (p[0] - self.x0) * self.k, (p[1] - self.y0) * self.k

    def fill(self, rings, pick):
        rings = [[self.to(p) for p in r] for r in rings]
        ys = [p[1] for r in rings for p in r]
        for row in range(max(0, int(min(ys))), min(self.h, int(max(ys)) + 1)):
            yc = row + 0.5
            xs = []
            for r in rings:
                for (ax, ay), (bx, by) in zip(r, r[1:] + r[:1]):
                    if (ay > yc) != (by > yc):
                        xs.append(ax + (bx - ax) * (yc - ay) / (by - ay))
            xs.sort()
            for a, b in zip(xs[::2], xs[1::2]):
                for col in range(max(0, math.ceil(a - 0.5)), min(W, math.ceil(b - 0.5))):
                    self.rows[row][col] = pick(col, row)


def components(rows, h):
    seen = [[False] * W for _ in range(h)]
    out = []
    for y in range(h):
        for x in range(W):
            v = rows[y][x]
            if v < 0 or seen[y][x]:
                continue
            seen[y][x] = True
            stack, cells = [(x, y)], []
            while stack:
                cx, cy = stack.pop()
                cells.append((cx, cy))
                for nx, ny in ((cx + 1, cy), (cx - 1, cy), (cx, cy + 1), (cx, cy - 1)):
                    if 0 <= nx < W and 0 <= ny < h and not seen[ny][nx] and rows[ny][nx] == v:
                        seen[ny][nx] = True
                        stack.append((nx, ny))
            out.append((v, cells))
    return out


def tidy(g, count, min_cells, names):
    """Drops specks: small islands become sea, enclaves join the neighbour they touch most."""
    comps = components(g.rows, g.h)
    biggest = {}
    for v, cells in comps:
        if len(cells) > len(biggest.get(v, [])):
            biggest[v] = cells
    for i in range(count):
        assert i in biggest, f"{names[i]} has no land"
    for v, cells in comps:
        if cells is biggest[v] or len(cells) >= min_cells:
            continue
        near = {}
        for x, y in cells:
            for nx, ny in ((x + 1, y), (x - 1, y), (x, y + 1), (x, y - 1)):
                if 0 <= nx < W and 0 <= ny < g.h and g.rows[ny][nx] not in (v, -1):
                    near[g.rows[ny][nx]] = near.get(g.rows[ny][nx], 0) + 1
        to = max(near, key=near.get) if near else -1
        for x, y in cells:
            g.rows[y][x] = to
    return biggest


def centres(g, biggest, count):
    """Badge position: well inside the largest piece, as near its middle as the clearance allows."""
    INF = 10 ** 6
    d = [[INF] * W for _ in range(g.h)]
    def lab(x, y): return g.rows[y][x] if 0 <= x < W and 0 <= y < g.h else -2
    for y in range(g.h):
        for x in range(W):
            v = g.rows[y][x]
            if v < 0 or any(lab(*n) != v for n in ((x + 1, y), (x - 1, y), (x, y + 1), (x, y - 1))):
                d[y][x] = 0
    for y in range(1, g.h):
        for x in range(1, W - 1):
            d[y][x] = min(d[y][x], d[y-1][x] + 3, d[y][x-1] + 3, d[y-1][x-1] + 4, d[y-1][x+1] + 4)
    for y in range(g.h - 2, -1, -1):
        for x in range(W - 2, 0, -1):
            d[y][x] = min(d[y][x], d[y+1][x] + 3, d[y][x+1] + 3, d[y+1][x+1] + 4, d[y+1][x-1] + 4)
    out, info = [], []
    for i in range(count):
        cells = [c for c in biggest[i] if g.rows[c[1]][c[0]] == i]
        mx = sum(c[0] for c in cells) / len(cells)
        my = sum(c[1] for c in cells) / len(cells)
        base = [(min(d[y][x] / 3, 26) - 0.12 * math.hypot(x - mx, y - my), (x, y)) for x, y in cells]
        info.append(base)
        out.append(max(base)[1])
    want = 72  # cells between badges before they start pushing each other apart
    for _ in range(6):
        for i in range(count):
            near = [q for j, q in enumerate(out) if j != i and math.dist(q, out[i]) < want * 2.5]
            if not near or min(math.dist(q, out[i]) for q in near) >= want: continue
            out[i] = max((b - 0.9 * max(0, want - min(math.dist(q, c) for q in near)), c)
                         for b, c in info[i] if d[c[1]][c[0]] >= 12 or b == max(info[i])[0])[1]
    return out


def trace(g):
    """Border polylines as (points, left label, right label), split where three or more areas meet."""
    def lab(x, y): return g.rows[y][x] if 0 <= x < W and 0 <= y < g.h else -1
    nxt = {}
    def add(a, b, l, r): nxt.setdefault(a, []).append((b, l, r)); nxt.setdefault(b, []).append((a, r, l))
    for y in range(g.h + 1):
        for x in range(W + 1):
            up, here, left = lab(x, y - 1), lab(x, y), lab(x - 1, y)
            if up != here: add((x, y), (x + 1, y), up, here)
            if left != here: add((x, y), (x, y + 1), here, left)
    used, arcs = set(), []
    def walk(a, step):
        b, l, r = step
        pts = [a, b]
        used.add((a, b)); used.add((b, a))
        while len(nxt[b]) == 2 and b != a:
            c = next((s for s in nxt[b] if s[0] != pts[-2]), None)
            if c is None or (b, c[0]) in used: break
            used.add((b, c[0])); used.add((c[0], b))
            b = c[0]; pts.append(b)
        arcs.append((pts, l, r))
    nodes = [p for p in nxt if len(nxt[p]) != 2]
    for group in (nodes, list(nxt)):
        for p in group:
            for s in nxt[p]:
                if (p, s[0]) not in used: walk(p, s)
    return arcs


def smooth(pts, passes=6):
    closed = pts[0] == pts[-1]
    for _ in range(passes):
        if closed:
            p = pts[:-1]
            n = len(p)
            p = [((p[i-1][0] + 2 * p[i][0] + p[(i+1) % n][0]) / 4, (p[i-1][1] + 2 * p[i][1] + p[(i+1) % n][1]) / 4) for i in range(n)]
            pts = p + [p[0]]
        else:
            pts = [pts[0]] + [((a[0] + 2 * b[0] + c[0]) / 4, (a[1] + 2 * b[1] + c[1]) / 4) for a, b, c in zip(pts, pts[1:], pts[2:])] + [pts[-1]]
    return pts


def simplify(pts, tol):
    if pts[0] == pts[-1] and len(pts) > 4:
        far = max(range(len(pts)), key=lambda i: math.dist(pts[i], pts[0]))
        return simplify(pts[:far + 1], tol)[:-1] + simplify(pts[far:], tol)
    keep = {0, len(pts) - 1}
    stack = [(0, len(pts) - 1)]
    while stack:
        a, b = stack.pop()
        (ax, ay), (bx, by) = pts[a], pts[b]
        L = math.dist(pts[a], pts[b]) or 1e-9
        best, bi = tol, -1
        for i in range(a + 1, b):
            dd = abs((bx - ax) * (ay - pts[i][1]) - (ax - pts[i][0]) * (by - ay)) / L
            if dd > best: best, bi = dd, i
        if bi >= 0:
            keep.add(bi); stack += [(a, bi), (bi, b)]
    return [pts[i] for i in sorted(keep)]


def rings_of(arcs, i):
    segs = [p for p, l, r in arcs if l == i] + [p[::-1] for p, l, r in arcs if r == i]
    out = []
    while segs:
        ring = segs.pop()
        while ring[0] != ring[-1]:
            j = next(j for j, s in enumerate(segs) if s[0] == ring[-1])
            ring = ring + segs.pop(j)[1:]
        if len(ring) > 3: out.append(ring[:-1])
    return out


def build(mid, shapes, regions, links, project, ring_shift, extent, labels, min_cells, outdir, svgdir,
          splits={}, patches=(), insets={}, wraps=(), vias={}):
    names, cont, group = [], [], {}
    for ci, (_, terrs) in enumerate(regions.items()):
        for t, members in terrs.items():
            for m in members: group.setdefault(m, []).append(len(names))
            names.append(t); cont.append(ci)
    g = Grid(*extent)
    seeds = {}
    for m, ids in group.items():
        base = m.split("/")[0]
        if "/" in m:
            seeds.setdefault(base, []).append((ids[0], g.to(project(*splits[m]))))
    for base in {m.split("/")[0] for m in group}:
        assert base in shapes, base
        proj = insets.get(base, project)
        def pick(x, y, base=base):
            if base not in seeds: return group[base][0]
            # wobble the split lines so they look like natural borders, not ruler cuts
            wx = x + 5 * math.sin(y / 11) + 3 * math.sin(y / 5 + 1)
            wy = y + 5 * math.sin(x / 12) + 3 * math.sin(x / 5.5 + 2)
            return min(seeds[base], key=lambda s: (s[1][0] - wx) ** 2 + (s[1][1] - wy) ** 2)[0]
        for poly in shapes[base]:
            g.fill([[proj(*p) for p in ring_shift(base, r)] for r in poly], pick)
    for (lon0, lat0, lon1, lat1), frm, to in patches:
        (ax, ay), (bx, by) = g.to(project(lon0, lat1)), g.to(project(lon1, lat0))
        for y in range(int(ay), int(by)):
            for x in range(int(ax), int(bx)):
                if g.rows[y][x] == names.index(frm): g.rows[y][x] = names.index(to)

    biggest = tidy(g, len(names), min_cells, names)
    mids = centres(g, biggest, len(names))
    raw = trace(g)
    touch = {}
    for p, l, r in raw:
        if l >= 0 and r >= 0: touch[(min(l, r), max(l, r))] = touch.get((min(l, r), max(l, r)), 0) + len(p) - 1
    adj = sorted(k for k, n in touch.items() if n >= 5)
    arcs = [(simplify(smooth(p), 0.9), l, r) for p, l, r in raw]

    u = lambda v: f"{v / 2:.1f}".removesuffix(".0")
    pl = lambda ps: " ".join(f"{u(x)},{u(y)}" for x, y in ps)
    lines = []
    for c in regions:
        x, y = g.to(project(*labels[c]))
        lines.append(f"C|{c}|{u(x)},{u(y)}")
    for i, t in enumerate(names):
        cx, cy = mids[i]
        lines.append(f"T|{t}|{cont[i]}|{u(cx + .5)},{u(cy + .5)}|" + ";".join(pl(r) for r in rings_of(arcs, i)))
    for p, l, r in arcs:
        if len(p) < 2: continue
        lines.append(("I|" if l >= 0 and r >= 0 and cont[l] == cont[r] else "O|") + pl(p))
    lines += [f"A|{a}|{b}" for a, b in adj]
    sea = [tuple(sorted((names.index(a), names.index(b)))) for a, b in links]
    dup = [f"{names[a]}–{names[b]}" for a, b in sea if (a, b) in adj]
    route = {tuple(sorted((names.index(a), names.index(b)))): v for (a, b), v in vias.items()}
    lines += [f"S|{a}|{b}|" + " ".join(f"{x},{y}" for x, y in route.get((a, b), [])) for a, b in sea if (a, b) not in adj]
    wr = [(names.index(a), names.index(b)) for a, b in wraps]  # (leaves by the left edge, by the right edge)
    lines += [f"W|{a}|{b}" for a, b in wr]
    open(os.path.join(outdir, mid + ".txt"), "w").write("\n".join(lines) + "\n")

    near = sorted((math.dist(mids[a], mids[b]) / 2, names[a], names[b]) for a in range(len(names)) for b in range(a))[:8]
    alladj = set(adj) | set(sea) | set(wr)
    alone = [n for i, n in enumerate(names) if not any(i in e for e in alladj)]
    print(f"{mid}: {len(names)} territories, height {g.h // 2}, land borders already covering: {dup}, isolated: {alone}")
    print("   closest:", ", ".join(f"{a}/{b} {d:.0f}" for d, a, b in near))
    if svgdir:
        cols = ["#9CB380", "#C9A66B", "#B98A7A", "#8FA9B8", "#B3A2C4", "#CFC07A", "#86B2A2", "#C79A9A", "#A8B8D8"]
        s = [f"<svg xmlns='http://www.w3.org/2000/svg' viewBox='0 0 1000 1000' width='1600' height='1600'><rect width='1000' height='1000' fill='#123354'/>"]
        P = lambda r: "M" + "L".join(f"{x/2:.1f} {y/2:.1f}" for x, y in r)
        for a, b in sea:
            (ax, ay), (bx, by) = mids[a], mids[b]
            mid_pts = "".join(f"L{x} {y}" for x, y in route.get((a, b), []))
            s.append(f"<path d='M{ax/2} {ay/2}{mid_pts}L{bx/2} {by/2}' fill='none' stroke='white' stroke-dasharray='4 3'/>")
        for a, b in wr:
            y = (mids[a][1] + mids[b][1]) / 4
            s.append(f"<path d='M{mids[a][0]/2} {mids[a][1]/2}L0 {y}M{mids[b][0]/2} {mids[b][1]/2}L1000 {y}' stroke='white' stroke-dasharray='4 3'/>")
        for i in range(len(names)):
            s.append(f"<path fill-rule='evenodd' fill='{cols[cont[i] % 9]}' d='{''.join(P(r) + 'Z' for r in rings_of(arcs, i))}'/>")
        for p, l, r in arcs:
            inner = l >= 0 and r >= 0 and cont[l] == cont[r]
            s.append(f"<path fill='none' stroke='#0B1420' stroke-width='{0.7 if inner else 1.5}' d='{P(p)}'/>")
        for i, n in enumerate(names):
            x, y = mids[i]
            s.append(f"<circle cx='{x/2}' cy='{y/2}' r='2'/><text x='{x/2}' y='{y/2 + 9}' font-size='8' font-family='Helvetica' text-anchor='middle'>{n.replace("&", "&amp;")}</text>")
        for c in regions:
            x, y = g.to(project(*labels[c]))
            s.append(f"<text x='{x/2}' y='{y/2}' font-size='11' font-weight='bold' fill='#E8C46A' font-family='Helvetica' text-anchor='middle'>{c.replace("&", "&amp;")}</text>")
        open(os.path.join(svgdir, mid + ".svg"), "w").write("".join(s) + "</svg>")


# ---------------------------------------------------------------- the maps

SPLITS = {
    "Canada/yukon": (-128, 62), "Canada/arctic": (-92, 74), "Canada/prairie": (-107, 56), "Canada/hudson": (-88, 51), "Canada/labrador": (-69, 53),
    "United States of America/alaska": (-150, 64), "United States of America/rockies": (-114, 40),
    "United States of America/plains": (-98, 39), "United States of America/atlantic": (-80, 38),
    "Brazil/amazon": (-61, -5), "Brazil/bahia": (-43, -11), "Brazil/south": (-52, -24),
    "Argentina/pampas": (-62, -30), "Argentina/patagonia": (-69, -44), "Chile/north": (-70, -26), "Chile/south": (-72, -44),
    "Russia/volga": (42, 56), "Russia/ob": (70, 62), "Russia/taiga": (97, 62), "Russia/lena": (124, 66),
    "Russia/amur": (127, 54), "Russia/bering": (160, 64),
    "China/tibet": (88, 34), "China/yellow": (109, 36), "China/south": (111, 27), "China/manchuria": (123, 45),
    "India/north": (80, 26), "India/deccan": (77, 17),
    "Indonesia/sunda": (105, -4), "Indonesia/borneo": (114, -1), "Indonesia/spice": (123, -3), "Indonesia/papua": (138, -4),
    "Malaysia/west": (102, 4), "Malaysia/east": (114, 4),
    "Australia/west": (121, -26), "Australia/east": (145, -27),
}

EARTH = {
    "North America": {
        "Klondike": ["United States of America/alaska", "Canada/yukon"],
        "Arctic Isles": ["Canada/arctic"],
        "Prairies": ["Canada/prairie"],
        "Hudson Bay": ["Canada/hudson"],
        "Labrador": ["Canada/labrador"],
        "Kalaallit": ["Greenland"],
        "Rocky Mountains": ["United States of America/rockies"],
        "Great Plains": ["United States of America/plains"],
        "Atlantic Coast": ["United States of America/atlantic"],
    },
    "Latin America": {
        "Mesoamerica": ["Mexico", "Guatemala", "Belize", "Honduras", "El Salvador", "Nicaragua", "Costa Rica", "Panama"],
        "Caribbean": ["Cuba", "Haiti", "Dominican Rep.", "Jamaica", "Puerto Rico", "Bahamas"],
        "Orinoco": ["Colombia", "Venezuela", "Ecuador", "Guyana", "Suriname", "French Guiana"],
        "Andes": ["Peru", "Bolivia", "Chile/north"],
        "Amazonia": ["Brazil/amazon"],
        "Bahia": ["Brazil/bahia"],
        "La Plata": ["Argentina/pampas", "Uruguay", "Paraguay", "Brazil/south"],
        "Patagonia": ["Argentina/patagonia", "Chile/south"],
    },
    "Europe": {
        "British Isles": ["United Kingdom", "Ireland"],
        "Nordics": ["Norway", "Sweden", "Finland", "Denmark", "Iceland"],
        "Iberia": ["Spain", "Portugal"],
        "France": ["France", "Belgium", "Luxembourg", "Netherlands"],
        "Alps & Rhine": ["Germany", "Switzerland", "Austria", "Czechia", "Liechtenstein", "Slovenia"],
        "Italy": ["Italy"],
        "Balkans": ["Greece", "Albania", "Macedonia", "Kosovo", "Montenegro", "Serbia", "Bosnia and Herz.", "Croatia", "Bulgaria", "Romania", "Hungary", "Slovakia"],
        "Baltic & Dnieper": ["Poland", "Lithuania", "Latvia", "Estonia", "Belarus", "Ukraine", "Moldova"],
    },
    "Africa": {
        "Maghreb": ["Morocco", "W. Sahara", "Algeria", "Tunisia"],
        "Nile & Libya": ["Libya", "Egypt"],
        "Sahel": ["Mauritania", "Mali", "Niger", "Chad", "Burkina Faso"],
        "Guinea Coast": ["Senegal", "Gambia", "Guinea-Bissau", "Guinea", "Sierra Leone", "Liberia", "Côte d'Ivoire", "Ghana", "Togo", "Benin", "Nigeria"],
        "Horn of Africa": ["Sudan", "S. Sudan", "Eritrea", "Ethiopia", "Djibouti", "Somalia", "Somaliland"],
        "Congo Basin": ["Cameroon", "Central African Rep.", "Eq. Guinea", "Gabon", "Congo", "Dem. Rep. Congo"],
        "Serengeti": ["Kenya", "Uganda", "Rwanda", "Burundi", "Tanzania"],
        "Zambezi": ["Angola", "Zambia", "Malawi", "Mozambique", "Zimbabwe"],
        "Kalahari": ["Namibia", "Botswana", "South Africa", "Lesotho", "eSwatini"],
        "Malagasy": ["Madagascar"],
    },
    "Middle East": {
        "Anatolia": ["Turkey", "Georgia", "Armenia", "Azerbaijan", "Cyprus", "N. Cyprus"],
        "Mesopotamia": ["Syria", "Iraq", "Lebanon", "Israel", "Palestine", "Jordan", "Kuwait"],
        "Arabia": ["Saudi Arabia", "Yemen", "Oman", "United Arab Emirates", "Qatar"],
        "Persia": ["Iran"],
    },
    "Northern Asia": {
        "Volga": ["Russia/volga"],
        "Ob Valley": ["Russia/ob"],
        "Taiga": ["Russia/taiga"],
        "Lena Valley": ["Russia/lena"],
        "Amur": ["Russia/amur"],
        "Bering Coast": ["Russia/bering"],
        "Kazakh Steppe": ["Kazakhstan"],
        "Silk Road": ["Uzbekistan", "Turkmenistan", "Kyrgyzstan", "Tajikistan"],
    },
    "South & East Asia": {
        "Indus": ["Afghanistan", "Pakistan"],
        "Ganges": ["India/north", "Nepal", "Bhutan", "Bangladesh"],
        "Deccan": ["India/deccan", "Sri Lanka"],
        "Tibetan Plateau": ["China/tibet"],
        "Gobi": ["Mongolia"],
        "Manchuria": ["China/manchuria"],
        "Yellow River": ["China/yellow"],
        "Pearl River": ["China/south", "Taiwan"],
        "Korea": ["North Korea", "South Korea"],
        "Nippon": ["Japan"],
        "Mekong": ["Myanmar", "Thailand", "Laos", "Cambodia", "Vietnam"],
    },
    "Oceania": {
        "Sunda": ["Indonesia/sunda", "Malaysia/west", "Singapore"],
        "Borneo": ["Indonesia/borneo", "Malaysia/east", "Brunei"],
        "Spice Islands": ["Indonesia/spice", "Timor-Leste"],
        "Philippines": ["Philippines"],
        "Papua": ["Indonesia/papua", "Papua New Guinea"],
        "Outback": ["Australia/west"],
        "Murray River": ["Australia/east"],
        "Aotearoa": ["New Zealand"],
    },
}
EARTH_LINKS = [
    ("Arctic Isles", "Kalaallit"), ("Labrador", "Kalaallit"), ("Arctic Isles", "Hudson Bay"), ("Arctic Isles", "Prairies"),
    ("Kalaallit", "Nordics"), ("Atlantic Coast", "Caribbean"), ("Caribbean", "Mesoamerica"), ("Caribbean", "Orinoco"),
    ("Mesoamerica", "Orinoco"), ("Bahia", "Guinea Coast"),
    ("British Isles", "Nordics"), ("British Isles", "France"), ("Iberia", "Maghreb"), ("Italy", "Maghreb"), ("Italy", "Balkans"),
    ("Balkans", "Anatolia"), ("Nordics", "Alps & Rhine"), ("Nile & Libya", "Mesopotamia"), ("Horn of Africa", "Arabia"),
    ("Malagasy", "Zambezi"), ("Malagasy", "Serengeti"), ("Arabia", "Persia"), ("Persia", "Mesopotamia"),
    ("Nippon", "Korea"), ("Nippon", "Amur"), ("Mekong", "Sunda"), ("Sunda", "Borneo"), ("Borneo", "Spice Islands"), ("Borneo", "Philippines"),
    ("Pearl River", "Philippines"), ("Spice Islands", "Papua"), ("Spice Islands", "Outback"), ("Papua", "Murray River"), ("Murray River", "Aotearoa"),
]
EARTH_LABELS = {
    "North America": (-139, 21), "Latin America": (-112, -15), "Europe": (-37, 49), "Africa": (-15, -10), "Middle East": (70, -4),
    "Northern Asia": (122, 80), "South & East Asia": (158, 20), "Oceania": (100, -41),
}

PACIFIC = {
    "Europe": {
        "Atlantic Europe": ["United Kingdom", "Ireland", "France", "Belgium", "Netherlands", "Luxembourg", "Spain", "Portugal"],
        "Baltic Sea": ["Norway", "Sweden", "Finland", "Denmark"],
        "Mediterranean": ["Italy", "Greece", "Albania", "Macedonia", "Kosovo", "Montenegro", "Serbia", "Bosnia and Herz.", "Croatia", "Slovenia", "Bulgaria"],
        "Danube & Vistula": ["Germany", "Switzerland", "Austria", "Czechia", "Slovakia", "Hungary", "Poland", "Lithuania", "Latvia", "Estonia", "Belarus", "Ukraine", "Moldova", "Romania"],
    },
    "Africa": {
        "Sahara": ["Morocco", "W. Sahara", "Algeria", "Tunisia", "Libya", "Egypt"],
        "Niger River": ["Mauritania", "Mali", "Niger", "Chad", "Burkina Faso", "Senegal", "Gambia", "Guinea-Bissau", "Guinea", "Sierra Leone", "Liberia", "Côte d'Ivoire", "Ghana", "Togo", "Benin", "Nigeria"],
        "Rift Valley": ["Sudan", "S. Sudan", "Eritrea", "Ethiopia", "Djibouti", "Somalia", "Somaliland", "Kenya", "Uganda", "Rwanda", "Burundi", "Tanzania"],
        "Equatorial Forest": ["Cameroon", "Central African Rep.", "Eq. Guinea", "Gabon", "Congo", "Dem. Rep. Congo", "Angola"],
        "Cape": ["Namibia", "Botswana", "South Africa", "Lesotho", "eSwatini", "Zambia", "Malawi", "Mozambique", "Zimbabwe", "Madagascar"],
    },
    "Near East": {
        "Fertile Crescent": ["Turkey", "Georgia", "Armenia", "Azerbaijan", "Cyprus", "N. Cyprus", "Syria", "Iraq", "Lebanon", "Israel", "Palestine", "Jordan", "Kuwait"],
        "Empty Quarter": ["Saudi Arabia", "Yemen", "Oman", "United Arab Emirates", "Qatar"],
        "Iranian Plateau": ["Iran", "Afghanistan", "Pakistan"],
    },
    "Northern Lands": {
        "Volga & Urals": ["Russia/volga", "Russia/ob"],
        "Siberia": ["Russia/taiga", "Russia/lena"],
        "Okhotsk Coast": ["Russia/amur", "Russia/bering"],
        "The Steppe": ["Kazakhstan", "Uzbekistan", "Turkmenistan", "Kyrgyzstan", "Tajikistan"],
    },
    "Monsoon Asia": {
        "Bharat": ["India/north", "India/deccan", "Nepal", "Bhutan", "Bangladesh", "Sri Lanka"],
        "Roof of the World": ["China/tibet"],
        "Northern Marches": ["Mongolia", "China/manchuria"],
        "Two Rivers": ["China/yellow", "China/south", "Taiwan"],
        "Sea of Japan": ["Japan", "North Korea", "South Korea"],
        "Golden Peninsula": ["Myanmar", "Thailand", "Laos", "Cambodia", "Vietnam"],
    },
    "Southern Seas": {
        "Spice Route": ["Indonesia/sunda", "Indonesia/borneo", "Indonesia/spice", "Malaysia/west", "Malaysia/east", "Brunei", "Singapore", "Timor-Leste"],
        "Coral Triangle": ["Philippines"],
        "Highlands": ["Indonesia/papua", "Papua New Guinea"],
        "Western Desert": ["Australia/west"],
        "Great Barrier": ["Australia/east"],
        "Long White Cloud": ["New Zealand"],
    },
    "North America": {
        "Gold Rush Country": ["United States of America/alaska", "Canada/yukon"],
        "Northern Shield": ["Canada/arctic", "Canada/prairie", "Canada/hudson", "Canada/labrador"],
        "Ice Cap": ["Greenland"],
        "Pacific Slope": ["United States of America/rockies"],
        "Mississippi": ["United States of America/plains", "United States of America/atlantic"],
        "Sierra Madre": ["Mexico", "Guatemala", "Belize", "Honduras", "El Salvador", "Nicaragua", "Costa Rica", "Panama"],
    },
    "South America": {
        "Spanish Main": ["Colombia", "Venezuela", "Ecuador", "Guyana", "Suriname", "French Guiana"],
        "Rainforest": ["Brazil/amazon", "Brazil/bahia", "Brazil/south"],
        "Altiplano": ["Peru", "Bolivia", "Chile/north"],
        "Gaucho Lands": ["Argentina/pampas", "Argentina/patagonia", "Chile/south", "Uruguay", "Paraguay"],
    },
}
PACIFIC_LINKS = [
    ("Okhotsk Coast", "Gold Rush Country"), ("Northern Shield", "Ice Cap"), ("Sea of Japan", "Okhotsk Coast"), ("Sea of Japan", "Pacific Slope"),
    ("Sea of Japan", "Northern Marches"), ("Two Rivers", "Coral Triangle"), ("Coral Triangle", "Spice Route"),
    ("Golden Peninsula", "Spice Route"), ("Spice Route", "Highlands"), ("Spice Route", "Western Desert"), ("Highlands", "Great Barrier"),
    ("Great Barrier", "Long White Cloud"), ("Long White Cloud", "Gaucho Lands"), ("Sierra Madre", "Spanish Main"),
    ("Atlantic Europe", "Sahara"), ("Atlantic Europe", "Baltic Sea"), ("Mediterranean", "Sahara"), ("Mediterranean", "Fertile Crescent"),
    ("Baltic Sea", "Danube & Vistula"), ("Sahara", "Fertile Crescent"), ("Rift Valley", "Empty Quarter"), ("Bharat", "Empty Quarter"), ("Empty Quarter", "Iranian Plateau"),
]
PACIFIC_LABELS = {
    "Europe": (0, 74), "Africa": (-4, -12), "Near East": (69, -4), "Northern Lands": (122, 80), "Monsoon Asia": (158, 20),
    "Southern Seas": (100, -41), "North America": (207, 45), "South America": (252, -14),
}

one = lambda *names: {n: [n] for n in names}
USA = {
    "Pacific": one("Washington", "Oregon", "California", "Nevada", "Alaska", "Hawaii"),
    "Mountain West": one("Idaho", "Montana", "Wyoming", "Utah", "Colorado"),
    "Southwest": one("Arizona", "New Mexico", "Texas", "Oklahoma"),
    "Heartland": one("North Dakota", "South Dakota", "Nebraska", "Kansas", "Minnesota", "Iowa", "Missouri"),
    "Great Lakes": one("Wisconsin", "Illinois", "Indiana", "Michigan", "Ohio"),
    "Deep South": one("Arkansas", "Louisiana", "Mississippi", "Alabama", "Tennessee", "Kentucky"),
    "Southeast": one("Florida", "Georgia", "South Carolina", "North Carolina", "Virginia", "West Virginia"),
    "Northeast": {
        "Maine": ["Maine"], "Vermont & N.H.": ["Vermont", "New Hampshire"], "Mass., Conn. & R.I.": ["Massachusetts", "Connecticut", "Rhode Island"],
        "New York": ["New York"], "Pennsylvania": ["Pennsylvania"], "New Jersey": ["New Jersey"],
        "Maryland & Del.": ["Maryland", "Delaware", "District of Columbia"],
    },
}
USA_LINKS = [("Washington", "Alaska"), ("Alaska", "Hawaii"), ("California", "Hawaii")]
USA_LABELS = {
    "Pacific": (-112.3, 29.6), "Mountain West": (-111, 50.2), "Southwest": (-92.6, 25.8), "Heartland": (-97.5, 50),
    "Great Lakes": (-85.2, 48.6), "Deep South": (-90, 27.8), "Southeast": (-75.8, 31.5), "Northeast": (-76, 46.3),
}


def main():
    data = sys.argv[1]
    svg = sys.argv[2] if len(sys.argv) > 2 else None
    out = os.path.join(os.path.dirname(os.path.abspath(__file__)), "../app/src/main/resources/maps")
    world = load(os.path.join(data, "countries-50m.json"), "countries")
    states = load(os.path.join(data, "states-10m.json"), "states")

    def atlantic(_, r): return [(x + 360, y) for x, y in r] if max(p[0] for p in r) < -168.9 else r
    def pacific(name, r): return [(x + 360, y) for x, y in r] if name == "Greenland" or max(p[0] for p in r) < -26 else r
    def box(p, lon0, lat1, lon1, lat0): return (*p(lon0, lat1), *p(lon1, lat0))
    # Keep Crimea with the rest of its landmass rather than as a detached speck of the Volga territory.
    crimea = (32.3, 44.2, 36.65, 46.2)

    build("earth", world, EARTH, EARTH_LINKS, gall, atlantic, box(gall, -170, 84, 192, -56.5), EARTH_LABELS, 150, out, svg,
          SPLITS, [(crimea, "Volga", "Baltic & Dnieper")], wraps=[("Klondike", "Bering Coast")])
    build("pacific_world", world, PACIFIC, PACIFIC_LINKS, gall, pacific, box(gall, -25, 84, 351, -56.5), PACIFIC_LABELS, 150, out, svg,
          {k: (v[0] + 360 if v[0] < -26 else v[0], v[1]) for k, v in SPLITS.items()}, [(crimea, "Volga & Urals", "Danube & Vistula")],
          wraps=[("Baltic Sea", "Ice Cap"), ("Niger River", "Rainforest")])

    usa = albers(29.5, 45.5, 37.5, -96)
    ak, hi = albers(55, 65, 50, -154), albers(8, 18, 3, -157)
    def alaska(lon, lat):
        x, y = ak(lon, lat); return x * 0.36 - 0.345, y * 0.36 + 0.262
    def hawaii(lon, lat):
        x, y = hi(lon, lat); return x * 1.25 - 0.175, y * 1.25 + 0.545
    def wrap(name, r): return [(x - 360 if x > 0 else x, y) for x, y in r]
    build("usa", states, USA, USA_LINKS, usa, wrap, (-0.425, -0.255, 0.385, 0.285), USA_LABELS, 60, out, svg,
          insets={"Alaska": alaska, "Hawaii": hawaii},
          vias={("Washington", "Alaska"): [(52, 100), (46, 400)], ("California", "Hawaii"): [(112, 412)]})


main()

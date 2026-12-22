package com.lysinger.conquest.game

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

data class Pt(val x: Float, val y: Float) {
    fun dist(o: Pt): Float = hypot(x - o.x, y - o.y)
}

/** A route over water. [via] bends it around land; a [wraps] route leaves the left edge at [a] and returns on the right at [b]. */
data class SeaLink(val a: Int, val b: Int, val via: List<Pt> = emptyList(), val wraps: Boolean = false)

data class Bounds(val minX: Float, val minY: Float, val maxX: Float, val maxY: Float) {
    val width get() = maxX - minX
    val height get() = maxY - minY
}

/** A continent is drawn as an organic blob centred on (cx, cy) with radii (rx, ry). */
data class ContinentSpec(
    val name: String,
    val cx: Float,
    val cy: Float,
    val rx: Float,
    val ry: Float,
    val names: List<String>,
)

data class MapSpec(
    val id: String,
    val title: String,
    val blurb: String,
    val seed: Int,
    val continents: List<ContinentSpec>,
    /** Continent-name pairs joined by a sea route (between their closest territories). */
    val seaLinks: List<Pair<String, String>>,
)

data class Territory(
    val id: Int,
    val name: String,
    val continent: Int,
    /** Outlines (even-odd): one per island, plus any holes. */
    val rings: List<List<Pt>>,
    val center: Pt,
)

data class Continent(
    val id: Int,
    val name: String,
    val bonus: Int,
    val territories: List<Int>,
    val labelAt: Pt,
)

class GameMap(
    val id: String,
    val title: String,
    val blurb: String,
    val territories: List<Territory>,
    val continents: List<Continent>,
    val adjacency: List<Set<Int>>,
    val seaLinks: List<SeaLink>,
    /** Border lines: coasts and continent boundaries, then borders inside a continent. */
    val coast: List<List<Pt>>,
    val inner: List<List<Pt>>,
    val bounds: Bounds,
) {
    val size get() = territories.size

    /** Maps this wide are played in landscape. */
    val wide get() = bounds.width > bounds.height * 1.3f

    /** How far apart the more crowded territory centres are, in map units; badges are sized to fit. */
    val crowding: Float = territories
        .map { t -> territories.filter { it.id != t.id }.minOf { it.center.dist(t.center) } }
        .sorted().let { it[it.size / 10] }

    fun wrapLink(a: Int, b: Int) = seaLinks.firstOrNull { it.wraps && (it.a == a && it.b == b || it.a == b && it.b == a) }

    fun adjacent(a: Int, b: Int) = b in adjacency[a]

    /**
     * Territory whose badge (of radius [badge]) is under [p], else the one containing [p],
     * else the nearest one within [slop] map units of it.
     */
    fun hit(p: Pt, slop: Float = 0f, badge: Float = 0f): Int? {
        territories.minByOrNull { it.center.dist(p) }?.takeIf { it.center.dist(p) < badge }?.let { return it.id }
        territories.firstOrNull { inside(it, p) }?.let { return it.id }
        if (slop <= 0f) return null
        return territories.minByOrNull { it.center.dist(p) }?.takeIf { it.center.dist(p) < slop }?.id
    }

    companion object {
        fun inside(t: Territory, p: Pt) = t.rings.count { inside(it, p) } % 2 == 1

        fun inside(poly: List<Pt>, p: Pt): Boolean {
            var c = false
            var j = poly.size - 1
            for (i in poly.indices) {
                val a = poly[i]
                val b = poly[j]
                if ((a.y > p.y) != (b.y > p.y) &&
                    p.x < (b.x - a.x) * (p.y - a.y) / (b.y - a.y) + a.x
                ) c = !c
                j = i
            }
            return c
        }
    }
}

/**
 * Builds a playable map from a [MapSpec]: territory seeds are scattered inside each continent's blob,
 * a jittered field of "ocean" seeds surrounds them, and territory shapes are the Voronoi cells of the
 * land seeds. Borders (and therefore adjacency) fall out of the geometry, so what you see is what you can attack.
 */
object MapGen {
    private const val OCEAN_STEP = 40f
    private const val MARGIN = 90f

    private class Blob(val spec: ContinentSpec, rng: Random) {
        private val a = FloatArray(3) { listOf(0.10f, 0.07f, 0.035f)[it] * (0.6f + rng.nextFloat() * 0.8f) }
        private val p = FloatArray(3) { rng.nextFloat() * 2f * PI.toFloat() }
        private val k = intArrayOf(2, 3, 5)

        fun limit(theta: Float): Float {
            var r = 1f
            for (i in 0..2) r += a[i] * sin(k[i] * theta + p[i])
            return r
        }

        fun inside(pt: Pt, scale: Float): Boolean {
            val dx = (pt.x - spec.cx) / spec.rx
            val dy = (pt.y - spec.cy) / spec.ry
            return hypot(dx, dy) <= limit(atan2(dy, dx)) * scale
        }

        fun randomPoint(rng: Random, scale: Float): Pt {
            while (true) {
                val pt = Pt(
                    spec.cx + (rng.nextFloat() * 2 - 1) * spec.rx * 1.2f,
                    spec.cy + (rng.nextFloat() * 2 - 1) * spec.ry * 1.2f,
                )
                if (inside(pt, scale)) return pt
            }
        }

        val spacing: Float get() = sqrt(PI.toFloat() * spec.rx * spec.ry / spec.names.size)
    }

    fun build(spec: MapSpec): GameMap {
        val rng = Random(spec.seed)
        val blobs = spec.continents.map { Blob(it, rng) }

        // ---- land seeds: best-candidate sampling inside each blob
        val seeds = mutableListOf<Pt>()
        val seedContinent = mutableListOf<Int>()
        blobs.forEachIndexed { ci, blob ->
            val mine = mutableListOf<Pt>()
            repeat(blob.spec.names.size) {
                var best: Pt? = null
                var bestD = -1f
                repeat(60) {
                    val c = blob.randomPoint(rng, 0.74f)
                    val d = (mine + seeds).minOfOrNull { it.dist(c) } ?: 0f
                    if (d > bestD) { bestD = d; best = c }
                }
                mine += best!!
            }
            // a few Lloyd-style nudges toward even spacing
            repeat(4) {
                for (i in mine.indices) {
                    var fx = 0f
                    var fy = 0f
                    for (j in mine.indices) if (j != i) {
                        val d = mine[i].dist(mine[j]).coerceAtLeast(1f)
                        val push = (blob.spacing - d).coerceAtLeast(0f) / blob.spacing
                        fx += (mine[i].x - mine[j].x) / d * push * 10f
                        fy += (mine[i].y - mine[j].y) / d * push * 10f
                    }
                    val moved = Pt(mine[i].x + fx, mine[i].y + fy)
                    if (blob.inside(moved, 0.78f)) mine[i] = moved
                }
            }
            mine.forEach { seeds += it; seedContinent += ci }
        }
        val landCount = seeds.size

        // ---- ocean seeds: jittered grid, kept clear of every blob
        val minX = blobs.minOf { it.spec.cx - it.spec.rx * 1.3f } - MARGIN
        val maxX = blobs.maxOf { it.spec.cx + it.spec.rx * 1.3f } + MARGIN
        val minY = blobs.minOf { it.spec.cy - it.spec.ry * 1.3f } - MARGIN
        val maxY = blobs.maxOf { it.spec.cy + it.spec.ry * 1.3f } + MARGIN
        val all = seeds.toMutableList()
        var y = minY
        while (y <= maxY) {
            var x = minX
            while (x <= maxX) {
                val pt = Pt(
                    x + (rng.nextFloat() - 0.5f) * OCEAN_STEP * 0.7f,
                    y + (rng.nextFloat() - 0.5f) * OCEAN_STEP * 0.7f,
                )
                val nearLand = blobs.any { it.inside(pt, 1f) } ||
                    seeds.indices.any { seeds[it].dist(pt) < blobs[seedContinent[it]].spacing * 0.62f }
                if (!nearLand) all += pt
                x += OCEAN_STEP
            }
            y += OCEAN_STEP
        }

        // ---- Voronoi cells of the land seeds
        val rect = listOf(Pt(minX, minY), Pt(maxX, minY), Pt(maxX, maxY), Pt(minX, maxY))
        val polys = (0 until landCount).map { i ->
            var poly = rect
            val s = all[i]
            for (j in all.indices) {
                if (j == i || s.dist(all[j]) > 420f) continue
                poly = clip(poly, s, all[j])
                if (poly.isEmpty()) break
            }
            poly
        }

        // ---- adjacency and border edges from shared Voronoi edges
        val adj = List(landCount) { mutableSetOf<Int>() }
        val coast = mutableListOf<List<Pt>>()
        val inner = mutableListOf<List<Pt>>()
        for (i in 0 until landCount) {
            val poly = polys[i]
            for (e in poly.indices) {
                val p = poly[e]
                val q = poly[(e + 1) % poly.size]
                if (p.dist(q) < 0.5f) continue
                val other = (0 until landCount).firstOrNull { k ->
                    k != i && onBisector(p, all[i], all[k]) && onBisector(q, all[i], all[k])
                }
                when {
                    other == null -> coast.add(listOf(p, q))
                    else -> {
                        if (p.dist(q) > 4f) { adj[i] += other; adj[other] += i }
                        if (other > i) {
                            if (seedContinent[other] == seedContinent[i]) inner.add(listOf(p, q)) else coast.add(listOf(p, q))
                        }
                    }
                }
            }
        }

        val names = spec.continents.flatMap { it.names }
        val territories = (0 until landCount).map { i ->
            Territory(i, names[i], seedContinent[i], listOf(polys[i]), centroid(polys[i]))
        }

        // ---- sea routes between continents that don't already touch
        val links = mutableListOf<SeaLink>()
        for ((an, bn) in spec.seaLinks) {
            val ca = spec.continents.indexOfFirst { it.name == an }
            val cb = spec.continents.indexOfFirst { it.name == bn }
            require(ca >= 0 && cb >= 0) { "Unknown continent in sea link $an–$bn" }
            val ta = territories.filter { it.continent == ca }
            val tb = territories.filter { it.continent == cb }
            if (ta.any { a -> tb.any { b -> b.id in adj[a.id] } }) continue
            var best: Pair<Int, Int>? = null
            var bestD = Float.MAX_VALUE
            for (a in ta) for (b in tb) {
                val d = a.center.dist(b.center)
                if (d < bestD) { bestD = d; best = a.id to b.id }
            }
            val (a, b) = best!!
            adj[a] += b; adj[b] += a
            links += SeaLink(a, b)
        }

        // ---- continents and their bonuses
        val continents = spec.continents.mapIndexed { ci, c ->
            val ids = territories.filter { it.continent == ci }.map { it.id }
            val borders = ids.count { t -> adj[t].any { territories[it].continent != ci } }
            val top = ids.minOf { t -> polys[t].minOf { it.y } }
            val cx = ids.map { territories[it].center.x }.average().toFloat()
            Continent(ci, c.name, bonusFor(ids.size, borders), ids, Pt(cx, top - 14f))
        }

        val allPts = polys.flatten()
        val bounds = Bounds(
            allPts.minOf { it.x } - 24f,
            min(allPts.minOf { it.y }, continents.minOf { it.labelAt.y } - 16f) - 12f,
            allPts.maxOf { it.x } + 24f,
            allPts.maxOf { it.y } + 24f,
        )

        return GameMap(
            id = spec.id,
            title = spec.title,
            blurb = spec.blurb,
            territories = territories,
            continents = continents,
            adjacency = adj.map { it.toSet() },
            seaLinks = links,
            coast = coast,
            inner = inner,
            bounds = bounds,
        )
    }

    /** Classic-feeling bonus: bigger and harder-to-hold continents are worth more. */
    fun bonusFor(territories: Int, borders: Int): Int = max(1, (territories + borders) * 5 / 11)

    private fun onBisector(p: Pt, a: Pt, b: Pt) = abs(p.dist(a) - p.dist(b)) < 0.6f

    /** Sutherland–Hodgman: keep the half of [poly] closer to [s] than to [o]. */
    private fun clip(poly: List<Pt>, s: Pt, o: Pt): List<Pt> {
        val mx = (s.x + o.x) / 2.0
        val my = (s.y + o.y) / 2.0
        val nx = (o.x - s.x).toDouble()
        val ny = (o.y - s.y).toDouble()
        fun f(p: Pt) = (p.x - mx) * nx + (p.y - my) * ny
        val out = ArrayList<Pt>(poly.size + 2)
        for (i in poly.indices) {
            val a = poly[i]
            val b = poly[(i + 1) % poly.size]
            val fa = f(a)
            val fb = f(b)
            if (fa <= 0) out += a
            if ((fa < 0 && fb > 0) || (fa > 0 && fb < 0)) {
                val t = fa / (fa - fb)
                out += Pt((a.x + (b.x - a.x) * t).toFloat(), (a.y + (b.y - a.y) * t).toFloat())
            }
        }
        return out
    }

    private fun centroid(poly: List<Pt>): Pt {
        var a = 0.0
        var cx = 0.0
        var cy = 0.0
        for (i in poly.indices) {
            val p = poly[i]
            val q = poly[(i + 1) % poly.size]
            val cross = p.x.toDouble() * q.y - q.x.toDouble() * p.y
            a += cross
            cx += (p.x + q.x) * cross
            cy += (p.y + q.y) * cross
        }
        if (abs(a) < 1e-6) return poly.first()
        a /= 2
        return Pt((cx / (6 * a)).toFloat(), (cy / (6 * a)).toFloat())
    }

    /** Points on a ring, for laying out circular maps. */
    fun ring(cx: Float, cy: Float, r: Float, i: Int, n: Int, startDeg: Float = -90f): Pt {
        val t = (startDeg + 360f * i / n) * PI.toFloat() / 180f
        return Pt(cx + r * cos(t), cy + r * sin(t))
    }
}

package com.lysinger.conquest.game

/**
 * Reads the real-geography maps in resources/maps, written by tools/build_maps.py. One record per line:
 *
 *     C|name|labelX,labelY                     continent
 *     T|name|continent|x,y|ring;ring;...       territory, its badge position and outlines
 *     O|points   I|points                      outer (coast/continent) and inner border lines
 *     A|a|b                                    land border
 *     S|a|b|points                             sea route, optionally bent through points
 *     W|a|b                                    sea route off the left edge from a, back in at the right to b
 */
object MapFile {
    private fun pt(s: String): Pt = s.indexOf(',').let { Pt(s.substring(0, it).toFloat(), s.substring(it + 1).toFloat()) }
    private fun pts(s: String): List<Pt> = if (s.isEmpty()) emptyList() else s.split(' ').map(::pt)

    fun load(id: String, title: String, blurb: String): GameMap {
        val stream = requireNotNull(MapFile::class.java.getResourceAsStream("/maps/$id.txt")) { "Missing map $id" }
        val rows = stream.bufferedReader().useLines { lines -> lines.map { it.split('|') }.toList() }.groupBy { it[0] }
        fun of(k: String) = rows[k].orEmpty()

        val territories = of("T").mapIndexed { i, r ->
            Territory(i, r[1], r[2].toInt(), r[4].split(';').map(::pts), pt(r[3]))
        }
        val links = of("S").map { SeaLink(it[1].toInt(), it[2].toInt(), pts(it[3])) } +
            of("W").map { SeaLink(it[1].toInt(), it[2].toInt(), wraps = true) }
        val adj = List(territories.size) { mutableSetOf<Int>() }
        fun join(a: Int, b: Int) { adj[a] += b; adj[b] += a }
        of("A").forEach { join(it[1].toInt(), it[2].toInt()) }
        links.forEach { join(it.a, it.b) }

        val continents = of("C").mapIndexed { ci, r ->
            val ids = territories.filter { it.continent == ci }.map { it.id }
            val borders = ids.count { t -> adj[t].any { territories[it].continent != ci } }
            Continent(ci, r[1], MapGen.bonusFor(ids.size, borders), ids, pt(r[2]))
        }
        val all = territories.flatMap { it.rings.flatten() }
        return GameMap(
            id, title, blurb, territories, continents, adj, links,
            coast = of("O").map { pts(it[1]) },
            inner = of("I").map { pts(it[1]) },
            bounds = Bounds(all.minOf { it.x } - 10f, all.minOf { it.y } - 10f, all.maxOf { it.x } + 10f, all.maxOf { it.y } + 10f),
        )
    }
}

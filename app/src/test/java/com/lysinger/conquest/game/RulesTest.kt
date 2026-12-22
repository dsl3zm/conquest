package com.lysinger.conquest.game

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class MapsTest {
    @Test fun everyMapIsWellFormed() {
        for (m in Maps.all()) {
            assertEquals(m.title, m.continents.sumOf { it.territories.size }, m.size)
            m.territories.forEach { t ->
                assertTrue("${m.id}: ${t.name} has no shape", t.rings.isNotEmpty() && t.rings.all { it.size >= 3 })
                assertTrue("${m.id}: ${t.name} has no neighbours", m.adjacency[t.id].isNotEmpty())
                assertTrue("${m.id}: ${t.name} centre outside", GameMap.inside(t, t.center))
            }
            // adjacency is symmetric
            m.adjacency.forEachIndexed { a, nbs -> nbs.forEach { b -> assertTrue(a in m.adjacency[b]) } }
            // the whole map is reachable
            assertEquals("${m.id} disconnected", m.size, reach(m, 0) { true }.size)
            // each continent is connected by land
            m.continents.forEach { c ->
                val inC = { t: Int -> m.territories[t].continent == c.id }
                assertEquals("${m.id}: ${c.name} split", c.territories.size, reach(m, c.territories[0], inC).size)
                assertTrue(c.bonus >= 1)
            }
            assertEquals(m.size, m.territories.map { it.name }.toSet().size)
        }
    }

    private fun reach(m: GameMap, start: Int, ok: (Int) -> Boolean): Set<Int> {
        val seen = mutableSetOf(start)
        val q = ArrayDeque(listOf(start))
        while (q.isNotEmpty()) for (nb in m.adjacency[q.removeFirst()]) if (ok(nb) && seen.add(nb)) q += nb
        return seen
    }

    @Test fun hitTestFindsTerritories() {
        for (m in Maps.all()) m.territories.forEach { assertEquals(it.id, m.hit(it.center)) }
    }

    @Test fun realMapsBorderWhereTheyShould() {
        fun touch(m: GameMap, a: String, b: String) =
            m.adjacent(m.territories.first { it.name == a }.id, m.territories.first { it.name == b }.id)
        val usa = Maps.get("usa")
        assertTrue(touch(usa, "Texas", "Oklahoma"))
        assertTrue(touch(usa, "California", "Hawaii"))
        assertFalse("Four Corners states only meet at a point", touch(usa, "Arizona", "Colorado"))
        assertFalse(touch(usa, "Texas", "Kansas"))
        val earth = Maps.get("earth")
        assertTrue(touch(earth, "Klondike", "Bering Coast"))
        assertTrue(touch(earth, "Iberia", "France"))
        assertFalse(touch(earth, "Iberia", "Italy"))
        assertTrue(touch(Maps.get("pacific_world"), "Niger River", "Rainforest"))
    }
}

class RulesTest {
    private val map = Maps.get("twin_crowns")
    private val engine = Engine(map)

    private fun settings(n: Int = 2, claim: ClaimMode = ClaimMode.DRAFT) = Settings(
        mapId = map.id,
        seats = List(n) { Seat("P$it", it, Controller.CPU) },
        claimMode = claim,
    )

    @Test fun startingArmies() {
        assertEquals(40, Engine.startingArmies(2, 42))
        assertEquals(20, Engine.startingArmies(6, 42))
        assertTrue(Engine.startingArmies(6, 24) >= 24 / 6 + 3)
    }

    @Test fun cardSets() {
        val i = CardKind.INFANTRY; val c = CardKind.CAVALRY; val a = CardKind.ARTILLERY; val w = CardKind.WILD
        fun set(vararg k: CardKind) = k.mapIndexed { idx, kind -> Card(idx, kind) }
        assertTrue(Engine.isSet(set(i, i, i)))
        assertTrue(Engine.isSet(set(i, c, a)))
        assertTrue(Engine.isSet(set(i, i, w)))
        assertFalse(Engine.isSet(set(i, i, c)))
        assertEquals(10, Engine.fixedValue(set(i, c, w)))
        assertEquals(8, Engine.fixedValue(set(a, a, w)))
        assertEquals(listOf(4, 6, 8, 10, 12, 15, 20), (0..6).map { Engine.escalatingValue(it) })
    }

    @Test fun diceCompareHighestPairs() {
        repeat(200) {
            val (a, d, l) = Engine.rollBattle(3, 2, Random(it))
            assertEquals(2, l.first + l.second)
            assertEquals(a.sortedDescending(), a)
            val defWinsFirst = d[0] >= a[0]
            val defWinsSecond = d[1] >= a[1]
            assertEquals(listOf(defWinsFirst, defWinsSecond).count { w -> w }, l.first)
        }
    }

    @Test fun randomDealGivesEveryoneTerritories() {
        val g = engine.newGame(settings(3, ClaimMode.RANDOM), Random(1))
        assertEquals(Phase.PLACE, g.phase)
        assertTrue(g.owner.all { it in 0..2 })
        val start = Engine.startingArmies(3, map.size)
        (0..2).forEach { assertEquals(start, g.owned(it) + g.pool[it]) }
    }

    @Test fun reinforcementsIncludeContinentBonus() {
        var g = engine.newGame(settings(), Random(2))
        val c = map.continents[0]
        g = g.copy(owner = List(map.size) { if (it in c.territories) 0 else 1 })
        val inc = engine.income(g, 0)
        assertEquals(3 + c.bonus, inc.total)
    }

    /** Plays whole CPU-vs-CPU games through the engine and AI to make sure they always finish legally. */
    @Test fun cpuGamesRunToCompletion() {
        for (mapId in Maps.ids) for (seed in 0 until 3) {
            val m = Maps.get(mapId)
            val e = Engine(m)
            val ai = Ai(e)
            val rng = Random(seed)
            val seats = List(2 + seed * 2) { Seat("P$it", it, Controller.CPU, Difficulty.entries[it % 3]) }
            var g = e.newGame(Settings(mapId, seats, if (seed % 2 == 0) ClaimMode.DRAFT else ClaimMode.RANDOM), rng)
            var steps = 0
            while (g.phase != Phase.GAME_OVER && steps < 200_000) {
                steps++
                g = when (g.phase) {
                    Phase.CLAIM -> e.claim(g, ai.claimChoice(g, rng))
                    Phase.PLACE -> e.placeSetup(g, ai.placeChoice(g, rng))
                    Phase.DRAFT -> ai.tradeChoice(g)?.let { e.trade(g, it) }
                        ?: e.place(g, ai.placeChoice(g, rng))
                    Phase.ATTACK -> ai.attackChoice(g, rng)?.let { (f, t) -> e.attack(g, f, t, 3, rng) }
                        ?: e.endAttack(g)
                    Phase.OCCUPY -> e.occupy(g, ai.occupyChoice(g))
                    Phase.FORTIFY -> ai.fortifyChoice(g, rng)?.let { e.fortify(g, it.from, it.to, it.count, rng) }
                        ?: e.endTurn(g, rng)
                    Phase.GAME_OVER -> g
                }
                assertTrue(g.armies.withIndex().all { (t, a) -> a >= 1 || g.phase == Phase.CLAIM && g.owner[t] == -1 || g.phase == Phase.OCCUPY })
                assertTrue(g.player.alive)
                if (g.round > 400) break // stalemate guard: hard-capped, still legal
            }
            println("$mapId seed=$seed players=${seats.size} rounds=${g.round} steps=$steps phase=${g.phase}")
            assertEquals("$mapId/$seed never finished", Phase.GAME_OVER, g.phase)
            assertTrue(g.winner >= 0)
            assertEquals(m.size, g.owned(g.winner))
        }
    }
}

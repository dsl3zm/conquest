package com.lysinger.conquest.game

import kotlin.math.max
import kotlin.random.Random

/** Heuristic computer opponent. Each call picks one move for the current player. */
class Ai(private val engine: Engine) {
    private val map = engine.map

    private fun enemyNeighbors(g: Game, t: Int) = map.adjacency[t].filter { g.owner[it] != g.owner[t] }
    private fun isBorder(g: Game, t: Int) = enemyNeighbors(g, t).isNotEmpty()

    /** The continent the player should be working toward: mostly owned, small, valuable. */
    private fun targetContinent(g: Game, p: Int): Int? =
        map.continents
            .filter { c -> c.territories.any { g.owner[it] != p } }
            .maxByOrNull { c ->
                val mine = c.territories.count { g.owner[it] == p }.toFloat()
                val enemyArmies = c.territories.filter { g.owner[it] != p }.sumOf { g.armies[it] }
                mine / c.territories.size * 6f + c.bonus.toFloat() / c.territories.size * 3f - enemyArmies * 0.15f
            }?.id

    // ------------------------------------------------------------------ setup

    fun claimChoice(g: Game, rng: Random): Int {
        val p = g.current
        val open = map.territories.filter { g.owner[it.id] == -1 }
        if (g.player.difficulty == Difficulty.EASY && rng.nextFloat() < 0.6f) return open.random(rng).id
        return open.maxBy { t ->
            val c = map.continents[t.continent]
            val mine = c.territories.count { g.owner[it] == p }
            val theirs = c.territories.count { g.owner[it] >= 0 && g.owner[it] != p }
            val nearMine = map.adjacency[t.id].count { g.owner[it] == p }
            mine * 3f - theirs * 1.6f + c.bonus.toFloat() / c.territories.size * 4f -
                c.territories.size * 0.25f + nearMine * 1.4f + rng.nextFloat()
        }.id
    }

    /** Where to put one army (setup deployment or draft). */
    fun placeChoice(g: Game, rng: Random): Int {
        val p = g.current
        val mine = map.territories.map { it.id }.filter { g.owner[it] == p }
        val borders = mine.filter { isBorder(g, it) }.ifEmpty { mine }
        val diff = g.player.difficulty
        if (diff == Difficulty.EASY) return borders.random(rng)
        val target = targetContinent(g, p)
        return borders.maxBy { t ->
            val enemies = enemyNeighbors(g, t)
            val threat = enemies.sumOf { g.armies[it] } - g.armies[t]
            val weakest = enemies.minOfOrNull { g.armies[it] } ?: 99
            val inTarget = map.territories[t].continent == target || enemies.any { map.territories[it].continent == target }
            // Guarding a continent we already hold matters.
            val holdsHere = map.continents[map.territories[t].continent].territories.all { g.owner[it] == p }
            val enemySum = enemies.sumOf { g.armies[it] }
            var s = 0f
            if (inTarget) s += 4f
            if (holdsHere) s += 3f
            s += threat.coerceIn(-6, 12) * 0.35f
            if (weakest <= 2 && inTarget) s += 1.5f
            // Diminishing returns once a territory clearly outguns its neighbours.
            val surplus = g.armies[t] - enemySum - 2
            if (surplus > 0) s -= surplus * (if (diff == Difficulty.HARD) 0.12f else 0.3f)
            s + rng.nextFloat() * 0.5f
        }
    }

    // ------------------------------------------------------------------ cards

    fun tradeChoice(g: Game): List<Int>? {
        val hand = g.player.cards
        if (hand.size < 3) return null
        if (!g.mustTrade && g.player.difficulty == Difficulty.EASY) return null
        val sets = mutableListOf<List<Card>>()
        for (i in hand.indices) for (j in i + 1 until hand.size) for (k in j + 1 until hand.size) {
            val s = listOf(hand[i], hand[j], hand[k])
            if (Engine.isSet(s)) sets += s
        }
        return sets.maxByOrNull { s ->
            engine.tradeValue(g, s) * 10 +
                (if (s.any { it.territory >= 0 && g.owner[it.territory] == g.current }) 5 else 0) -
                s.count { it.kind == CardKind.WILD } * 3
        }?.map { it.id }
    }

    // ------------------------------------------------------------------ attack

    fun attackChoice(g: Game, rng: Random): Pair<Int, Int>? {
        val p = g.current
        val diff = g.player.difficulty
        val target = targetContinent(g, p)
        var best: Pair<Int, Int>? = null
        var bestScore = Float.NEGATIVE_INFINITY
        for (from in map.territories.indices) {
            if (!engine.canAttackFrom(g, from)) continue
            val a = g.armies[from] - 1
            for (to in map.adjacency[from]) {
                if (g.owner[to] == p) continue
                val d = g.armies[to]
                val ok = when (diff) {
                    Difficulty.EASY -> a >= d + 2 && rng.nextFloat() < 0.75f
                    Difficulty.NORMAL -> a >= d + 1 || (a >= 2 && d == 1 && !g.conqueredThisTurn)
                    Difficulty.HARD -> a >= d + 1 || (a >= 3 && a >= d) || (a >= 2 && d == 1 && !g.conqueredThisTurn)
                }
                if (!ok) continue
                val c = map.continents[map.territories[to].continent]
                val defender = g.owner[to]
                var s = a.toFloat() / d * 2f
                if (c.territories.all { it == to || g.owner[it] == p }) s += 8f // completes a continent
                if (c.id == target) s += 2.5f
                if (c.territories.all { g.owner[it] == defender }) s += 4f // breaks their bonus
                if (diff != Difficulty.EASY && g.owned(defender) <= 2 && g.players[defender].cards.size >= 2) s += 6f
                s += rng.nextFloat() * 0.3f
                if (s > bestScore) { bestScore = s; best = from to to }
            }
        }
        return best
    }

    fun occupyChoice(g: Game): Int {
        val o = g.occupy!!
        val range = engine.occupyRange(g)
        val fromExposed = map.adjacency[o.from].any { g.owner[it] != g.current }
        val toExposed = map.adjacency[o.to].any { g.owner[it] != g.current }
        return when {
            !fromExposed -> range.last
            !toExposed -> range.first
            else -> max(range.first, (range.first + range.last * 2) / 3).coerceIn(range)
        }
    }

    // ------------------------------------------------------------------ fortify

    data class Move(val from: Int, val to: Int, val count: Int)

    fun fortifyChoice(g: Game, rng: Random): Move? {
        val p = g.current
        if (g.player.difficulty == Difficulty.EASY && rng.nextFloat() < 0.5f) return null
        val interior = map.territories.indices
            .filter { g.owner[it] == p && g.armies[it] >= 2 && !isBorder(g, it) }
            .maxByOrNull { g.armies[it] }
        if (interior != null) {
            val to = engine.fortifyTargets(g, interior).filter { isBorder(g, it) }
                .maxByOrNull { t -> enemyNeighbors(g, t).sumOf { g.armies[it] } - g.armies[t] }
            if (to != null) return Move(interior, to, g.armies[interior] - 1)
        }
        // Otherwise shore up the most threatened border from a quieter neighbour.
        val weak = map.territories.indices
            .filter { g.owner[it] == p && isBorder(g, it) }
            .maxByOrNull { t -> enemyNeighbors(g, t).sumOf { g.armies[it] } - g.armies[t] } ?: return null
        val donor = map.territories.indices
            .filter { engine.canFortifyFrom(g, it) && weak in engine.fortifyTargets(g, it) }
            .filter { d -> enemyNeighbors(g, d).sumOf { g.armies[it] } < g.armies[d] - 2 }
            .maxByOrNull { g.armies[it] } ?: return null
        val spare = g.armies[donor] - 1 - enemyNeighbors(g, donor).sumOf { g.armies[it] }
        return if (spare >= 1) Move(donor, weak, spare) else null
    }
}

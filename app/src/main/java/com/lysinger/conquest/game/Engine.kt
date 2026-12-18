package com.lysinger.conquest.game

import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.random.Random

/**
 * The rules. Every action takes a [Game] and returns the next one; nothing is mutated.
 * Callers check the matching `can…` function first; actions `require` their preconditions.
 */
class Engine(val map: GameMap) {
    private val n get() = map.size

    companion object {
        fun startingArmies(players: Int, territories: Int): Int {
            val base = when (players) { 2 -> 40; 3 -> 35; 4 -> 30; 5 -> 25; else -> 20 }
            val scaled = (base * territories / 42.0).roundToInt()
            return max(scaled, (territories + players - 1) / players + 3)
        }

        /** 4, 6, 8, 10, 12, 15, 20, 25, … */
        fun escalatingValue(tradeIndex: Int): Int =
            if (tradeIndex < 5) 4 + 2 * tradeIndex else 15 + 5 * (tradeIndex - 5)

        fun isSet(cards: List<Card>): Boolean {
            if (cards.size != 3 || cards.map { it.id }.toSet().size != 3) return false
            if (cards.any { it.kind == CardKind.WILD }) return true
            val kinds = cards.map { it.kind }.toSet()
            return kinds.size == 1 || kinds.size == 3
        }

        /** Fixed values: Infantry ×3 = 4, Cavalry ×3 = 6, Artillery ×3 = 8, one of each = 10 (wilds fill in for the best). */
        fun fixedValue(cards: List<Card>): Int {
            val real = cards.map { it.kind }.filter { it != CardKind.WILD }
            if (real.toSet().size == real.size) return 10
            val dup = real.groupingBy { it }.eachCount().filterValues { it >= 2 }.keys.first()
            return when (dup) {
                CardKind.INFANTRY -> 4
                CardKind.CAVALRY -> 6
                else -> 8
            }
        }

        fun rollBattle(attackDice: Int, defendDice: Int, rng: Random): Triple<List<Int>, List<Int>, Pair<Int, Int>> {
            val a = List(attackDice) { rng.nextInt(1, 7) }.sortedDescending()
            val d = List(defendDice) { rng.nextInt(1, 7) }.sortedDescending()
            var aLost = 0
            var dLost = 0
            for (i in 0 until min(a.size, d.size)) if (a[i] > d[i]) dLost++ else aLost++
            return Triple(a, d, aLost to dLost)
        }
    }

    // ------------------------------------------------------------------ setup

    fun newGame(settings: Settings, rng: Random): Game {
        val p = settings.seats.size
        require(p in 2..6)
        val players = settings.seats.mapIndexed { i, s -> Player(i, s.name, s.color, s.controller, s.difficulty) }
        val start = startingArmies(p, n)
        val deck = (map.territories.map { Card(it.id, CardKind.entries[it.id % 3], it.id) } +
            Card(n, CardKind.WILD) + Card(n + 1, CardKind.WILD)).shuffled(rng)
        val first = rng.nextInt(p)
        var g = Game(
            settings = settings,
            players = players,
            owner = List(n) { -1 },
            armies = List(n) { 0 },
            current = first,
            phase = Phase.CLAIM,
            pool = List(p) { start },
            firstPlayer = first,
            deck = deck,
        ).log(first, "${players[first].name} won the roll — first to move")

        if (settings.claimMode == ClaimMode.RANDOM) {
            val owner = MutableList(n) { -1 }
            val pool = MutableList(p) { start }
            (0 until n).shuffled(rng).forEachIndexed { i, t ->
                val who = (first + i) % p
                owner[t] = who
                pool[who]--
            }
            g = g.copy(owner = owner, armies = List(n) { 1 }, pool = pool, phase = Phase.PLACE)
                .log(-1, "Territories dealt at random")
            g = if (pool.all { it == 0 }) startPlay(g) else g
        }
        return g
    }

    fun canClaim(g: Game, t: Int) = g.phase == Phase.CLAIM && g.owner[t] == -1

    fun claim(g: Game, t: Int): Game {
        require(canClaim(g, t))
        val owner = g.owner.replace(t, g.current)
        val armies = g.armies.replace(t, 1)
        val pool = g.pool.replace(g.current, g.pool[g.current] - 1)
        var next = g.copy(owner = owner, armies = armies, pool = pool)
            .log(g.current, "${g.player.name} claims ${map.territories[t].name}")
        next = if (owner.none { it == -1 }) {
            next.copy(phase = Phase.PLACE).log(-1, "Every territory is claimed — deploy your armies")
        } else {
            return next.copy(current = (g.current + 1) % g.players.size)
        }
        return advanceSetup(next, g.current)
    }

    fun canPlaceSetup(g: Game, t: Int) = g.phase == Phase.PLACE && g.owner[t] == g.current && g.pool[g.current] > 0

    fun placeSetup(g: Game, t: Int): Game {
        require(canPlaceSetup(g, t))
        val next = g.copy(
            armies = g.armies.replace(t, g.armies[t] + 1),
            pool = g.pool.replace(g.current, g.pool[g.current] - 1),
        )
        return advanceSetup(next, g.current)
    }

    /** Hands the setup turn to the next player with armies left to deploy, or starts the game. */
    private fun advanceSetup(g: Game, after: Int): Game {
        val p = g.players.size
        for (i in 1..p) {
            val who = (after + i) % p
            if (g.pool[who] > 0) return g.copy(current = who, phase = Phase.PLACE)
        }
        return startPlay(g)
    }

    private fun startPlay(g: Game): Game =
        beginTurn(g.copy(round = 1).log(-1, "The war begins"), g.firstPlayer)

    // ------------------------------------------------------------------ draft

    data class Income(val territories: Int, val continents: List<Continent>) {
        val total get() = territories + continents.sumOf { it.bonus }
    }

    fun income(g: Game, p: Int): Income {
        val held = map.continents.filter { c -> c.territories.all { g.owner[it] == p } }
        return Income(max(3, g.owned(p) / 3), held)
    }

    private fun beginTurn(g: Game, p: Int): Game {
        val inc = income(g, p)
        val bonus = if (inc.continents.isEmpty()) "" else " (+${inc.continents.sumOf { it.bonus }} continents)"
        return g.copy(
            current = p,
            phase = Phase.DRAFT,
            reinforcements = inc.total,
            conqueredThisTurn = false,
            occupy = null,
            midTurnTrade = false,
            battle = null,
        ).log(p, "${g.players[p].name} drafts ${inc.total} armies$bonus")
    }

    fun tradeValue(g: Game, cards: List<Card>): Int = when (g.settings.cardValues) {
        CardValues.ESCALATING -> escalatingValue(g.trades)
        CardValues.FIXED -> fixedValue(cards)
    }

    fun canTrade(g: Game, ids: List<Int>): Boolean {
        if (g.phase != Phase.DRAFT) return false
        val hand = g.player.cards
        val cards = ids.mapNotNull { id -> hand.firstOrNull { it.id == id } }
        return cards.size == 3 && isSet(cards)
    }

    fun trade(g: Game, ids: List<Int>): Game {
        require(canTrade(g, ids))
        val cards = ids.map { id -> g.player.cards.first { it.id == id } }
        val value = tradeValue(g, cards)
        val bonusAt = cards.firstOrNull { it.territory >= 0 && g.owner[it.territory] == g.current }?.territory
        val armies = if (bonusAt != null) g.armies.replace(bonusAt, g.armies[bonusAt] + 2) else g.armies
        val players = g.players.replace(g.current, g.player.copy(cards = g.player.cards.filter { it.id !in ids }))
        val extra = if (bonusAt != null) " (+2 on ${map.territories[bonusAt].name})" else ""
        return g.copy(
            players = players,
            armies = armies,
            reinforcements = g.reinforcements + value,
            discard = g.discard + cards,
            trades = g.trades + 1,
        ).log(g.current, "${g.player.name} trades cards for $value armies$extra")
    }

    fun canPlace(g: Game, t: Int) =
        g.phase == Phase.DRAFT && g.owner[t] == g.current && g.reinforcements > 0 && !g.mustTrade

    fun place(g: Game, t: Int, count: Int = 1): Game {
        require(canPlace(g, t))
        val c = count.coerceIn(1, g.reinforcements)
        val next = g.copy(armies = g.armies.replace(t, g.armies[t] + c), reinforcements = g.reinforcements - c)
        return if (next.reinforcements == 0 && !next.mustTrade) next.copy(phase = Phase.ATTACK, midTurnTrade = false) else next
    }

    // ------------------------------------------------------------------ attack

    fun canAttackFrom(g: Game, t: Int) =
        g.phase == Phase.ATTACK && g.owner[t] == g.current && g.armies[t] >= 2 &&
            map.adjacency[t].any { g.owner[it] != g.current }

    fun canAttack(g: Game, from: Int, to: Int) =
        canAttackFrom(g, from) && map.adjacent(from, to) && g.owner[to] != g.current

    fun maxDice(g: Game, from: Int) = min(3, g.armies[from] - 1)

    fun attack(g: Game, from: Int, to: Int, dice: Int, rng: Random): Game {
        require(canAttack(g, from, to))
        val a = dice.coerceIn(1, maxDice(g, from))
        val d = min(2, g.armies[to])
        val (ar, dr, losses) = rollBattle(a, d, rng)
        val (aLost, dLost) = losses
        var armies = g.armies.replace(from, g.armies[from] - aLost).replace(to, g.armies[to] - dLost)
        val conquered = armies[to] == 0
        var next = g.copy(armies = armies, battle = Battle(from, to, ar, dr, aLost, dLost, conquered))
        if (!conquered) return next

        val defender = g.owner[to]
        val me = g.current
        next = next.copy(
            owner = g.owner.replace(to, me),
            occupy = Occupy(from, to, a),
            phase = Phase.OCCUPY,
            conqueredThisTurn = true,
            players = next.players.replace(me, next.players[me].copy(conquests = next.players[me].conquests + 1)),
        ).log(me, "${g.player.name} conquers ${map.territories[to].name}")

        if (next.owned(defender) == 0) {
            val loser = next.players[defender]
            val players = next.players
                .replace(defender, loser.copy(alive = false, cards = emptyList(), eliminatedBy = me))
                .replace(me, next.players[me].copy(cards = next.players[me].cards + loser.cards))
            next = next.copy(players = players).log(me, "${loser.name} has been eliminated by ${g.player.name}")
        }

        if (hasWon(next, me)) {
            val moved = armies[from] - 1
            armies = armies.replace(from, 1).replace(to, moved)
            next = next.copy(armies = armies, occupy = null, phase = Phase.GAME_OVER, winner = me)
                .log(me, "${g.player.name} rules the world!")
        }
        return next
    }

    fun hasWon(g: Game, p: Int): Boolean =
        g.players.count { it.alive } == 1 || g.owned(p) * 100 >= n * g.settings.dominationPercent

    fun canOccupy(g: Game, count: Int): Boolean {
        val o = g.occupy ?: return false
        return g.phase == Phase.OCCUPY && count in o.min..(g.armies[o.from] - 1)
    }

    fun occupyRange(g: Game): IntRange {
        val o = g.occupy ?: return IntRange.EMPTY
        return o.min..max(o.min, g.armies[o.from] - 1)
    }

    fun occupy(g: Game, count: Int): Game {
        require(canOccupy(g, count))
        val o = g.occupy!!
        val next = g.copy(
            armies = g.armies.replace(o.from, g.armies[o.from] - count).replace(o.to, count),
            occupy = null,
            phase = Phase.ATTACK,
        )
        // Cards taken from an eliminated player must be traded down right away.
        return if (next.player.cards.size >= 6) {
            next.copy(phase = Phase.DRAFT, midTurnTrade = true, reinforcements = 0)
                .log(g.current, "${g.player.name} must cash in captured cards")
        } else next
    }

    fun endAttack(g: Game): Game {
        require(g.phase == Phase.ATTACK)
        return g.copy(phase = Phase.FORTIFY, battle = null)
    }

    // ------------------------------------------------------------------ fortify

    fun fortifyTargets(g: Game, from: Int): Set<Int> {
        if (g.owner[from] != g.current) return emptySet()
        val mine = { t: Int -> g.owner[t] == g.current }
        if (g.settings.fortifyRule == FortifyRule.ADJACENT) return map.adjacency[from].filter(mine).toSet()
        val seen = mutableSetOf(from)
        val queue = ArrayDeque(listOf(from))
        while (queue.isNotEmpty()) {
            val t = queue.removeFirst()
            for (nb in map.adjacency[t]) if (mine(nb) && seen.add(nb)) queue += nb
        }
        return seen - from
    }

    fun canFortifyFrom(g: Game, t: Int) =
        g.phase == Phase.FORTIFY && g.owner[t] == g.current && g.armies[t] >= 2 && fortifyTargets(g, t).isNotEmpty()

    fun fortify(g: Game, from: Int, to: Int, count: Int, rng: Random): Game {
        require(canFortifyFrom(g, from) && to in fortifyTargets(g, from) && count in 1 until g.armies[from])
        val moved = g.copy(armies = g.armies.replace(from, g.armies[from] - count).replace(to, g.armies[to] + count))
            .log(g.current, "${g.player.name} moves $count to ${map.territories[to].name}")
        return endTurn(moved, rng)
    }

    fun endTurn(g: Game, rng: Random): Game {
        require(g.phase == Phase.FORTIFY || g.phase == Phase.ATTACK)
        var next = g
        if (g.conqueredThisTurn) {
            var deck = g.deck
            var discard = g.discard
            if (deck.isEmpty()) { deck = discard.shuffled(rng); discard = emptyList() }
            if (deck.isNotEmpty()) {
                val card = deck.first()
                next = next.copy(
                    deck = deck.drop(1),
                    discard = discard,
                    players = next.players.replace(g.current, g.player.copy(cards = g.player.cards + card)),
                )
            }
        }
        val p = g.players.size
        var who = g.current
        do { who = (who + 1) % p } while (!next.players[who].alive)
        val wrapped = (1..p).map { (g.current + it) % p }.takeWhile { it != who }.contains(g.firstPlayer) || who == g.firstPlayer
        if (wrapped) next = next.copy(round = next.round + 1)
        return beginTurn(next, who)
    }
}

internal fun <T> List<T>.replace(index: Int, value: T): List<T> = toMutableList().also { it[index] = value }

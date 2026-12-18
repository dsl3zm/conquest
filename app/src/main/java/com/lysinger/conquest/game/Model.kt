package com.lysinger.conquest.game

enum class CardKind(val label: String) { INFANTRY("Infantry"), CAVALRY("Cavalry"), ARTILLERY("Artillery"), WILD("Wild") }

/** A territory card. [territory] is -1 for wild cards. */
data class Card(val id: Int, val kind: CardKind, val territory: Int = -1)

enum class Controller { HUMAN, CPU }
enum class Difficulty(val label: String) { EASY("Easy"), NORMAL("Normal"), HARD("Hard") }

/** How territories are handed out at the start. */
enum class ClaimMode(val label: String) { DRAFT("Draft picks"), RANDOM("Random deal") }
enum class FortifyRule(val label: String) { ADJACENT("Adjacent"), CONNECTED("Connected") }
enum class CardValues(val label: String) { ESCALATING("Escalating"), FIXED("Fixed") }

data class Seat(
    val name: String,
    val color: Int,
    val controller: Controller,
    val difficulty: Difficulty = Difficulty.NORMAL,
)

data class Settings(
    val mapId: String,
    val seats: List<Seat>,
    val claimMode: ClaimMode = ClaimMode.DRAFT,
    val fortifyRule: FortifyRule = FortifyRule.CONNECTED,
    val cardValues: CardValues = CardValues.ESCALATING,
    /** Percentage of the map a player must hold to win (100 = world domination). */
    val dominationPercent: Int = 100,
)

data class Player(
    val id: Int,
    val name: String,
    val color: Int,
    val controller: Controller,
    val difficulty: Difficulty,
    val cards: List<Card> = emptyList(),
    val alive: Boolean = true,
    val conquests: Int = 0,
    val eliminatedBy: Int = -1,
) {
    val isHuman get() = controller == Controller.HUMAN
}

enum class Phase(val title: String) {
    CLAIM("Claim territories"),
    PLACE("Deploy starting armies"),
    DRAFT("Draft"),
    ATTACK("Attack"),
    OCCUPY("Occupy"),
    FORTIFY("Fortify"),
    GAME_OVER("Game over"),
}

data class Battle(
    val from: Int,
    val to: Int,
    val attack: List<Int>,
    val defend: List<Int>,
    val attackerLost: Int,
    val defenderLost: Int,
    val conquered: Boolean,
)

data class Occupy(val from: Int, val to: Int, val min: Int)

data class LogEntry(val player: Int, val text: String)

data class Game(
    val settings: Settings,
    val players: List<Player>,
    /** Owner per territory, -1 while unclaimed. */
    val owner: List<Int>,
    val armies: List<Int>,
    val current: Int,
    val phase: Phase,
    /** Starting armies each player still has to deploy during setup. */
    val pool: List<Int>,
    val firstPlayer: Int,
    val reinforcements: Int = 0,
    val deck: List<Card>,
    val discard: List<Card> = emptyList(),
    val trades: Int = 0,
    val conqueredThisTurn: Boolean = false,
    val occupy: Occupy? = null,
    /** True while trading cards taken from an eliminated player in the middle of an attack. */
    val midTurnTrade: Boolean = false,
    val round: Int = 1,
    val winner: Int = -1,
    val battle: Battle? = null,
    val log: List<LogEntry> = emptyList(),
) {
    val player: Player get() = players[current]
    fun owned(p: Int): Int = owner.count { it == p }
    fun armiesOf(p: Int): Int = owner.indices.sumOf { if (owner[it] == p) armies[it] else 0 }
    val mustTrade: Boolean get() = phase == Phase.DRAFT && player.cards.size >= 5

    fun log(p: Int, text: String) = copy(log = (log + LogEntry(p, text)).takeLast(120))
}

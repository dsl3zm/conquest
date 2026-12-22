package com.lysinger.conquest.game

import android.app.Application
import android.content.Context
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlin.random.Random

enum class Screen { MENU, SETUP, GAME, RULES }

enum class Speed(val label: String, val ms: Long) { RELAXED("Relaxed", 850), NORMAL("Normal", 420), FAST("Fast", 140) }

data class Stats(val played: Int = 0, val won: Int = 0, val conquests: Int = 0)

data class UiState(
    val screen: Screen = Screen.MENU,
    val game: Game? = null,
    val setup: Settings = GameViewModel.defaultSettings(),
    /** Territory you're attacking or moving from. */
    val selected: Int = -1,
    /** Territory you're attacking or moving to. */
    val target: Int = -1,
    /** Armies placed per tap while drafting; 0 = everything left. */
    val placeAmount: Int = 1,
    val dice: Int = 3,
    val busy: Boolean = false,
    val canUndo: Boolean = false,
    val hint: String? = null,
    /** Hot-seat: the human player who must take the device before their turn is shown. */
    val handoff: Int = -1,
    val hasSave: Boolean = false,
    val stats: Stats = Stats(),
    val speed: Speed = Speed.NORMAL,
    /** Humans who asked the computer to finish their setup picks/deployment for them. */
    val autoSetup: Set<Int> = emptySet(),
    /** Play the current game in landscape (the default on wide maps). */
    val landscape: Boolean = false,
)

class GameViewModel(app: Application) : AndroidViewModel(app) {

    companion object {
        val CPU_NAMES = listOf("General Ash", "Admiral Vex", "Marshal Kade", "Baron Rook", "Countess Iva", "Warden Thorne")

        fun defaultSettings() = Settings(
            mapId = "old_world",
            seats = listOf(
                Seat("You", 0, Controller.HUMAN),
                Seat(CPU_NAMES[0], 1, Controller.CPU),
                Seat(CPU_NAMES[1], 2, Controller.CPU),
            ),
        )
        private const val PREFS = "conquest"
    }

    private val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val rng = Random.Default
    private var engine: Engine = Engine(Maps.get("old_world"))
    private var ai = Ai(engine)
    private val undo = ArrayDeque<Game>()
    private var cpuJob: Job? = null
    private var hintJob: Job? = null

    private val _state = MutableStateFlow(
        UiState(
            hasSave = prefs.contains("save"),
            stats = Stats(prefs.getInt("played", 0), prefs.getInt("won", 0), prefs.getInt("conquests", 0)),
            speed = runCatching { Speed.valueOf(prefs.getString("speed", "NORMAL")!!) }.getOrDefault(Speed.NORMAL),
        )
    )
    val state: StateFlow<UiState> = _state.asStateFlow()

    init {
        viewModelScope.launch(Dispatchers.Default) { Maps.all() } // so the map picker opens instantly
    }

    val map: GameMap get() = engine.map
    val rules: Engine get() = engine

    // ------------------------------------------------------------------ navigation

    fun go(screen: Screen) = _state.update { it.copy(screen = screen) }

    fun updateSetup(f: (Settings) -> Settings) = _state.update { it.copy(setup = f(it.setup)) }

    fun setSpeed(s: Speed) {
        _state.update { it.copy(speed = s) }
        prefs.edit().putString("speed", s.name).apply()
    }

    fun startGame() {
        val settings = _state.value.setup
        useMap(settings.mapId)
        val g = engine.newGame(settings, rng)
        undo.clear()
        _state.update {
            it.copy(screen = Screen.GAME, game = null, selected = -1, target = -1, placeAmount = 1, handoff = -1, autoSetup = emptySet())
        }
        commit(g)
    }

    fun continueGame() {
        val g = prefs.getString("save", null)?.let { Save.decode(it) }
        if (g == null) {
            prefs.edit().remove("save").apply()
            _state.update { it.copy(hasSave = false) }
            return
        }
        useMap(g.settings.mapId)
        undo.clear()
        _state.update { it.copy(screen = Screen.GAME, game = g, selected = -1, target = -1, handoff = -1, autoSetup = emptySet()) }
        if (g.player.isHuman && humans(g) > 1 && g.phase == Phase.DRAFT) _state.update { it.copy(handoff = g.current) }
        kick()
    }

    fun quitToMenu() {
        cpuJob?.cancel()
        _state.update { it.copy(screen = Screen.MENU, busy = false, hasSave = prefs.contains("save")) }
    }

    fun abandonGame() {
        cpuJob?.cancel()
        prefs.edit().remove("save").apply()
        _state.update { it.copy(screen = Screen.MENU, game = null, busy = false, hasSave = false) }
    }

    fun acceptHandoff() = _state.update { it.copy(handoff = -1) }

    private fun useMap(id: String) {
        if (engine.map.id != id) {
            engine = Engine(Maps.get(id))
            ai = Ai(engine)
        }
        _state.update { it.copy(landscape = engine.map.wide) }
    }

    fun rotate() = _state.update { it.copy(landscape = !it.landscape) }

    private fun humans(g: Game) = g.players.count { it.isHuman && it.alive }

    // ------------------------------------------------------------------ human input

    private val ready: Game?
        get() {
            val s = _state.value
            val g = s.game ?: return null
            return if (!s.busy && s.handoff < 0 && g.player.isHuman && g.current !in s.autoSetup) g else null
        }

    fun tap(t: Int) {
        val g = ready ?: return
        val s = _state.value
        when (g.phase) {
            Phase.CLAIM ->
                if (engine.canClaim(g, t)) commit(engine.claim(g, t))
                else hint("${map.territories[t].name} is already taken")

            Phase.PLACE ->
                if (engine.canPlaceSetup(g, t)) commit(engine.placeSetup(g, t))
                else hint("Deploy on your own territories")

            Phase.DRAFT -> when {
                g.mustTrade -> hint("You hold ${g.player.cards.size} cards — trade in a set first")
                engine.canPlace(g, t) -> {
                    pushUndo(g)
                    val n = if (s.placeAmount == 0) g.reinforcements else s.placeAmount
                    commit(engine.place(g, t, n))
                }
                else -> hint("Reinforce your own territories")
            }

            Phase.ATTACK -> {
                if (g.owner[t] == g.current) {
                    when {
                        engine.canAttackFrom(g, t) -> select(t, -1)
                        g.armies[t] < 2 -> hint("Need at least 2 armies to attack")
                        else -> hint("No enemies next to ${map.territories[t].name}")
                    }
                } else if (s.selected >= 0 && engine.canAttack(g, s.selected, t)) {
                    select(s.selected, t)
                } else {
                    // Tapped an enemy first: attack it from the strongest neighbour that can.
                    val from = map.adjacency[t].filter { engine.canAttack(g, it, t) }.maxByOrNull { g.armies[it] }
                    if (from != null) select(from, t)
                    else hint("You can't reach ${map.territories[t].name} from here")
                }
            }

            Phase.FORTIFY -> {
                if (g.owner[t] != g.current) return hint("Move between your own territories")
                if (s.selected >= 0 && t != s.selected && t in engine.fortifyTargets(g, s.selected)) {
                    select(s.selected, t)
                } else if (engine.canFortifyFrom(g, t)) {
                    select(t, -1)
                } else {
                    hint(if (g.armies[t] < 2) "Need at least 2 armies to move" else "Nowhere to move from here")
                }
            }

            Phase.OCCUPY, Phase.GAME_OVER -> {}
        }
    }

    private fun select(from: Int, to: Int) = _state.update { it.copy(selected = from, target = to) }

    fun clearSelection() = select(-1, -1)

    fun setPlaceAmount(n: Int) = _state.update { it.copy(placeAmount = n) }
    fun setDice(n: Int) = _state.update { it.copy(dice = n) }

    fun trade(ids: List<Int>) {
        val g = ready ?: return
        if (!engine.canTrade(g, ids)) return hint("Those three cards don't make a set")
        pushUndo(g)
        commit(engine.trade(g, ids))
    }

    fun undo() {
        val g = ready ?: return
        val prev = undo.removeLastOrNull() ?: return
        if (prev.current != g.current) return
        _state.update { it.copy(game = prev, canUndo = undo.isNotEmpty(), selected = -1, target = -1) }
        save(prev)
    }

    fun autoClaim() {
        val g = ready ?: return
        if (g.phase == Phase.CLAIM) commit(engine.claim(g, ai.claimChoice(g, rng)))
    }

    /** Let the computer finish this player's claiming and deployment. */
    fun autoSetup() {
        val g = ready ?: return
        if (g.phase != Phase.CLAIM && g.phase != Phase.PLACE) return
        _state.update { it.copy(autoSetup = it.autoSetup + g.current) }
        kick()
    }

    fun autoDraft() {
        val g = ready ?: return
        if (g.phase != Phase.DRAFT) return
        busy {
            var cur = g
            pushUndo(cur)
            while (cur.phase == Phase.DRAFT && cur.current == g.current) {
                cur = ai.tradeChoice(cur)?.takeIf { cur.mustTrade }?.let { engine.trade(cur, it) }
                    ?: engine.place(cur, ai.placeChoice(cur, rng))
                commit(cur, kickCpu = false)
                delay(60)
            }
        }
    }

    fun attack() {
        val g = ready ?: return
        val s = _state.value
        if (!engine.canAttack(g, s.selected, s.target)) return
        rollOnce(g, s.selected, s.target, s.dice)
    }

    private fun rollOnce(g: Game, from: Int, to: Int, dice: Int) {
        undo.clear()
        val next = engine.attack(g, from, to, dice, rng)
        commit(next)
        afterBattle(next)
    }

    fun blitz() {
        val g = ready ?: return
        val s = _state.value
        val from = s.selected
        val to = s.target
        if (!engine.canAttack(g, from, to)) return
        undo.clear()
        busy {
            var cur = g
            while (engine.canAttack(cur, from, to)) {
                cur = engine.attack(cur, from, to, 3, rng)
                commit(cur, kickCpu = false)
                delay(220)
            }
            afterBattle(cur)
        }
    }

    private fun afterBattle(g: Game) {
        val s = _state.value
        if (g.phase == Phase.ATTACK && !engine.canAttack(g, s.selected, s.target)) {
            select(if (engine.canAttackFrom(g, s.selected)) s.selected else -1, -1)
        }
    }

    fun occupy(count: Int) {
        val g = ready ?: return
        val o = g.occupy ?: return
        if (!engine.canOccupy(g, count)) return
        val next = engine.occupy(g, count)
        commit(next)
        when {
            engine.canAttackFrom(next, o.to) -> select(o.to, -1)
            engine.canAttackFrom(next, o.from) -> select(o.from, -1)
            else -> select(-1, -1)
        }
    }

    fun endAttack() {
        val g = ready ?: return
        if (g.phase != Phase.ATTACK) return
        pushUndo(g)
        commit(engine.endAttack(g))
        select(-1, -1)
    }

    fun fortify(count: Int) {
        val g = ready ?: return
        val s = _state.value
        if (!engine.canFortifyFrom(g, s.selected) || s.target !in engine.fortifyTargets(g, s.selected)) return
        commit(engine.fortify(g, s.selected, s.target, count, rng))
    }

    fun endTurn() {
        val g = ready ?: return
        if (g.phase != Phase.FORTIFY && g.phase != Phase.ATTACK) return
        commit(engine.endTurn(g, rng))
    }

    private fun pushUndo(g: Game) {
        undo.addLast(g)
        while (undo.size > 60) undo.removeFirst()
        _state.update { it.copy(canUndo = true) }
    }

    fun hint(text: String) {
        hintJob?.cancel()
        _state.update { it.copy(hint = text) }
        hintJob = viewModelScope.launch {
            delay(2200)
            _state.update { it.copy(hint = null) }
        }
    }

    // ------------------------------------------------------------------ state + CPU loop

    private fun busy(block: suspend () -> Unit) {
        _state.update { it.copy(busy = true) }
        viewModelScope.launch {
            try { block() } finally {
                _state.update { it.copy(busy = false) }
                kick()
            }
        }
    }

    private fun commit(next: Game, kickCpu: Boolean = true) {
        val prev = _state.value.game
        val newTurn = prev == null || prev.current != next.current ||
            (next.phase == Phase.DRAFT && prev.phase != Phase.DRAFT && !next.midTurnTrade)
        if (newTurn) undo.clear()
        _state.update { s ->
            s.copy(
                game = next,
                canUndo = undo.isNotEmpty(),
                selected = if (newTurn || next.phase != prev?.phase && next.phase != Phase.OCCUPY) -1 else s.selected,
                target = if (newTurn || next.phase != prev?.phase && next.phase != Phase.OCCUPY) -1 else s.target,
                autoSetup = if (next.phase == Phase.CLAIM || next.phase == Phase.PLACE) s.autoSetup else emptySet(),
                handoff = if (newTurn && next.phase == Phase.DRAFT && next.player.isHuman && humans(next) > 1 &&
                    prev?.current != next.current
                ) next.current else s.handoff,
            )
        }
        save(next)
        if (next.phase == Phase.GAME_OVER && prev?.phase != Phase.GAME_OVER) recordResult(next)
        if (kickCpu) kick()
    }

    private fun save(g: Game) {
        if (g.phase == Phase.GAME_OVER) prefs.edit().remove("save").apply()
        else prefs.edit().putString("save", Save.encode(g)).apply()
    }

    private fun recordResult(g: Game) {
        val humanWon = g.players[g.winner].isHuman
        val conq = g.players.filter { it.isHuman }.sumOf { it.conquests }
        val st = _state.value.stats
        val next = Stats(st.played + 1, st.won + if (humanWon) 1 else 0, st.conquests + conq)
        prefs.edit().putInt("played", next.played).putInt("won", next.won).putInt("conquests", next.conquests).apply()
        _state.update { it.copy(stats = next, hasSave = false) }
    }

    private fun cpuControls(s: UiState, g: Game): Boolean =
        !g.player.isHuman || (g.current in s.autoSetup && (g.phase == Phase.CLAIM || g.phase == Phase.PLACE))

    private fun kick() {
        val s = _state.value
        val g = s.game ?: return
        if (s.screen != Screen.GAME || g.phase == Phase.GAME_OVER || s.busy) return
        if (!cpuControls(s, g) || cpuJob?.isActive == true) return
        cpuJob = viewModelScope.launch { runCpu() }
    }

    private suspend fun runCpu() {
        _state.update { it.copy(busy = true) }
        try {
            while (true) {
                val s = _state.value
                val g = s.game ?: break
                if (g.phase == Phase.GAME_OVER || !cpuControls(s, g) || s.screen != Screen.GAME) break
                val ms = s.speed.ms
                val auto = g.player.isHuman
                when (g.phase) {
                    Phase.CLAIM -> {
                        delay(if (auto) 40 else ms / 2)
                        commit(engine.claim(g, ai.claimChoice(g, rng)), kickCpu = false)
                    }
                    Phase.PLACE -> {
                        delay(if (auto) 25 else ms / 4)
                        commit(engine.placeSetup(g, ai.placeChoice(g, rng)), kickCpu = false)
                    }
                    Phase.DRAFT -> {
                        val trade = ai.tradeChoice(g)
                        if (trade != null) {
                            delay(ms)
                            commit(engine.trade(g, trade), kickCpu = false)
                        } else {
                            delay(ms / 5)
                            commit(engine.place(g, ai.placeChoice(g, rng)), kickCpu = false)
                        }
                    }
                    Phase.ATTACK -> {
                        val choice = ai.attackChoice(g, rng)
                        if (choice == null) {
                            delay(ms / 2)
                            commit(engine.endAttack(g), kickCpu = false)
                        } else {
                            val (from, to) = choice
                            if (s.selected != from || s.target != to) {
                                select(from, to)
                                delay(ms)
                            }
                            commit(engine.attack(g, from, to, 3, rng), kickCpu = false)
                            delay(ms / 2)
                        }
                    }
                    Phase.OCCUPY -> {
                        delay(ms / 3)
                        commit(engine.occupy(g, ai.occupyChoice(g)), kickCpu = false)
                        select(-1, -1)
                    }
                    Phase.FORTIFY -> {
                        val mv = ai.fortifyChoice(g, rng)
                        if (mv != null) {
                            select(mv.from, mv.to)
                            delay(ms)
                            commit(engine.fortify(g, mv.from, mv.to, mv.count, rng), kickCpu = false)
                        } else {
                            commit(engine.endTurn(g, rng), kickCpu = false)
                        }
                        delay(ms)
                    }
                    Phase.GAME_OVER -> break
                }
            }
        } finally {
            _state.update { it.copy(busy = false) }
        }
    }
}

package com.lysinger.conquest.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lysinger.conquest.game.Card
import com.lysinger.conquest.game.CardKind
import com.lysinger.conquest.game.CardValues
import com.lysinger.conquest.game.Engine
import com.lysinger.conquest.game.Game
import com.lysinger.conquest.game.GameViewModel
import com.lysinger.conquest.game.Phase
import com.lysinger.conquest.game.Screen
import com.lysinger.conquest.game.Speed
import com.lysinger.conquest.game.UiState

@Composable
fun GameScreen(vm: GameViewModel) {
    val s by vm.state.collectAsStateWithLifecycle()
    val g = s.game ?: return
    val map = vm.map
    val engine = vm.rules
    var showCards by remember { mutableStateOf(false) }
    var showMenu by remember { mutableStateOf(false) }
    var showLog by remember { mutableStateOf(false) }
    val haptic = LocalHapticFeedback.current

    // Forced trade: open the cards as soon as a human has to cash in.
    val myTurn = g.player.isHuman && s.handoff < 0 && g.current !in s.autoSetup
    LaunchedEffect(g.mustTrade, myTurn) { if (g.mustTrade && myTurn) showCards = true }
    LaunchedEffect(g.battle) { if (g.battle?.conquered == true) haptic.performHapticFeedback(HapticFeedbackType.LongPress) }

    val candidates: Set<Int> = when {
        g.phase == Phase.ATTACK && s.selected >= 0 && s.target < 0 && myTurn ->
            map.adjacency[s.selected].filter { engine.canAttack(g, s.selected, it) }.toSet()
        g.phase == Phase.FORTIFY && s.selected >= 0 && s.target < 0 && myTurn -> engine.fortifyTargets(g, s.selected)
        g.phase == Phase.OCCUPY -> setOfNotNull(g.occupy?.to)
        else -> emptySet()
    }
    val highlight = MapHighlight(
        selected = if (g.phase == Phase.OCCUPY) g.occupy!!.from else s.selected,
        target = if (g.phase == Phase.OCCUPY) g.occupy!!.to else s.target,
        candidates = candidates,
        arrowColor = if (g.phase == Phase.FORTIFY) Palette.Gold else Palette.AttackRed,
    )

    Box(Modifier.fillMaxSize().background(Palette.OceanDeep)) {
        val top = @Composable {
            TopBar(g, onMenu = { showMenu = true }, onCards = { showCards = true }, onLog = { showLog = true })
            PlayersStrip(g)
        }
        val board = @Composable { modifier: Modifier ->
            Box(modifier) {
                MapView(map, g, Modifier.fillMaxSize(), highlight, onTap = vm::tap)
                androidx.compose.animation.AnimatedVisibility(
                    visible = s.hint != null,
                    modifier = Modifier.align(Alignment.TopCenter).padding(top = 10.dp),
                    enter = fadeIn() + slideInVertically(),
                    exit = fadeOut() + slideOutVertically(),
                ) {
                    Text(
                        s.hint ?: "",
                        Modifier
                            .clip(RoundedCornerShape(50))
                            .background(Palette.Panel)
                            .border(1.dp, Palette.PanelLine, RoundedCornerShape(50))
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                        color = Palette.Ivory,
                        fontSize = 13.sp,
                    )
                }
                if (map.wide) RotateButton(vm::rotate, Modifier.align(Alignment.BottomEnd).padding(8.dp))
                LastLogLine(g, Modifier.align(Alignment.BottomStart).padding(8.dp))
            }
        }
        BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding()) {
            if (maxWidth > maxHeight) {
                Row(Modifier.fillMaxSize()) {
                    board(Modifier.weight(1f).fillMaxHeight())
                    Column(Modifier.width(300.dp).fillMaxHeight()) {
                        top()
                        Box(Modifier.weight(1f), contentAlignment = Alignment.BottomCenter) {
                            Box(Modifier.verticalScroll(rememberScrollState())) {
                                ActionPanel(s, g, vm, onCards = { showCards = true })
                            }
                        }
                    }
                }
            } else {
                Column(Modifier.fillMaxSize()) {
                    top()
                    board(Modifier.weight(1f).fillMaxWidth())
                    ActionPanel(s, g, vm, onCards = { showCards = true })
                }
            }
        }

        if (s.handoff >= 0) Handoff(g, s.handoff, vm::acceptHandoff)
    }

    if (showCards) CardsDialog(g, vm, canAct = myTurn, onDismiss = { if (!(g.mustTrade && myTurn)) showCards = false })
    if (showMenu) GameMenu(s, vm, onDismiss = { showMenu = false })
    if (showLog) LogDialog(g, onDismiss = { showLog = false })
    if (g.phase == Phase.GAME_OVER) GameOverDialog(g, vm)
}

// ------------------------------------------------------------------ top

@Composable
private fun TopBar(g: Game, onMenu: () -> Unit, onCards: () -> Unit, onLog: () -> Unit) {
    val me = g.players.firstOrNull { it.isHuman && it.id == g.current } ?: g.players.firstOrNull { it.isHuman }
    Row(
        Modifier.fillMaxWidth().padding(start = 6.dp, end = 10.dp, top = 4.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconBubble("☰", onMenu)
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                ColorDot(Palette.player(g.player.color), 11.dp)
                Spacer(Modifier.width(6.dp))
                Text(
                    g.player.name, color = Palette.Ivory, fontWeight = FontWeight.Bold, fontSize = 16.sp, maxLines = 1,
                )
            }
            Text(
                "${g.phase.title} · Round ${g.round}",
                color = Palette.Gold, fontSize = 11.sp, letterSpacing = 1.sp,
            )
        }
        IconBubble("☷", onLog)
        Spacer(Modifier.width(8.dp))
        if (me != null) {
            Row(
                Modifier
                    .clip(RoundedCornerShape(50))
                    .background(Color(0x55000000))
                    .border(1.dp, Palette.GoldFaint, RoundedCornerShape(50))
                    .clickable(onClick = onCards)
                    .padding(horizontal = 12.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("🂠", color = Palette.Gold, fontSize = 16.sp)
                Spacer(Modifier.width(6.dp))
                Text("${me.cards.size}", color = Palette.Ivory, fontWeight = FontWeight.Bold, fontSize = 15.sp)
            }
        }
    }
}

/** Flips a wide map between landscape and portrait. */
@Composable
private fun RotateButton(onClick: () -> Unit, modifier: Modifier) {
    Box(
        modifier.size(38.dp).clip(CircleShape).background(Palette.Panel).border(1.dp, Palette.PanelLine, CircleShape).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Text("⟳", color = Palette.Gold, fontSize = 20.sp) }
}

@Composable
private fun IconBubble(glyph: String, onClick: () -> Unit) {
    Box(
        Modifier.size(38.dp).clip(CircleShape).background(Color(0x44000000)).border(1.dp, Palette.PanelLine, CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Text(glyph, color = Palette.Gold, fontSize = 17.sp) }
}

@Composable
private fun PlayersStrip(g: Game) {
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        g.players.forEach { p ->
            val on = p.id == g.current
            val shape = RoundedCornerShape(10.dp)
            Row(
                Modifier
                    .alpha(if (p.alive) 1f else 0.4f)
                    .clip(shape)
                    .background(if (on) Palette.player(p.color).copy(alpha = 0.28f) else Color(0x33000000))
                    .border(if (on) 1.5.dp else 1.dp, if (on) Palette.player(p.color) else Palette.PanelLine, shape)
                    .padding(horizontal = 8.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ColorDot(Palette.player(p.color), 10.dp)
                Spacer(Modifier.width(5.dp))
                Column {
                    Text(
                        p.name, color = Palette.Ivory, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 1,
                        textDecoration = if (p.alive) null else TextDecoration.LineThrough,
                    )
                    val extra = if (g.phase == Phase.CLAIM || g.phase == Phase.PLACE) " · ${g.pool[p.id]} left" else " · ${p.cards.size}🂠"
                    Text(
                        "${g.owned(p.id)}◆ ${g.armiesOf(p.id)}⚑$extra",
                        color = Palette.Muted, fontSize = 10.sp, maxLines = 1,
                    )
                }
            }
        }
    }
}

private val youVerb = Regex("^You (\\w+?)s\\b")
fun logText(text: String) = text.replace(youVerb, "You $1")

@Composable
private fun LastLogLine(g: Game, modifier: Modifier) {
    val last = g.log.lastOrNull() ?: return
    Row(
        modifier.clip(RoundedCornerShape(8.dp)).background(Color(0x99081626)).padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (last.player >= 0) { ColorDot(Palette.player(g.players[last.player].color), 8.dp); Spacer(Modifier.width(5.dp)) }
        Text(logText(last.text), color = Palette.Ivory.copy(alpha = 0.85f), fontSize = 11.sp, maxLines = 1)
    }
}

// ------------------------------------------------------------------ action panel

@Composable
private fun ActionPanel(s: UiState, g: Game, vm: GameViewModel, onCards: () -> Unit) {
    val engine = vm.rules
    val map = vm.map
    val human = g.player.isHuman && g.current !in s.autoSetup
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp))
            .background(Palette.Panel)
            .border(1.dp, Palette.PanelLine, RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp))
            .padding(horizontal = 14.dp, vertical = 12.dp)
            .heightIn(min = 172.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (!human) {
            CpuPanel(s, g, vm)
            return@Column
        }
        when (g.phase) {
            Phase.CLAIM -> {
                Headline("Pick a territory to claim", "Each claim places one army. Aim for a whole continent — they pay a bonus every turn.")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    GoldButton("Auto-pick one", Modifier.weight(1f), enabled = !s.busy, primary = false, onClick = vm::autoClaim)
                    GoldButton("Auto-pick the rest", Modifier.weight(1f), enabled = !s.busy, primary = false, onClick = vm::autoSetup)
                }
            }

            Phase.PLACE -> {
                Headline("Deploy your armies — ${g.pool[g.current]} left", "Players take turns placing one army at a time on their own territories.")
                GoldButton("Auto-deploy the rest", Modifier.fillMaxWidth(), enabled = !s.busy, primary = false, onClick = vm::autoSetup)
            }

            Phase.DRAFT -> {
                val inc = engine.income(g, g.current)
                if (g.mustTrade) {
                    Headline("Trade in a set of cards", "You hold ${g.player.cards.size} cards — the limit is 4.")
                    GoldButton("Open cards", Modifier.fillMaxWidth(), onClick = onCards)
                } else {
                    val detail = if (g.midTurnTrade) "Bonus armies from captured cards"
                    else buildString {
                        append("${inc.territories} for territories")
                        inc.continents.forEach { append(" · +${it.bonus} ${it.name}") }
                    }
                    Headline("Draft ${g.reinforcements} ${if (g.reinforcements == 1) "army" else "armies"}", "$detail. Tap your territories to place.")
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Segmented(listOf(1, 5, 0), s.placeAmount, { if (it == 0) "All" else "+$it" }, Modifier.weight(1f), vm::setPlaceAmount)
                        GoldButton("Auto", enabled = !s.busy, primary = false, onClick = vm::autoDraft)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        GoldButton("Cards (${g.player.cards.size})", Modifier.weight(1f), primary = false, onClick = onCards)
                        GoldButton("Undo", Modifier.weight(1f), enabled = s.canUndo && !s.busy, primary = false, onClick = vm::undo)
                    }
                }
            }

            Phase.ATTACK -> {
                if (s.selected >= 0 && s.target >= 0) {
                    val from = map.territories[s.selected]
                    val to = map.territories[s.target]
                    val maxDice = engine.maxDice(g, s.selected)
                    Text(
                        "${from.name} (${g.armies[from.id]})  ⚔  ${to.name} (${g.armies[to.id]})",
                        color = Palette.Ivory, fontWeight = FontWeight.Bold, fontSize = 15.sp, maxLines = 1,
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Dice", color = Palette.Muted, fontSize = 13.sp)
                        Spacer(Modifier.width(10.dp))
                        Segmented((1..3).toList(), s.dice.coerceAtMost(maxDice), { "$it" }, Modifier.weight(1f)) {
                            if (it <= maxDice) vm.setDice(it)
                        }
                        Spacer(Modifier.width(12.dp))
                        BattleDice(g)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        GoldButton("Attack", Modifier.weight(1f), enabled = !s.busy) { vm.setDice(s.dice.coerceAtMost(maxDice)); vm.attack() }
                        GoldButton("Blitz", Modifier.weight(1f), enabled = !s.busy, onClick = vm::blitz)
                        GoldButton("Cancel", enabled = !s.busy, primary = false, onClick = vm::clearSelection)
                    }
                } else {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Headline(
                                if (s.selected >= 0) "Attack from ${map.territories[s.selected].name}" else "Attack",
                                if (s.selected >= 0) "Tap a glowing enemy territory." else "Tap one of your territories, or an enemy to attack it from your strongest neighbour.",
                            )
                        }
                        BattleDice(g)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        GoldButton("Undo", Modifier.weight(1f), enabled = s.canUndo && !s.busy, primary = false, onClick = vm::undo)
                        GoldButton("End attack →", Modifier.weight(2f), enabled = !s.busy, onClick = vm::endAttack)
                    }
                }
            }

            Phase.OCCUPY -> {
                val o = g.occupy!!
                val range = engine.occupyRange(g)
                var count by remember(o) { mutableFloatStateOf(range.last.toFloat()) }
                Headline("${map.territories[o.to].name} conquered!", "Move armies in from ${map.territories[o.from].name}.")
                ArmySlider(range, count) { count = it }
                GoldButton("Move ${count.toInt()} armies", Modifier.fillMaxWidth()) { vm.occupy(count.toInt()) }
            }

            Phase.FORTIFY -> {
                if (s.selected >= 0 && s.target >= 0) {
                    val range = 1..(g.armies[s.selected] - 1)
                    var count by remember(s.selected, s.target) { mutableFloatStateOf(range.last.toFloat()) }
                    Headline(
                        "${map.territories[s.selected].name} → ${map.territories[s.target].name}",
                        "One fortifying move per turn, then your turn ends.",
                    )
                    ArmySlider(range, count) { count = it }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        GoldButton("Move ${count.toInt()} & end turn", Modifier.weight(2f)) { vm.fortify(count.toInt()) }
                        GoldButton("Cancel", Modifier.weight(1f), primary = false, onClick = vm::clearSelection)
                    }
                } else {
                    val rule = if (g.settings.fortifyRule == com.lysinger.conquest.game.FortifyRule.ADJACENT) "a neighbouring" else "any connected"
                    Headline(
                        if (s.selected >= 0) "Move from ${map.territories[s.selected].name}" else "Fortify",
                        if (s.selected >= 0) "Tap a glowing territory to move armies there." else "Optionally move armies from one territory to $rule territory you own.",
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        GoldButton("Undo", Modifier.weight(1f), enabled = s.canUndo && !s.busy, primary = false, onClick = vm::undo)
                        GoldButton("End turn", Modifier.weight(2f), enabled = !s.busy, onClick = vm::endTurn)
                    }
                }
            }

            Phase.GAME_OVER -> Headline("Game over", "${g.players[g.winner].name} wins.")
        }
    }
}

@Composable
private fun Headline(title: String, sub: String) {
    Column {
        Text(title, color = Palette.Ivory, fontWeight = FontWeight.Bold, fontSize = 16.sp)
        Text(sub, color = Palette.Muted, fontSize = 12.sp, lineHeight = 15.sp)
    }
}

@Composable
private fun ArmySlider(range: IntRange, value: Float, onChange: (Float) -> Unit) {
    if (range.first >= range.last) {
        Text("${range.first} ${if (range.first == 1) "army" else "armies"}", color = Palette.Muted, fontSize = 13.sp)
        return
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("${range.first}", color = Palette.Muted, fontSize = 12.sp)
        Slider(
            value = value,
            onValueChange = { onChange(it.toInt().toFloat().coerceIn(range.first.toFloat(), range.last.toFloat())) },
            valueRange = range.first.toFloat()..range.last.toFloat(),
            steps = (range.last - range.first - 1).coerceIn(0, 200),
            modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
            colors = SliderDefaults.colors(thumbColor = Palette.Gold, activeTrackColor = Palette.Gold),
        )
        Text("${range.last}", color = Palette.Muted, fontSize = 12.sp)
    }
}

@Composable
private fun BattleDice(g: Game) {
    val b = g.battle ?: return
    Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            b.attack.forEachIndexed { i, v -> DiceFace(v, true, lost = i < b.defend.size && v <= b.defend[i], size = 22.dp) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            b.defend.forEachIndexed { i, v -> DiceFace(v, false, lost = i < b.attack.size && b.attack[i] > v, size = 22.dp) }
        }
    }
}

@Composable
private fun CpuPanel(s: UiState, g: Game, vm: GameViewModel) {
    val map = vm.map
    val doing = when (g.phase) {
        Phase.CLAIM -> "is choosing a territory"
        Phase.PLACE -> "is deploying armies"
        Phase.DRAFT -> "is drafting ${g.reinforcements} armies"
        Phase.ATTACK, Phase.OCCUPY -> if (s.selected >= 0 && s.target >= 0)
            "attacks ${map.territories[s.target].name} from ${map.territories[s.selected].name}" else "is planning an attack"
        Phase.FORTIFY -> "is fortifying"
        Phase.GAME_OVER -> "won"
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        ColorDot(Palette.player(g.player.color), 14.dp)
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(g.player.name, color = Palette.Ivory, fontWeight = FontWeight.Bold, fontSize = 16.sp)
            Text(doing, color = Palette.Muted, fontSize = 12.sp, maxLines = 2)
        }
        BattleDice(g)
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Speed", color = Palette.Muted, fontSize = 12.sp)
        Spacer(Modifier.width(10.dp))
        Segmented(Speed.entries, s.speed, { it.label }, Modifier.weight(1f), vm::setSpeed)
    }
}

// ------------------------------------------------------------------ overlays

@Composable
private fun Handoff(g: Game, who: Int, onGo: () -> Unit) {
    val p = g.players[who]
    Box(
        Modifier.fillMaxSize().background(Palette.OceanDeep.copy(alpha = 0.97f)).clickable(enabled = false) {},
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(32.dp)) {
            ColorDot(Palette.player(p.color), 40.dp)
            Spacer(Modifier.height(18.dp))
            Text("Pass the device to", color = Palette.Muted, fontSize = 14.sp)
            Text(p.name, color = Palette.Ivory, fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold, fontSize = 30.sp)
            Spacer(Modifier.height(28.dp))
            GoldButton("Start my turn", Modifier.fillMaxWidth(0.7f), onClick = onGo)
        }
    }
}

@Composable
private fun CardsDialog(g: Game, vm: GameViewModel, canAct: Boolean, onDismiss: () -> Unit) {
    val me = if (g.player.isHuman) g.player else g.players.first { it.isHuman }
    var picked by remember(me.cards) { mutableStateOf(setOf<Int>()) }
    val chosen = me.cards.filter { it.id in picked }
    val valid = chosen.size == 3 && Engine.isSet(chosen)
    val canTrade = canAct && g.phase == Phase.DRAFT && valid
    val nextValue = if (g.settings.cardValues == CardValues.ESCALATING) "Next set is worth ${Engine.escalatingValue(g.trades)} armies"
    else "Sets: 3 Infantry 4 · 3 Cavalry 6 · 3 Artillery 8 · one of each 10"
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Color(0xFF102235),
        title = { Text(if (g.mustTrade && canAct) "Trade in a set" else "Your cards", color = Palette.Gold, fontFamily = FontFamily.Serif) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(nextValue, color = Palette.Muted, fontSize = 12.sp)
                if (me.cards.isEmpty()) {
                    Text("No cards yet. Conquer at least one territory in a turn to earn a card.", color = Palette.Ivory, fontSize = 14.sp)
                }
                me.cards.chunked(3).forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        row.forEach { c ->
                            CardTile(c, vm.map.territories.getOrNull(c.territory)?.name, c.id in picked, owned = c.territory >= 0 && g.owner[c.territory] == me.id) {
                                picked = if (c.id in picked) picked - c.id else if (picked.size < 3) picked + c.id else picked
                            }
                        }
                    }
                }
                Text(
                    "Trade 3 of a kind or one of each. Wilds match anything. Own a pictured territory for +2 armies there.",
                    color = Palette.Muted, fontSize = 11.sp, lineHeight = 14.sp,
                )
                if (chosen.size == 3 && !valid) Text("That's not a set.", color = Palette.AttackRed, fontSize = 12.sp)
            }
        },
        confirmButton = {
            TextButton(onClick = { vm.trade(picked.toList()); picked = emptySet() }, enabled = canTrade) {
                Text("Trade", color = if (canTrade) Palette.Gold else Palette.Muted, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            if (!(g.mustTrade && canAct)) TextButton(onClick = onDismiss) { Text("Close", color = Palette.Ivory) }
        },
    )
}

@Composable
private fun CardTile(c: Card, territory: String?, picked: Boolean, owned: Boolean, onClick: () -> Unit) {
    val glyph = when (c.kind) {
        CardKind.INFANTRY -> "♟"
        CardKind.CAVALRY -> "♞"
        CardKind.ARTILLERY -> "♜"
        CardKind.WILD -> "★"
    }
    val shape = RoundedCornerShape(10.dp)
    Column(
        Modifier
            .width(78.dp)
            .height(104.dp)
            .clip(shape)
            .background(if (picked) Palette.Gold else Palette.Parchment)
            .border(if (picked) 2.dp else 1.dp, if (picked) Palette.Ivory else Palette.GoldDeep, shape)
            .clickable(onClick = onClick)
            .padding(6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(c.kind.label.uppercase(), color = Palette.Ink, fontSize = 8.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
        Text(glyph, color = Palette.Ink, fontSize = 32.sp)
        Text(
            territory ?: "Wild",
            color = if (owned) Color(0xFF1E6B3A) else Palette.Ink,
            fontSize = 9.sp, fontWeight = if (owned) FontWeight.Bold else FontWeight.Normal,
            textAlign = TextAlign.Center, maxLines = 2, lineHeight = 10.sp,
        )
    }
}

@Composable
private fun GameMenu(s: UiState, vm: GameViewModel, onDismiss: () -> Unit) {
    var confirmAbandon by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Color(0xFF102235),
        title = { Text("Paused", color = Palette.Gold, fontFamily = FontFamily.Serif) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Computer speed", color = Palette.Muted, fontSize = 12.sp)
                Segmented(Speed.entries, s.speed, { it.label }, Modifier.fillMaxWidth(), vm::setSpeed)
                GoldButton("Resume", Modifier.fillMaxWidth(), onClick = onDismiss)
                GoldButton("How to play", Modifier.fillMaxWidth(), primary = false) { onDismiss(); vm.quitToMenu(); vm.go(Screen.RULES) }
                GoldButton("Save & exit to menu", Modifier.fillMaxWidth(), primary = false) { onDismiss(); vm.quitToMenu() }
                GoldButton(if (confirmAbandon) "Tap again to abandon" else "Abandon game", Modifier.fillMaxWidth(), primary = false) {
                    if (confirmAbandon) { onDismiss(); vm.abandonGame() } else confirmAbandon = true
                }
            }
        },
        confirmButton = {},
    )
}

@Composable
private fun LogDialog(g: Game, onDismiss: () -> Unit) {
    val list = rememberLazyListState(initialFirstVisibleItemIndex = (g.log.size - 1).coerceAtLeast(0))
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Color(0xFF102235),
        title = { Text("War journal", color = Palette.Gold, fontFamily = FontFamily.Serif) },
        text = {
            LazyColumn(state = list, modifier = Modifier.heightIn(max = 420.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                items(g.log) { e ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (e.player >= 0) ColorDot(Palette.player(g.players[e.player].color), 8.dp) else Spacer(Modifier.width(8.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(logText(e.text), color = Palette.Ivory, fontSize = 13.sp)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close", color = Palette.Gold) } },
    )
}

@Composable
private fun GameOverDialog(g: Game, vm: GameViewModel) {
    val w = g.players[g.winner]
    val humanWon = w.isHuman
    AlertDialog(
        onDismissRequest = {},
        containerColor = Color(0xFF102235),
        title = {
            Text(
                when { humanWon -> "Victory!"; g.players.any { it.isHuman } -> "Defeat"; else -> "${w.name} wins" },
                color = Palette.Gold, fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold, fontSize = 28.sp,
            )
        },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "${w.name} conquered ${if (g.settings.dominationPercent >= 100) "the world" else "${g.settings.dominationPercent}% of the world"} in ${g.round} rounds.",
                    color = Palette.Ivory, fontSize = 15.sp,
                )
                Spacer(Modifier.height(4.dp))
                g.players.sortedByDescending { if (it.id == g.winner) 1000 else it.conquests }.forEach { p ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        ColorDot(Palette.player(p.color), 10.dp)
                        Spacer(Modifier.width(8.dp))
                        Text(p.name, color = Palette.Ivory, fontSize = 13.sp, modifier = Modifier.weight(1f))
                        val fate = when {
                            p.id == g.winner -> "winner"
                            !p.alive && p.eliminatedBy >= 0 -> "fell to ${g.players[p.eliminatedBy].name}"
                            else -> "survived"
                        }
                        Text("${p.conquests} conquests · $fate", color = Palette.Muted, fontSize = 11.sp)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { vm.go(Screen.SETUP) }) { Text("New game", color = Palette.Gold, fontWeight = FontWeight.Bold) } },
        dismissButton = { TextButton(onClick = vm::abandonGame) { Text("Menu", color = Palette.Ivory) } },
    )
}

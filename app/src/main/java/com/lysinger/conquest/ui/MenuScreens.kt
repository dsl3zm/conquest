package com.lysinger.conquest.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lysinger.conquest.game.CardValues
import com.lysinger.conquest.game.ClaimMode
import com.lysinger.conquest.game.Controller
import com.lysinger.conquest.game.Difficulty
import com.lysinger.conquest.game.FortifyRule
import com.lysinger.conquest.game.GameViewModel
import com.lysinger.conquest.game.Maps
import com.lysinger.conquest.game.Screen
import com.lysinger.conquest.game.Seat

// ------------------------------------------------------------------ main menu

@Composable
fun MenuScreen(vm: GameViewModel) {
    val s by vm.state.collectAsStateWithLifecycle()
    val preview = remember { Maps.get("the_ring") }
    Box(Modifier.fillMaxSize().background(Palette.oceanBrush)) {
        MapView(preview, null, Modifier.fillMaxSize().alpha(0.16f), interactive = false, showLabels = false)
        Column(
            Modifier.fillMaxSize().systemBarsPadding().padding(28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Text(
                "CONQUEST",
                color = Palette.Gold, fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold,
                fontSize = 48.sp, letterSpacing = 8.sp,
            )
            Text("A game of world domination", color = Palette.Ivory.copy(alpha = 0.8f), fontSize = 14.sp, letterSpacing = 1.sp)
            Spacer(Modifier.height(48.dp))
            val w = Modifier.fillMaxWidth(0.8f)
            if (s.hasSave) {
                GoldButton("Continue", w, onClick = vm::continueGame)
                Spacer(Modifier.height(12.dp))
            }
            GoldButton("New game", w, primary = !s.hasSave) { vm.go(Screen.SETUP) }
            Spacer(Modifier.height(12.dp))
            GoldButton("How to play", w, primary = false) { vm.go(Screen.RULES) }
            Spacer(Modifier.height(36.dp))
            if (s.stats.played > 0) {
                Text(
                    "${s.stats.won} wins in ${s.stats.played} games · ${s.stats.conquests} territories conquered",
                    color = Palette.Muted, fontSize = 12.sp, textAlign = TextAlign.Center,
                )
            }
        }
    }
}

// ------------------------------------------------------------------ new game setup

@Composable
fun SetupScreen(vm: GameViewModel) {
    val s by vm.state.collectAsStateWithLifecycle()
    val set = s.setup
    val maps = remember { Maps.all() }
    Column(Modifier.fillMaxSize().background(Palette.oceanBrush).systemBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("‹", color = Palette.Gold, fontSize = 30.sp, modifier = Modifier.clickable { vm.go(Screen.MENU) }.padding(end = 12.dp))
            Text("New game", color = Palette.Gold, fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold, fontSize = 24.sp)
        }
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            SectionTitle("Map")
            LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                items(maps) { m ->
                    val on = m.id == set.mapId
                    val shape = RoundedCornerShape(14.dp)
                    Column(
                        Modifier
                            .width(190.dp)
                            .clip(shape)
                            .background(Color(0x44000000))
                            .border(if (on) 2.dp else 1.dp, if (on) Palette.Gold else Palette.PanelLine, shape)
                            .clickable { vm.updateSetup { it.copy(mapId = m.id) } }
                            .padding(8.dp),
                    ) {
                        MapView(m, null, Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(10.dp)), interactive = false, showLabels = false)
                        Spacer(Modifier.height(6.dp))
                        Text(m.title, color = Palette.Ivory, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                        Text("${m.size} territories · ${m.continents.size} continents", color = Palette.Gold, fontSize = 11.sp)
                        Text(m.blurb, color = Palette.Muted, fontSize = 11.sp, lineHeight = 14.sp, minLines = 3, maxLines = 3)
                    }
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                SectionTitle("Players (${set.seats.size})")
                Spring()
                SmallButton("−", enabled = set.seats.size > 2) {
                    vm.updateSetup { it.copy(seats = it.seats.dropLast(1)) }
                }
                Spacer(Modifier.width(8.dp))
                SmallButton("+", enabled = set.seats.size < 6) {
                    vm.updateSetup { st ->
                        val color = (0..5).first { c -> st.seats.none { it.color == c } }
                        val name = GameViewModel.CPU_NAMES.first { n -> st.seats.none { it.name == n } }
                        st.copy(seats = st.seats + Seat(name, color, Controller.CPU))
                    }
                }
            }
            set.seats.forEachIndexed { i, seat -> SeatRow(i, seat, vm) }

            SectionTitle("Rules")
            Option("Starting territories") {
                Segmented(ClaimMode.entries, set.claimMode, { it.label }, Modifier.fillMaxWidth()) { m -> vm.updateSetup { it.copy(claimMode = m) } }
            }
            Option("Fortify moves") {
                Segmented(FortifyRule.entries, set.fortifyRule, { it.label }, Modifier.fillMaxWidth()) { m -> vm.updateSetup { it.copy(fortifyRule = m) } }
            }
            Option("Card set values") {
                Segmented(CardValues.entries, set.cardValues, { it.label }, Modifier.fillMaxWidth()) { m -> vm.updateSetup { it.copy(cardValues = m) } }
            }
            Option("Victory") {
                Segmented(listOf(100, 75, 60), set.dominationPercent, { if (it == 100) "World" else "$it%" }, Modifier.fillMaxWidth()) { m ->
                    vm.updateSetup { it.copy(dominationPercent = m) }
                }
            }
            Spacer(Modifier.height(4.dp))
        }
        GoldButton(
            "Start the war",
            Modifier.fillMaxWidth().padding(16.dp),
            onClick = vm::startGame,
        )
    }
}

@Composable
private fun SeatRow(i: Int, seat: Seat, vm: GameViewModel) {
    val shape = RoundedCornerShape(12.dp)
    Column(
        Modifier.fillMaxWidth().clip(shape).background(Color(0x33000000)).border(1.dp, Palette.PanelLine, shape).padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            // Tap the colour to cycle through the free ones.
            ColorDot(
                Palette.player(seat.color), 22.dp,
                Modifier.clickable {
                    vm.updateSetup { st ->
                        val used = st.seats.map { it.color }.toSet()
                        val next = (1..6).map { (seat.color + it) % 6 }.first { it !in used || it == seat.color }
                        st.copy(seats = st.seats.mapIndexed { j, x -> if (j == i) x.copy(color = next) else x })
                    }
                },
            )
            Spacer(Modifier.width(10.dp))
            BasicTextField(
                value = seat.name,
                onValueChange = { v -> vm.updateSetup { st -> st.copy(seats = st.seats.mapIndexed { j, x -> if (j == i) x.copy(name = v.take(16)) else x }) } },
                singleLine = true,
                textStyle = TextStyle(color = Palette.Ivory, fontSize = 16.sp, fontWeight = FontWeight.SemiBold),
                cursorBrush = SolidColor(Palette.Gold),
                modifier = Modifier.weight(1f),
            )
            Segmented(Controller.entries, seat.controller, { if (it == Controller.HUMAN) "Human" else "CPU" }, Modifier.width(150.dp)) { c ->
                vm.updateSetup { st ->
                    st.copy(seats = st.seats.mapIndexed { j, x ->
                        if (j != i) x else {
                            val rename = when {
                                c == Controller.HUMAN && x.name in GameViewModel.CPU_NAMES -> "Player ${i + 1}"
                                c == Controller.CPU && x.controller == Controller.HUMAN ->
                                    GameViewModel.CPU_NAMES.first { n -> st.seats.none { it.name == n } }
                                else -> x.name
                            }
                            x.copy(controller = c, name = rename)
                        }
                    })
                }
            }
        }
        if (seat.controller == Controller.CPU) {
            Segmented(Difficulty.entries, seat.difficulty, { it.label }, Modifier.fillMaxWidth()) { d ->
                vm.updateSetup { st -> st.copy(seats = st.seats.mapIndexed { j, x -> if (j == i) x.copy(difficulty = d) else x }) }
            }
        }
    }
}

@Composable
private fun Option(label: String, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Text(label, color = Palette.Muted, fontSize = 12.sp)
        content()
    }
}

@Composable
private fun SmallButton(text: String, enabled: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.size(34.dp).alpha(if (enabled) 1f else 0.35f).clip(RoundedCornerShape(8.dp))
            .background(Color(0x44000000)).border(1.dp, Palette.PanelLine, RoundedCornerShape(8.dp))
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Text(text, color = Palette.Gold, fontSize = 20.sp, fontWeight = FontWeight.Bold) }
}

// ------------------------------------------------------------------ rules

@Composable
fun RulesScreen(vm: GameViewModel) {
    val sections = listOf(
        "Goal" to "Conquer every territory on the map (or the share you chose under Victory) by eliminating your rivals.",
        "Setup" to "With Draft picks, players take turns claiming one empty territory at a time. With Random deal, territories are dealt out. " +
            "Then everyone takes turns deploying their remaining starting armies one at a time onto their own territories.",
        "1 · Draft" to "Each turn starts with reinforcements: your territories ÷ 3 (minimum 3), plus the bonus of every continent you hold entirely " +
            "(shown next to its name on the map). Tap your territories to place them — use +5 or All to go faster.",
        "2 · Attack" to "Tap one of your territories with 2+ armies, then a glowing neighbour. Attackers roll up to 3 dice (one fewer than the armies " +
            "there), defenders up to 2. The highest dice are compared in pairs; each loss removes one army, and the defender wins ties. " +
            "Blitz keeps rolling until you win or run out. When you take a territory, move in at least as many armies as you rolled. " +
            "Dashed lines are sea routes; on the world maps, some leave one edge and come back in at the other.",
        "3 · Fortify" to "Once per turn you may move armies from one territory to another you own — to a neighbour, or along any chain of your " +
            "territories with the Connected rule. That ends your turn.",
        "Cards" to "Conquer at least one territory in a turn to earn a card. Trade 3 of a kind or one of each kind (wilds match anything) for " +
            "extra armies during your draft; escalating sets are worth 4, 6, 8, 10, 12, 15, then +5 each. Owning a territory pictured on a " +
            "traded card puts 2 bonus armies there. Holding 5 or more cards forces a trade. Eliminate a player and you take their cards.",
        "Pass and play" to "Set more than one seat to Human to play on one device. Each human's turn starts behind a hand-off screen.",
        "Controls" to "Pinch to zoom, drag to pan, tap ⤢ to reset. Territory names appear as you zoom in. The world and United States maps play in landscape; tap ⟳ to flip. The ☷ button opens the war journal.",
    )
    Column(Modifier.fillMaxSize().background(Palette.oceanBrush).systemBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("‹", color = Palette.Gold, fontSize = 30.sp, modifier = Modifier.clickable { vm.go(Screen.MENU) }.padding(end = 12.dp))
            Text("How to play", color = Palette.Gold, fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold, fontSize = 24.sp)
        }
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            sections.forEach { (title, body) ->
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    SectionTitle(title)
                    Text(body, color = Palette.Ivory, fontSize = 14.sp, lineHeight = 20.sp)
                }
            }
            Spacer(Modifier.height(20.dp))
        }
    }
}

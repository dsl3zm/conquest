package com.lysinger.conquest

import android.content.pm.ActivityInfo
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.lysinger.conquest.game.GameViewModel
import com.lysinger.conquest.game.Screen
import com.lysinger.conquest.ui.ConquestTheme
import com.lysinger.conquest.ui.GameScreen
import com.lysinger.conquest.ui.MenuScreen
import com.lysinger.conquest.ui.RulesScreen
import com.lysinger.conquest.ui.SetupScreen

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
        )
        super.onCreate(savedInstanceState)
        setContent {
            ConquestTheme {
                val vm: GameViewModel = viewModel()
                val s by vm.state.collectAsStateWithLifecycle()
                LaunchedEffect(s.screen, s.landscape) {
                    requestedOrientation = if (s.screen == Screen.GAME && s.landscape) ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                    else ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                }
                BackHandler(enabled = s.screen != Screen.MENU) {
                    if (s.screen == Screen.GAME) vm.quitToMenu() else vm.go(Screen.MENU)
                }
                when (s.screen) {
                    Screen.MENU -> MenuScreen(vm)
                    Screen.SETUP -> SetupScreen(vm)
                    Screen.RULES -> RulesScreen(vm)
                    Screen.GAME -> GameScreen(vm)
                }
            }
        }
    }
}

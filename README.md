# Conquest

A turn-based world-domination strategy game for Android, built with Kotlin 2.5 and Jetpack Compose (AGP 9.5, Gradle 9.9), targeting Java 25.

## Features

- **Seven maps**
  - Real geography: Planet Earth (66 territories), Pacific World (38) and United States (46; the smallest states are teamed up). These play in landscape
  - Invented worlds: The Old World (42), Archipelago (32), Twin Crowns (24) and The Ring (36), generated as Voronoi cells
  - Borders and adjacency always match what's drawn; dashed lines are sea routes
- **Setup**: draft picks (take turns claiming territories) or a random deal, then take turns deploying starting armies; auto-pick and auto-deploy if you're in a hurry
- **Turns**: Draft (territories ÷ 3, min 3, plus continent bonuses) → Attack (1–3 dice vs 1–2, single roll or blitz, occupy after conquest) → Fortify (adjacent or connected)
- **Cards**: earned for conquering in a turn; trade sets for escalating or fixed values, +2 on owned territories, forced trade at 5, take the cards of players you eliminate
- **2–6 players**: any mix of humans (pass-and-play with a hand-off screen) and CPU opponents at Easy, Normal or Hard
- **Options**: victory at world domination, 75% or 60%; CPU speed
- Pinch-zoom and pan the map, undo during your draft, war journal, autosave and resume, lifetime stats

## Build & run

Requirements: JDK 25, Android SDK (API 37), a device with USB debugging enabled.

```bash
./gradlew installDebug        # build and install on the connected device
./gradlew testDebugUnitTest   # maps, rules and full CPU-vs-CPU games
```

## Project layout

```
app/src/main/java/com/lysinger/conquest/
├── game/   Map generation, map specs, rules engine (immutable state), CPU AI, save format, GameViewModel
└── ui/     Compose screens: menu, game setup, map canvas, game screen, rules
```

## Real-geography maps

`tools/build_maps.py` (standard-library Python) writes `app/src/main/resources/maps/*.txt` from public outline data: Natural Earth
countries and US Census Bureau states, as packaged by `world-atlas` and `us-atlas`. The source files aren't kept in this repo; their
URLs are at the top of the script. Territories are the game's own regions, chosen for play.

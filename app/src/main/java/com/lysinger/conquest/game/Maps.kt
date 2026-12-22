package com.lysinger.conquest.game

/** The built-in maps: invented worlds generated from specs ([MapGen]) and real geography ([MapFile]). Results are cached. */
object Maps {

    private val oldWorld = MapSpec(
        id = "old_world",
        title = "The Old World",
        blurb = "Six continents, 42 territories. The classic-sized war.",
        seed = 4207,
        continents = listOf(
            ContinentSpec(
                "Northreach", 230f, 240f, 200f, 165f,
                listOf("Frosthold", "Whitepeak", "Ravenmoor", "Elkwood", "Grayhaven", "Pinegate", "Stormwatch", "Iceford", "Wolfden"),
            ),
            ContinentSpec(
                "Ironmarch", 645f, 205f, 172f, 145f,
                listOf("Ironhold", "Ashford", "Brightwater", "Kingsreach", "Duskvale", "Highcastle", "Coldharbor"),
            ),
            ContinentSpec(
                "Greatsteppe", 720f, 625f, 225f, 200f,
                listOf(
                    "Khar Tol", "Amberfield", "Jadewall", "Saltpan", "Redcliff", "Skyreach",
                    "Lotus Bay", "Tenrivers", "Horsecamp", "Silkroad", "Moonwell", "Dragonback",
                ),
            ),
            ContinentSpec(
                "Emberlands", 285f, 645f, 158f, 150f,
                listOf("Sunforge", "Cinderfall", "Ochre Coast", "Baobab", "Lionmane", "Dunehaven"),
            ),
            ContinentSpec(
                "Verdant South", 255f, 1030f, 122f, 128f,
                listOf("Rainreach", "Jaguar Hills", "Emerald Delta", "Condor Peak"),
            ),
            ContinentSpec(
                "Sunward Isles", 760f, 1065f, 130f, 118f,
                listOf("Coralreef", "Pearlhaven", "Tidewater", "Saltbreeze"),
            ),
        ),
        seaLinks = listOf(
            "Northreach" to "Ironmarch", "Northreach" to "Emberlands", "Ironmarch" to "Greatsteppe",
            "Ironmarch" to "Emberlands", "Emberlands" to "Greatsteppe", "Emberlands" to "Verdant South",
            "Verdant South" to "Sunward Isles", "Greatsteppe" to "Sunward Isles",
        ),
    )

    private val archipelago = MapSpec(
        id = "archipelago",
        title = "Archipelago",
        blurb = "Eight islands, 32 territories. Every frontier is a sea crossing.",
        seed = 3109,
        continents = listOf(
            ContinentSpec("Isle of Gulls", 190f, 180f, 122f, 118f, listOf("Gullcliff", "Saltmarsh", "Netmender", "Foghorn")),
            ContinentSpec("Amberisle", 520f, 150f, 126f, 114f, listOf("Amberport", "Resin Hills", "Waspwood", "Honeycove")),
            ContinentSpec("Kraken Rocks", 840f, 255f, 118f, 126f, listOf("Inkdeep", "Tentacle Point", "Shellcastle", "Barnacle Bay")),
            ContinentSpec("Westwind", 200f, 545f, 120f, 128f, listOf("Windmill Downs", "Sailmaker", "Driftwood", "Lighthouse")),
            ContinentSpec("Crown Atoll", 560f, 525f, 140f, 132f, listOf("Crownport", "Lagoon", "Palmgrove", "Spice Market", "Reef Gate")),
            ContinentSpec("Smugglers' Key", 180f, 890f, 106f, 104f, listOf("Rum Cove", "Hidden Dock", "Lantern Rock")),
            ContinentSpec("Volcano Isle", 530f, 905f, 124f, 120f, listOf("Ashcone", "Lava Fields", "Obsidian", "Hot Springs")),
            ContinentSpec("Turtle Shoals", 855f, 725f, 118f, 126f, listOf("Shellback", "Seagrass", "Turtle Beach", "Sandbar")),
        ),
        seaLinks = listOf(
            "Isle of Gulls" to "Amberisle", "Amberisle" to "Kraken Rocks", "Isle of Gulls" to "Westwind",
            "Amberisle" to "Crown Atoll", "Kraken Rocks" to "Crown Atoll", "Kraken Rocks" to "Turtle Shoals",
            "Westwind" to "Crown Atoll", "Westwind" to "Smugglers' Key", "Crown Atoll" to "Volcano Isle",
            "Crown Atoll" to "Turtle Shoals", "Smugglers' Key" to "Volcano Isle", "Volcano Isle" to "Turtle Shoals",
        ),
    )

    private val twinCrowns = MapSpec(
        id = "twin_crowns",
        title = "Twin Crowns",
        blurb = "Two kingdoms, four realms, 24 territories. Quick and brutal.",
        seed = 2402,
        continents = listOf(
            ContinentSpec("Highcrown", 265f, 330f, 165f, 150f, listOf("Highcrown Keep", "Eagle Pass", "Snowmere", "Hollow Oak", "Bellmont", "Tarn")),
            ContinentSpec("Lowcrown", 275f, 630f, 165f, 150f, listOf("Lowcrown Keep", "Willowbank", "Millbrook", "Fenwick", "Oxbridge", "Hayfield")),
            ContinentSpec("Sunthrone", 740f, 380f, 165f, 150f, listOf("Sunthrone Keep", "Marigold", "Copper Hill", "Saffron Dunes", "Brasswater", "Kestrel Rise")),
            ContinentSpec("Moonthrone", 730f, 680f, 165f, 150f, listOf("Moonthrone Keep", "Silverpine", "Nightshade", "Owlmoor", "Starfall", "Mistwood")),
        ),
        seaLinks = listOf(
            "Highcrown" to "Lowcrown", "Sunthrone" to "Moonthrone",
            "Highcrown" to "Sunthrone", "Lowcrown" to "Moonthrone", "Lowcrown" to "Sunthrone",
        ),
    )

    private val ring: MapSpec = run {
        val c = Pt(500f, 650f)
        val ringNames = listOf(
            "Frostring" to listOf("Glacier Bay", "Hoarfrost", "Snowhare", "Icewind", "Rimeholt"),
            "Thornring" to listOf("Brambleton", "Thistledown", "Rosethorn", "Nettlefield", "Hawthorn"),
            "Sandring" to listOf("Mirage", "Scorpion Gulch", "Oasis", "Sunstone", "Duneharrow"),
            "Tidering" to listOf("Kelp Forest", "Wavecrest", "Saltspray", "Harborlight", "Undertow"),
            "Stonering" to listOf("Granite Hall", "Quarry", "Slate Hills", "Marblegate", "Flintridge"),
            "Wildring" to listOf("Fernwood", "Mossglen", "Stag Run", "Bearclaw", "Wildflower"),
        )
        val ringConts = ringNames.mapIndexed { i, (name, terr) ->
            val p = MapGen.ring(c.x, c.y, 365f, i, 6)
            ContinentSpec(name, p.x, p.y, 138f, 134f, terr)
        }
        val heart = ContinentSpec(
            "The Heart", c.x, c.y, 150f, 150f,
            listOf("Heartstone", "Oracle's Rest", "Spire", "Godsgate", "Sanctum", "Ember Altar"),
        )
        MapSpec(
            id = "the_ring",
            title = "The Ring",
            blurb = "Six realms circle a sacred island. Whoever holds the Heart is everyone's enemy.",
            seed = 3606,
            continents = ringConts + heart,
            seaLinks = ringNames.indices.flatMap { i ->
                listOf(ringNames[i].first to ringNames[(i + 1) % 6].first, ringNames[i].first to "The Heart")
            },
        )
    }

    private val builders: Map<String, () -> GameMap> = linkedMapOf(
        "old_world" to { MapGen.build(oldWorld) },
        "earth" to {
            MapFile.load("earth", "Planet Earth", "The whole world in 66 territories, from Klondike to Aotearoa. An epic.")
        },
        "pacific_world" to {
            MapFile.load("pacific_world", "Pacific World", "Earth with the Pacific at its heart. 38 big territories for a faster world war.")
        },
        "usa" to {
            MapFile.load("usa", "United States", "Coast to coast across all 50 states, with the smallest ones teamed up.")
        },
        "archipelago" to { MapGen.build(archipelago) },
        "twin_crowns" to { MapGen.build(twinCrowns) },
        "the_ring" to { MapGen.build(ring) },
    )

    val ids: List<String> = builders.keys.toList()

    private val cache = mutableMapOf<String, GameMap>()

    fun get(id: String): GameMap = synchronized(cache) {
        cache.getOrPut(id) { builders.getValue(id)() }
    }

    fun all(): List<GameMap> = ids.map { get(it) }
}

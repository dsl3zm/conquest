package com.lysinger.conquest.game

import org.json.JSONArray
import org.json.JSONObject

/** Saves a game in progress as JSON (the map itself is rebuilt from its id). */
object Save {
    private fun ints(l: List<Int>) = JSONArray().apply { l.forEach { put(it) } }
    private fun JSONArray.ints() = List(length()) { getInt(it) }

    private fun card(c: Card) = JSONObject().put("id", c.id).put("k", c.kind.name).put("t", c.territory)
    private fun cards(l: List<Card>) = JSONArray().apply { l.forEach { put(card(it)) } }
    private fun JSONArray.cards() = List(length()) {
        val o = getJSONObject(it)
        Card(o.getInt("id"), CardKind.valueOf(o.getString("k")), o.getInt("t"))
    }

    fun encode(g: Game): String {
        val s = g.settings
        val settings = JSONObject()
            .put("map", s.mapId)
            .put("claim", s.claimMode.name)
            .put("fortify", s.fortifyRule.name)
            .put("cards", s.cardValues.name)
            .put("dom", s.dominationPercent)
            .put("seats", JSONArray().apply {
                s.seats.forEach {
                    put(JSONObject().put("n", it.name).put("c", it.color).put("ctl", it.controller.name).put("d", it.difficulty.name))
                }
            })
        val players = JSONArray().apply {
            g.players.forEach {
                put(
                    JSONObject().put("id", it.id).put("n", it.name).put("c", it.color)
                        .put("ctl", it.controller.name).put("d", it.difficulty.name)
                        .put("cards", cards(it.cards)).put("alive", it.alive)
                        .put("conq", it.conquests).put("by", it.eliminatedBy)
                )
            }
        }
        val o = g.occupy
        return JSONObject()
            .put("v", 1)
            .put("settings", settings)
            .put("players", players)
            .put("owner", ints(g.owner))
            .put("armies", ints(g.armies))
            .put("current", g.current)
            .put("phase", g.phase.name)
            .put("pool", ints(g.pool))
            .put("first", g.firstPlayer)
            .put("reinf", g.reinforcements)
            .put("deck", cards(g.deck))
            .put("discard", cards(g.discard))
            .put("trades", g.trades)
            .put("conq", g.conqueredThisTurn)
            .put("occ", if (o == null) JSONObject.NULL else ints(listOf(o.from, o.to, o.min)))
            .put("mid", g.midTurnTrade)
            .put("round", g.round)
            .put("winner", g.winner)
            .put("log", JSONArray().apply { g.log.takeLast(40).forEach { put(JSONObject().put("p", it.player).put("t", it.text)) } })
            .toString()
    }

    fun decode(json: String): Game? = runCatching {
        val r = JSONObject(json)
        val s = r.getJSONObject("settings")
        val seatsJ = s.getJSONArray("seats")
        val settings = Settings(
            mapId = s.getString("map"),
            seats = List(seatsJ.length()) {
                val o = seatsJ.getJSONObject(it)
                Seat(o.getString("n"), o.getInt("c"), Controller.valueOf(o.getString("ctl")), Difficulty.valueOf(o.getString("d")))
            },
            claimMode = ClaimMode.valueOf(s.getString("claim")),
            fortifyRule = FortifyRule.valueOf(s.getString("fortify")),
            cardValues = CardValues.valueOf(s.getString("cards")),
            dominationPercent = s.getInt("dom"),
        )
        val pj = r.getJSONArray("players")
        val players = List(pj.length()) {
            val o = pj.getJSONObject(it)
            Player(
                o.getInt("id"), o.getString("n"), o.getInt("c"),
                Controller.valueOf(o.getString("ctl")), Difficulty.valueOf(o.getString("d")),
                o.getJSONArray("cards").cards(), o.getBoolean("alive"), o.getInt("conq"), o.getInt("by"),
            )
        }
        val occ = r.optJSONArray("occ")?.ints()
        val logJ = r.getJSONArray("log")
        Game(
            settings = settings,
            players = players,
            owner = r.getJSONArray("owner").ints(),
            armies = r.getJSONArray("armies").ints(),
            current = r.getInt("current"),
            phase = Phase.valueOf(r.getString("phase")),
            pool = r.getJSONArray("pool").ints(),
            firstPlayer = r.getInt("first"),
            reinforcements = r.getInt("reinf"),
            deck = r.getJSONArray("deck").cards(),
            discard = r.getJSONArray("discard").cards(),
            trades = r.getInt("trades"),
            conqueredThisTurn = r.getBoolean("conq"),
            occupy = occ?.let { Occupy(it[0], it[1], it[2]) },
            midTurnTrade = r.getBoolean("mid"),
            round = r.getInt("round"),
            winner = r.getInt("winner"),
            log = List(logJ.length()) { val o = logJ.getJSONObject(it); LogEntry(o.getInt("p"), o.getString("t")) },
        ).also { Maps.get(it.settings.mapId) }
    }.getOrNull()
}

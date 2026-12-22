package com.aismart.summarypro.data.dashboard

import org.junit.Assert.*
import org.junit.Test

class DashboardTest {
    private val json = """{"matches":[
      {"id":1,"utcDate":"2026-12-22T20:00:00Z","status":"TIMED","competition":{"name":"Premier League"},
       "homeTeam":{"shortName":"A","tla":"AAA","crest":"https://x/1.png"},"awayTeam":{"name":"B","crest":null},
       "score":{"fullTime":{"home":null,"away":null}}},
      {"id":2,"utcDate":"2026-12-21T20:00:00Z","status":"FINISHED","homeTeam":{},"awayTeam":{},
       "score":{"duration":"PENALTY_SHOOTOUT","fullTime":{"home":5,"away":4},"regularTime":{"home":1,"away":1},
       "extraTime":{"home":0,"away":0},"penalties":{"home":4,"away":3}}}]}"""

    @Test fun matches() {
        val (a, b) = parseMatches(json)
        assertEquals(Phase.UPCOMING, a.phase)
        assertNull(a.homeGoals)
        assertEquals("", a.away.crest)
        assertEquals(1, b.homeGoals); assertEquals(1, b.awayGoals); assertEquals(4, b.homePens)
        assertTrue(thaiKickoff(a.utcMs).contains("03:00")) // UTC+7
    }

    @Test fun emptyIsEmptyButErrorBodyThrows() {
        assertTrue(parseMatches("""{"matches":[]}""").isEmpty())
        assertThrows(Exception::class.java) { parseMatches("""{"message":"bad token"}""") }
        assertThrows(Exception::class.java) { parseWeather("{}") }
    }

    @Test fun weather() {
        val w = parseWeather("""{"current":{"temperature_2m":31.4,"relative_humidity_2m":60,"weather_code":3,"is_day":1},
            "hourly":{"precipitation_probability":[null]}}""")
        assertEquals(31.4, w.temp, 0.001)
        assertNull(w.rainChance); assertNull(w.feels)
        assertEquals("เมฆมาก", weatherText(w.code, w.isDay).second)
    }

    @Test fun colorsAndRefresh() {
        assertEquals(0xFF2F5BEAL, tempColor(-10f))
        assertEquals(0xFFB91C1CL, tempColor(60f))
        assertEquals(0xFFFB923CL, tempColor(30f))
        assertEquals(0.5f, tempFraction(22.5f), 0.001f)
        assertEquals(77, PROVINCES.size)
        assertEquals(15 * MINUTE, footballTtl(emptyList(), 0))
        val m = parseMatches(json)
        assertEquals(2 * MINUTE, footballTtl(m, m[0].utcMs))
    }
}

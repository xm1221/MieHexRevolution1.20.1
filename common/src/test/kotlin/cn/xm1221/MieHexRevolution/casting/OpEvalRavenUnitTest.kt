package cn.xm1221.MieHexRevolution.casting

import at.petrak.hexcasting.api.casting.math.HexDir
import at.petrak.hexcasting.api.casting.math.HexPattern
import com.google.gson.JsonParser
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.nio.file.Files
import java.nio.file.Path

class OpEvalRavenUnitTest {

    @Test
    fun `eval_raven pattern EAST aweedww has valid geometry without overlapping edges`() {
        val pattern = HexPattern.fromAngles("aweedww", HexDir.EAST)
        assertEquals("aweedww", pattern.anglesSignature())
        assertEquals(HexDir.EAST, pattern.startDir)

        val positions = pattern.positions()
        assertEquals(9, positions.size)

        val directedEdges = positions.zipWithNext().map { (a, b) ->
            // Canonical undirected edge between adjacent hex coordinates
            if (a.q < b.q || (a.q == b.q && a.r <= b.r)) a to b else b to a
        }
        assertEquals(8, directedEdges.size)
        assertEquals(8, directedEdges.toSet().size, "Pattern must not retrace any edge")
    }

    @Test
    fun `eval_raven patchouli entry and localizations exist and parse cleanly`() {
        val resources = Path.of("src", "main", "resources")
        val entryPath = resources.resolve(
            "assets/hexcasting/patchouli_books/thehexbook/en_us/entries/patterns/list_patterns.json",
        )
        val entryObj = JsonParser.parseString(Files.readString(entryPath)).asJsonObject
        val pages = entryObj.getAsJsonArray("pages")
        val ravenPage = pages
            .map { it.asJsonObject }
            .firstOrNull { it.get("op_id")?.asString == "miehex_revolution:eval_raven" }
        assertTrue(ravenPage != null, "list_patterns.json should contain miehex_revolution:eval_raven")
        assertEquals("[pattern]", ravenPage!!.get("input").asString)
        assertEquals("many", ravenPage.get("output").asString)
        assertEquals("miehex_revolution.page.eval_raven", ravenPage.get("text").asString)

        for (lang in listOf("en_us", "zh_cn", "lzh")) {
            val langPath = resources.resolve("assets/miehex_revolution/lang/$lang.json")
            val langObj = JsonParser.parseString(Files.readString(langPath)).asJsonObject
            assertTrue(
                langObj.has("hexcasting.action.miehex_revolution:eval_raven"),
                "$lang.json missing action name for eval_raven",
            )
            assertTrue(
                langObj.has("miehex_revolution.page.eval_raven"),
                "$lang.json missing page text for eval_raven",
            )
        }
    }
}

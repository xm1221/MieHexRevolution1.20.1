package cn.xm1221.MieHexRevolution.casting

import at.petrak.hexcasting.api.casting.math.HexCoord
import at.petrak.hexcasting.api.casting.math.HexDir
import at.petrak.hexcasting.api.casting.math.HexPattern
import com.google.gson.JsonParser
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.nio.file.Files
import java.nio.file.Path

class OpArtificialNatureUnitTest {

    private fun canonicalEdges(pattern: HexPattern): Set<Pair<HexCoord, HexCoord>> {
        val raw = pattern.positions().zipWithNext().map { (a, b) ->
            if (a.q < b.q || (a.q == b.q && a.r <= b.r)) a to b else b to a
        }
        return raw.toSet()
    }

    private fun shapeKey(pattern: HexPattern): Set<Pair<Pair<Int, Int>, Pair<Int, Int>>> {
        val coords = pattern.positions()
        val edges = coords.zipWithNext()
        var best: Set<Pair<Pair<Int, Int>, Pair<Int, Int>>>? = null
        // Check all 6 hex rotations, translation-normalized.
        fun rotate(c: HexCoord, steps: Int): Pair<Int, Int> {
            var q = c.q
            var r = c.r
            repeat(steps) {
                val nq = -r
                val nr = q + r
                q = nq
                r = nr
            }
            return q to r
        }
        for (rot in 0 until 6) {
            val rotated = coords.map { rotate(it, rot) }
            val minQ = rotated.minOf { it.first }
            val minR = rotated.minOf { it.second }
            val norm = edges.map { (a, b) ->
                val ra = rotate(a, rot).let { (q, r) -> (q - minQ) to (r - minR) }
                val rb = rotate(b, rot).let { (q, r) -> (q - minQ) to (r - minR) }
                if (ra.first < rb.first || (ra.first == rb.first && ra.second <= rb.second)) ra to rb else rb to ra
            }.toSet()
            if (best == null || norm.toString() < best.toString()) {
                best = norm
            }
        }
        return best!!
    }

    @Test
    fun `biome set pattern WEST wedweaqqwq has valid geometry without overlapping edges`() {
        val pattern = HexPattern.fromAngles("wedweaqqwq", HexDir.WEST)
        assertEquals("wedweaqqwq", pattern.anglesSignature())
        assertEquals(HexDir.WEST, pattern.startDir)

        val positions = pattern.positions()
        assertEquals(12, positions.size)

        val edges = canonicalEdges(pattern)
        assertEquals(11, edges.size, "Pattern must not retrace any edge")
    }

    @Test
    fun `biome set pattern does not collide with any other MieHexRevolution pattern`() {
        val target = HexPattern.fromAngles("wedweaqqwq", HexDir.WEST)
        val targetShape = shapeKey(target)

        val actionsFile = Path.of(
            "src", "main", "kotlin", "cn", "xm1221", "MieHexRevolution",
            "registry", "Miehex_revolutionActions.kt",
        )
        val regex = Regex("""make\("([^"]+)",\s*HexDir\.(\w+),\s*"([qweasd]+)"""")
        val matches = regex.findAll(Files.readString(actionsFile)).toList()
        assertTrue(matches.any { it.groupValues[1] == "biome/set" }, "biome/set must be registered")

        for (m in matches) {
            val id = m.groupValues[1]
            if (id == "biome/set") continue
            val dir = HexDir.valueOf(m.groupValues[2])
            val sig = m.groupValues[3]
            val otherShape = shapeKey(HexPattern.fromAngles(sig, dir))
            assertFalse(
                otherShape == targetShape,
                "biome/set collides with existing action $id ($dir $sig)",
            )
        }
    }

    @Test
    fun `artificial_nature patchouli entry and localizations exist and parse cleanly`() {
        val resources = Path.of("src", "main", "resources")
        val entryPath = resources.resolve(
            "assets/hexcasting/patchouli_books/thehexbook/en_us/entries/patterns/spells/artificial_nature.json",
        )
        val entryObj = JsonParser.parseString(Files.readString(entryPath)).asJsonObject
        val pages = entryObj.getAsJsonArray("pages")
        val page = pages
            .map { it.asJsonObject }
            .firstOrNull { it.get("op_id")?.asString == "miehex_revolution:biome/set" }
        assertTrue(page != null, "artificial_nature.json should contain miehex_revolution:biome/set")
        assertEquals("vector", page!!.get("input").asString)
        assertEquals("", page.get("output").asString)
        assertEquals("miehex_revolution.page.biome/set", page.get("text").asString)

        for (lang in listOf("en_us", "zh_cn", "lzh")) {
            val langPath = resources.resolve("assets/miehex_revolution/lang/$lang.json")
            val langObj = JsonParser.parseString(Files.readString(langPath)).asJsonObject
            for (key in listOf(
                "hexcasting.action.miehex_revolution:biome/set",
                "miehex_revolution.entry.artificial_nature",
                "miehex_revolution.page.biome/set",
                "hexcasting.mishap.bad_offhand_item.biome_spirit",
            )) {
                assertTrue(langObj.has(key), "$lang.json missing key $key")
            }
        }
    }
}

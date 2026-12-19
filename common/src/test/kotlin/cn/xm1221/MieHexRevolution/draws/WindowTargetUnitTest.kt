package cn.xm1221.MieHexRevolution.draws

import cn.xm1221.MieHexRevolution.casting.actions.spells.sky.draws.AbstractDraw
import cn.xm1221.MieLib.render.WindowMesh
import com.google.gson.JsonParser
import net.minecraft.world.phys.Vec3
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.nio.file.Files
import java.nio.file.Path

class WindowTargetUnitTest {

    @Test
    fun `computeTargetAxesFromLook builds orthogonal scaled basis aligned with CCW front face`() {
        // Player at +Z looking North (0, 0, -1) draws a CCW quad: BL -> BR -> TR -> TL
        val ccwQuad = WindowMesh.Outline(
            listOf(
                Vec3(-1.0, -1.0, 0.0),
                Vec3(1.0, -1.0, 0.0),
                Vec3(1.0, 1.0, 0.0),
                Vec3(-1.0, 1.0, 0.0),
            ),
        )
        val winBasis = ccwQuad.computeBasis()
        assertEquals(0.0, winBasis.normal.x, 1e-6)
        assertEquals(0.0, winBasis.normal.y, 1e-6)
        assertEquals(1.0, winBasis.normal.z, 1e-6) // Front normal points +Z toward viewer

        val lookNorth = Vec3(0.0, 0.0, -5.0)
        val axesDefault = AbstractDraw.computeTargetAxesFromLook(lookNorth)
        assertNotNull(axesDefault)
        val (r1, u1) = axesDefault!!
        assertEquals(1.0, r1.x, 1e-6)
        assertEquals(0.0, r1.y, 1e-6)
        assertEquals(0.0, r1.z, 1e-6)
        assertEquals(0.0, u1.x, 1e-6)
        assertEquals(1.0, u1.y, 1e-6)
        assertEquals(0.0, u1.z, 1e-6)
        // tN = tR x tU = +Z = -lookNorth.normalize(), so looking into +wN (camLook = -Z) maps to +lookNorth
        val tN = r1.cross(u1).normalize()
        assertEquals(0.0, tN.x, 1e-6)
        assertEquals(0.0, tN.y, 1e-6)
        assertEquals(1.0, tN.z, 1e-6)

        // Custom viewScale (>1 wider view, <1 zoom in)
        for (scale in listOf(0.5, 2.5, 16.0)) {
            val scaled = AbstractDraw.computeTargetAxesFromLook(Vec3(1.0, -0.5, 2.0), scale)
            assertNotNull(scaled)
            val (rs, us) = scaled!!
            assertEquals(scale, rs.length(), 1e-6)
            assertEquals(scale, us.length(), 1e-6)
            assertEquals(0.0, rs.dot(us), 1e-6)
            assertEquals(0.0, rs.dot(Vec3(1.0, -0.5, 2.0)), 1e-6)
            assertEquals(0.0, us.dot(Vec3(1.0, -0.5, 2.0)), 1e-6)
        }

        // Straight vertical look (|y| >= 0.98)
        for (vert in listOf(Vec3(0.0, 1.0, 0.0), Vec3(0.0, -1.0, 0.0))) {
            val axesVert = AbstractDraw.computeTargetAxesFromLook(vert, 1.25)
            assertNotNull(axesVert)
            val (rv, uv) = axesVert!!
            assertEquals(1.25, rv.length(), 1e-6)
            assertEquals(1.25, uv.length(), 1e-6)
            assertEquals(0.0, rv.dot(uv), 1e-6)
        }

        // Grid (u bottom-to-top, v left-to-right) front normal also points +Z toward viewer
        val grid = WindowMesh.Grid(
            cols = 2,
            rows = 2,
            points = listOf(
                Vec3(-1.0, -1.0, 0.0), Vec3(1.0, -1.0, 0.0), // u0, v0..v1
                Vec3(-1.0, 1.0, 0.0), Vec3(1.0, 1.0, 0.0),   // u1, v0..v1
            ),
        )
        val gridBasis = grid.computeBasis()
        assertEquals(1.0, gridBasis.normal.z, 1e-6)
    }

    @Test
    fun `computeTargetAxesFromLook rejects zero vector and out-of-range view scales`() {
        assertNull(AbstractDraw.computeTargetAxesFromLook(Vec3.ZERO, 1.0))
        assertNull(AbstractDraw.computeTargetAxesFromLook(Vec3(Double.NaN, 0.0, 1.0), 1.0))
        assertNull(AbstractDraw.computeTargetAxesFromLook(Vec3(0.0, 0.0, -1.0), 0.0))
        assertNull(AbstractDraw.computeTargetAxesFromLook(Vec3(0.0, 0.0, -1.0), -1.0))
        assertNull(AbstractDraw.computeTargetAxesFromLook(Vec3(0.0, 0.0, -1.0), 0.001))
        assertNull(AbstractDraw.computeTargetAxesFromLook(Vec3(0.0, 0.0, -1.0), 100.0))
        assertNull(AbstractDraw.computeTargetAxesFromLook(Vec3(0.0, 0.0, -1.0), Double.POSITIVE_INFINITY))
    }

    @Test
    fun `world_render patchouli entry and trilingual window strings parse cleanly`() {
        val resRoot = findResourcesRoot()
        val entryPath = resRoot.resolve("assets/hexcasting/patchouli_books/thehexbook/en_us/entries/patterns/spells/world_render.json")
        assertTrue(Files.isRegularFile(entryPath), "Missing world_render.json at $entryPath")
        val entryJson = JsonParser.parseString(Files.readString(entryPath)).asJsonObject
        val pages = entryJson.getAsJsonArray("pages")
        assertTrue(pages.size() >= 15)

        val requiredTextKeys = mutableSetOf("hexcasting.mishap.invalid_value.render_window_target")
        for (el in pages) {
            val obj = el.asJsonObject
            if (obj.has("text")) {
                requiredTextKeys.add(obj.get("text").asString)
            }
        }

        for (lang in listOf("zh_cn", "en_us", "lzh")) {
            val langPath = resRoot.resolve("assets/miehex_revolution/lang/$lang.json")
            assertTrue(Files.isRegularFile(langPath), "Missing $lang.json")
            val langObj = JsonParser.parseString(Files.readString(langPath)).asJsonObject
            for (key in requiredTextKeys) {
                assertTrue(langObj.has(key), "$lang.json missing key $key")
                val value = langObj.get(key).asString
                assertTrue(value.isNotBlank(), "$lang.json key $key is blank")
            }
        }
    }

    private fun findResourcesRoot(): Path {
        val candidates = listOf(
            Path.of("src/main/resources"),
            Path.of("common/src/main/resources"),
        )
        return candidates.firstOrNull { Files.isDirectory(it) }
            ?: error("Could not locate common/src/main/resources from ${Path.of("").toAbsolutePath()}")
    }
}

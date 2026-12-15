package cn.xm1221.MieHexRevolution.ideawork

import at.petrak.hexcasting.api.casting.math.HexAngle
import at.petrak.hexcasting.api.casting.math.HexDir
import at.petrak.hexcasting.api.casting.math.HexPattern
import cn.xm1221.MieHexRevolution.ideawork.noise.NoiseExpr
import cn.xm1221.MieHexRevolution.ideawork.noise.NoiseTooComplexException
import com.google.gson.JsonParser
import net.minecraft.nbt.CompoundTag
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.nio.file.Files
import java.nio.file.Path

class IdeaRealmUnitTest {

    @Test
    fun `noise expr evaluates deterministically across all 14 node types and round-trips NBT`() {
        val c = NoiseExpr.constant(0.25)
        val y = NoiseExpr.yGradient(-16.0, 32.0)
        val s2 = NoiseExpr.simplex2D(12345L, 0.05)
        val s3 = NoiseExpr.simplex3D(67890L, 0.04)
        val sp = NoiseExpr.sphere(0.0, 0.0, 0.0, 12.0)
        val tr = NoiseExpr.torus(0.0, 4.0, 0.0, 10.0, 3.0)

        val combined = NoiseExpr.warp(
            NoiseExpr.clamp(
                NoiseExpr.maxOf(
                    NoiseExpr.minOf(
                        NoiseExpr.add(sp, NoiseExpr.scale(s2, 3.0)),
                        NoiseExpr.bias(y, 1.5),
                    ),
                    NoiseExpr.mul(tr, NoiseExpr.add(c, s3)),
                ),
                -20.0,
                20.0,
            ),
            s3,
            2.5,
        )

        val v1 = combined.eval(3.5, 2.0, -4.5)
        val v2 = combined.eval(3.5, 2.0, -4.5)
        assertEquals(v1, v2, 1e-9)
        assertTrue(v1 in -20.0..20.0)

        val tag = combined.toTag()
        val decoded = NoiseExpr.fromTag(tag)
        assertNotNull(decoded)
        assertEquals(combined, decoded)
        assertEquals(v1, decoded!!.eval(3.5, 2.0, -4.5), 1e-9)
    }

    @Test
    fun `noise expr rejects node counts above 64 and corrupt deep NBT`() {
        var expr: NoiseExpr = NoiseExpr.simplex2D(42L, 0.03)
        // Each add with a constant adds 2 nodes (1 + 1): 1 + 31*2 = 63 nodes (<= 64)
        repeat(31) {
            expr = NoiseExpr.add(expr, NoiseExpr.constant(1.0))
        }
        assertEquals(63, expr.nodeCount)
        assertThrows(NoiseTooComplexException::class.java) {
            NoiseExpr.add(expr, NoiseExpr.constant(1.0)) // 65 nodes > 64
        }

        // Deeply nested tag (> MAX_DEPTH = 32) must be rejected cleanly
        var deep = NoiseExpr.constant(1.0).toTag()
        repeat(40) {
            deep = CompoundTag().apply {
                putString("t", "bias")
                put("a", deep)
                putDouble("v", 0.5)
            }
        }
        assertNull(NoiseExpr.fromTag(deep))
    }

    @Test
    fun `richness multiplier scales naturally with material tier`() {
        val stone = RealmPalette.computeRichness("stone", 1.5f, 6.0f)
        val amethyst = RealmPalette.computeRichness("amethyst_block", 1.5f, 1.5f)
        val iron = RealmPalette.computeRichness("iron_block", 5.0f, 6.0f)
        val diamond = RealmPalette.computeRichness("diamond_block", 5.0f, 6.0f)
        val netherite = RealmPalette.computeRichness("netherite_block", 50.0f, 1200.0f)

        assertTrue(stone < amethyst)
        assertTrue(amethyst < iron)
        assertTrue(iron < diamond)
        assertTrue(diamond < netherite)
    }

    @Test
    fun `all 25 ideawork action patterns are drawable without self-overlap and have unique signatures`() {
        val existingSignatures = listOf(
            "qqadad", "aawewewaqweedeewqawewe", "deewqqa", "aqqweed", "daqqqeeeda",
            "wqqqqwqedwwde", "qwawqwaqewdwewd", "wqaqqqqqeawqwqwqwqwqw", "wdwewawqwqw", "qqqqqdeee",
            "deeedawedeeee", "qqqqaqwqaawdd", "wadwdqdwd", "qqqaqww", "addqaqwawqeawa",
            "qqqqaqwdwd", "dwqqwqwqwaweaqqqqedwqqwqwqwaqeeedqaedwqqwqwqwaweaqqqq", "waqqqq",
            "qdeqqaqqedq", "edwaq", "qqaedwaqdee", "aqdeeqqaed", "aqdeeqawqqeqqwqqeq",
            "wqqqwaqe", "daddwaqq", "aqawwaawwaqa", "eeeweeeeedewqaq", "qqqqwde", "eeeewaq",
            "qaweedwaqqwde", "edqqwedeeaww", "eweqaqeawe", "qwddwqedweqeeweeqewd",
            "wwqawqw", "wewdeww", "qaawae",
            "wedwewde", "wedwewdew", "wedwewdee", "wedwewdeeq", "wedwewdeee",
            "wedwewqaa", "wedwewqaaw", "wedwewqae", "wedwewqaee", "wedwewqaed",
            "wedwewqa", "wedwewqaw", "wedwewqad", "wedwewqaq", "wedwewda", "wedwewdaa",
        ).toSet()

        val newPatterns = listOf(
            "realm/create" to (HexDir.NORTH_EAST to "qeqewwqw"),
            "realm/create_noise" to (HexDir.NORTH_EAST to "qeqewwqe"),
            "realm/teleport" to (HexDir.NORTH_EAST to "qeqeww"),
            "realm/banish" to (HexDir.NORTH_EAST to "qeqewew"),
            "realm/destroy" to (HexDir.NORTH_EAST to "qeqewq"),
            "realm/contract" to (HexDir.NORTH_EAST to "qeqewe"),
            "realm/current" to (HexDir.NORTH_EAST to "qeqewwe"),
            "realm/genesis_island" to (HexDir.NORTH_EAST to "qeqewqw"),
            "realm/materialize_vista" to (HexDir.NORTH_EAST to "qeqewqe"),
            "realm/genesis_noise" to (HexDir.NORTH_EAST to "qeqeweq"),
            "realm/preview_noise" to (HexDir.NORTH_EAST to "qeqewee"),
            "noise/const" to (HexDir.SOUTH_EAST to "eqeqw"),
            "noise/y_grad" to (HexDir.SOUTH_EAST to "eqeqww"),
            "noise/simplex2d" to (HexDir.SOUTH_EAST to "eqeqwq"),
            "noise/simplex3d" to (HexDir.SOUTH_EAST to "eqeqwe"),
            "noise/sphere" to (HexDir.SOUTH_EAST to "eqeqwww"),
            "noise/torus" to (HexDir.SOUTH_EAST to "eqeqwwq"),
            "noise/add" to (HexDir.SOUTH_EAST to "eqeqwwe"),
            "noise/mul" to (HexDir.SOUTH_EAST to "eqeqwqw"),
            "noise/scale" to (HexDir.SOUTH_EAST to "eqeqwqe"),
            "noise/bias" to (HexDir.SOUTH_EAST to "eqeqwew"),
            "noise/min" to (HexDir.SOUTH_EAST to "eqeqweq"),
            "noise/max" to (HexDir.SOUTH_EAST to "eqeqwee"),
            "noise/clamp" to (HexDir.SOUTH_EAST to "eqeqwwqw"),
            "noise/warp" to (HexDir.SOUTH_EAST to "eqeqwwew"),
        )

        val seen = HashSet<String>(existingSignatures)
        for ((name, pair) in newPatterns) {
            val (dir, sig) = pair
            val parsed = HexPattern.fromAngles(sig, dir)
            assertEquals(sig, parsed.anglesSignature(), "Signature round-trip mismatch for $name")
            assertTrue(seen.add(sig), "Duplicate pattern signature '$sig' on $name")

            // Replay step-by-step with tryAppendDir to guarantee zero self-overlapping strokes
            val replay = HexPattern(dir)
            var currentDir = dir
            for (angle in parsed.angles) {
                currentDir = currentDir * angle
                assertTrue(replay.tryAppendDir(currentDir), "Self-overlapping stroke in $name ($sig)")
            }
            assertEquals(HexAngle.values().isNotEmpty(), true)
        }
    }

    @Test
    fun `localization and patchouli json resources parse cleanly`() {
        val root = Path.of("src", "main", "resources")
        val jsonFiles = listOf(
            root.resolve("assets/miehex_revolution/lang/en_us.json"),
            root.resolve("assets/miehex_revolution/lang/zh_cn.json"),
            root.resolve("assets/miehex_revolution/lang/lzh.json"),
            root.resolve("assets/hexcasting/patchouli_books/thehexbook/en_us/entries/patterns/great_spells/idea_realm.json"),
            root.resolve("assets/hexcasting/patchouli_books/thehexbook/en_us/entries/patterns/spells/idea_realm_ops.json"),
            root.resolve("assets/hexcasting/patchouli_books/thehexbook/en_us/entries/patterns/noise_field.json"),
            root.resolve("data/miehex_revolution/dimension_type/idea_night.json"),
            root.resolve("data/miehex_revolution/dimension_type/idea_twilight.json"),
            root.resolve("data/miehex_revolution/dimension_type/idea_day.json"),
            root.resolve("data/miehex_revolution/dimension_type/idea_end.json"),
            root.resolve("data/miehex_revolution/dimension_type/idea_nether.json"),
        )
        for (file in jsonFiles) {
            assertTrue(Files.exists(file), "Missing resource file: $file")
            val parsed = JsonParser.parseString(Files.readString(file))
            assertTrue(parsed.isJsonObject, "Expected JSON object in $file")
        }
    }
}

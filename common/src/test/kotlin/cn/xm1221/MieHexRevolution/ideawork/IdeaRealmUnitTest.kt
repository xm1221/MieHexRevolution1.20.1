package cn.xm1221.MieHexRevolution.ideawork

import at.petrak.hexcasting.api.casting.math.HexAngle
import at.petrak.hexcasting.api.casting.math.HexDir
import at.petrak.hexcasting.api.casting.math.HexPattern
import cn.xm1221.MieHexRevolution.api.casting.iota.RealmIota
import cn.xm1221.MieHexRevolution.api.client.BiomeSpiritIslandRenderer
import cn.xm1221.MieHexRevolution.api.client.BiomeSpiritRenderContext
import cn.xm1221.MieHexRevolution.api.client.BiomeSpiritRenderRegistry
import cn.xm1221.MieHexRevolution.api.client.BiomeVisualProfile
import cn.xm1221.MieHexRevolution.block.astrolabe.RealmSanctumStructure
import cn.xm1221.MieHexRevolution.client.ideawork.NoisePreviewTextureCache
import cn.xm1221.MieHexRevolution.ideawork.keystone.RealmKeystoneCost
import cn.xm1221.MieHexRevolution.ideawork.noise.FiniteChunkMath
import cn.xm1221.MieHexRevolution.ideawork.noise.NoiseChannel
import cn.xm1221.MieHexRevolution.ideawork.noise.NoiseMap
import cn.xm1221.MieHexRevolution.ideawork.noise.NoiseMapLimitException
import cn.xm1221.MieHexRevolution.ideawork.noise.RealmBiomeScale
import cn.xm1221.MieHexRevolution.ideawork.noise.RealmBlueprint
import cn.xm1221.MieHexRevolution.ideawork.noise.RealmSkyPreset
import cn.xm1221.MieHexRevolution.ideawork.noise.WorldGenSettingsFilter
import cn.xm1221.MieHexRevolution.item.BiomeSpiritMobEntry
import cn.xm1221.MieHexRevolution.item.BiomeSpiritMode
import cn.xm1221.MieHexRevolution.item.BiomeSpiritNaming
import cn.xm1221.MieHexRevolution.item.BiomeSpiritSpec
import cn.xm1221.ideawork.api.biome.BiomeVegetationPreset
import com.google.gson.JsonParser
import net.minecraft.resources.ResourceLocation
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.nio.file.Files
import java.nio.file.Path

class IdeaRealmUnitTest {

    @Test
    fun `noise map fbm evaluates deterministically within normalized bounds and round-trips NBT`() {
        val map = NoiseMap.create(12345L)
            .withWavelength(160.0)
            .withStamp(32.0, -48.0, 24.0, 0.85, isAdd = false)
            .withStamp(-10.0, 10.0, 16.0, 0.25, isAdd = true)

        val v1 = map.sample(12.5, -34.25)
        val v2 = map.sample(12.5, -34.25)
        assertEquals(v1, v2, 1e-9)

        // Base map without stamps must stay strictly inside [-1, 1]
        val baseOnly = NoiseMap.create(98765L)
        for (x in -200..200 step 40) {
            for (z in -200..200 step 40) {
                val sample = baseOnly.sample(x.toDouble(), z.toDouble())
                assertTrue(sample in -1.0..1.0, "Sample $sample out of [-1, 1]")
            }
        }

        val tag = map.toTag()
        val decoded = NoiseMap.fromTag(tag)
        assertNotNull(decoded)
        assertEquals(map, decoded)
        assertEquals(v1, decoded!!.sample(12.5, -34.25), 1e-9)
    }

    @Test
    fun `noise stamp smoothstep transitions cleanly, leaves outside AABB unchanged, and ADD exceeds base range`() {
        val base = NoiseMap.create(42L)
        val atCenterBase = base.sample(100.0, -50.0)
        val outsideBase = base.sample(160.0, -50.0)

        // SET stamp forces exact target value at center (t = 1 -> w = 1) and leaves outside radius untouched
        val setStamped = base.withStamp(100.0, -50.0, 20.0, 1.5, isAdd = false)
        assertEquals(1.5, setStamped.sample(100.0, -50.0), 1e-6)
        assertEquals(outsideBase, setStamped.sample(160.0, -50.0), 1e-9)
        val midVal = setStamped.sample(110.0, -50.0) // half radius -> smoothstep(0.5) = 0.5
        assertEquals(base.sample(110.0, -50.0) + (1.5 - base.sample(110.0, -50.0)) * 0.5, midVal, 1e-6)

        // ADD stamp lifts height beyond base range, physically clamped to [-64, 319]
        val addStamped = base.withStamp(100.0, -50.0, 20.0, 2.0, isAdd = true)
        assertEquals(
            NoiseMap.HEIGHT_BASE_Y + (atCenterBase + 2.0) * NoiseMap.HEIGHT_AMPLITUDE,
            addStamped.sampleForChannel(100.0, -50.0, NoiseChannel.HEIGHT),
            1e-5,
        )
        val capped = base.withStamp(100.0, -50.0, 20.0, 20.0, isAdd = true)
        assertEquals(
            NoiseMap.HEIGHT_BASE_Y + 4.5 * NoiseMap.HEIGHT_AMPLITUDE,
            capped.sampleForChannel(100.0, -50.0, NoiseChannel.HEIGHT),
            1e-5,
        )
    }

    @Test
    fun `noise map enforces 32 stamp limit and auto-tunes wavelength per slot only if not custom scaled`() {
        var m = NoiseMap.create(7L)
        repeat(NoiseMap.MAX_STAMPS) { idx ->
            m = m.withStamp(idx * 10.0, 0.0, 8.0, 0.5, isAdd = true)
        }
        assertEquals(NoiseMap.MAX_STAMPS, m.stamps.size)
        assertThrows(NoiseMapLimitException::class.java) {
            m.withStamp(0.0, 0.0, 8.0, 0.5, isAdd = true)
        }

        val unscaled = NoiseMap.create(1L).boundToChannel(NoiseChannel.CONTINENTS)
        assertEquals(NoiseChannel.CONTINENTS.defaultWavelength, unscaled.wavelength, 1e-9)
        assertEquals(NoiseChannel.CONTINENTS.defaultOctaves, unscaled.octaves)

        val customScaled = NoiseMap.create(1L).withWavelength(77.0).boundToChannel(NoiseChannel.TEMPERATURE)
        assertEquals(77.0, customScaled.wavelength, 1e-9)
        assertEquals(NoiseChannel.TEMPERATURE, customScaled.channelHint)
    }

    @Test
    fun `realm blueprint manages 6 channel slots, sea level, sky preset, preview center, and NBT round-trip`() {
        val empty = RealmBlueprint()
        assertTrue(empty.isVoid)
        assertEquals(0.0 to 0.0, empty.previewCenter())
        assertNull(empty.skyPreset)

        val hMap = NoiseMap.create(11L).withStamp(40.0, -24.0, 16.0, 0.75, isAdd = false)
        val tMap = NoiseMap.create(22L)
        val bp = empty
            .withChannel(NoiseChannel.HEIGHT, hMap)
            .withChannel(NoiseChannel.TEMPERATURE, tMap)
            .withSeaLevel(-64)
            .withSkyPreset(RealmSkyPreset.END)

        assertFalse(bp.isVoid)
        assertEquals(2, bp.mountedCount())
        assertEquals(1, bp.totalStamps())
        assertEquals(-64, bp.seaLevel)
        assertEquals(RealmSkyPreset.END, bp.skyPreset)
        assertEquals(40.0 to -24.0, bp.previewCenter())
        assertEquals("H✓ T✓ M· C· E· W·", bp.slotSummary())
        assertNotEquals(bp.cacheKey(), bp.withSkyPreset(RealmSkyPreset.DAY).cacheKey())

        val cleared = bp.withChannel(NoiseChannel.HEIGHT, null)
        assertTrue(cleared.isVoid)
        assertEquals(1, cleared.mountedCount())

        val decoded = RealmBlueprint.fromTag(bp.toTag())
        assertNotNull(decoded)
        assertEquals(bp, decoded)
    }

    @Test
    fun `noise map preview pixels produce high color contrast across channels`() {
        val maps = listOf(
            NoiseMap.create(42L),
            NoiseMap.create(42L).boundToChannel(NoiseChannel.HEIGHT),
            NoiseMap.create(7L).boundToChannel(NoiseChannel.TEMPERATURE),
            NoiseMap.create(7L).boundToChannel(NoiseChannel.HUMIDITY),
            NoiseMap.create(7L).boundToChannel(NoiseChannel.CONTINENTS),
        )
        for (map in maps) {
            val pixels = NoisePreviewTextureCache.renderNoiseMapPixels(map, 48)
            assertEquals(48 * 48, pixels.size)
            val distinctPlotColors = HashSet<Int>()
            for (py in 1..44) {
                for (px in 1..44) {
                    distinctPlotColors.add(pixels[py * 48 + px])
                }
            }
            assertTrue(
                distinctPlotColors.size >= 16,
                "Expected rich heatmap contrast (>= 16 distinct colors) for ${map.channelHint}, got ${distinctPlotColors.size}",
            )
        }
    }

    @Test
    fun `all 11 ideawork and blueprint action patterns are drawable without self-overlap and have unique signatures`() {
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
            "realm/genesis" to (HexDir.NORTH_EAST to "qeqewwqe"),
            "realm/teleport" to (HexDir.NORTH_EAST to "wedwewwdwew"),
            "realm/banish" to (HexDir.NORTH_EAST to "edwewwdwew"),
            "realm/destroy" to (HexDir.EAST to "wqaqqqqeawqwqwqwqw"),
            "realm/contract" to (HexDir.NORTH_EAST to "qaqqwwqaqqqqeawqwqwqwqw"),
            "realm/current" to (HexDir.EAST to "wqaqqqqeawqwqwqwqwqw"),
            "noise/create" to (HexDir.EAST to "qdwawwdwq"),
            "noise/world" to (HexDir.EAST to "qdwawwdwqa"),
            "noise/sample" to (HexDir.EAST to "qdwawwdwqd"),
            "noise/blend" to (HexDir.EAST to "qdwawwdwqe"),
            "realm/keystone_noise" to (HexDir.EAST to "wqaqqqqeawqwqwqwqwqwwqqeadaeqqeqqeadaeqq"),
        )

        val seen = HashSet<String>(existingSignatures)
        for ((name, pair) in newPatterns) {
            val (dir, sig) = pair
            val parsed = HexPattern.fromAngles(sig, dir)
            assertEquals(sig, parsed.anglesSignature(), "Signature round-trip mismatch for $name")
            assertTrue(seen.add(sig), "Duplicate pattern signature '$sig' on $name")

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
            root.resolve("data/miehex_revolution/dimension_type/idea_cycle.json"),
            root.resolve("data/miehex_revolution/dimension_type/idea_end.json"),
            root.resolve("data/miehex_revolution/dimension_type/idea_nether.json"),
            root.resolve("assets/hexcasting/patchouli_books/thehexbook/en_us/entries/items/biome_spirit.json"),
            root.resolve("data/miehex_revolution/spirit_mob_catalysts/vanilla.json"),
            root.resolve("data/miehex_revolution/recipes/biome_spirit.json"),
            root.resolve("data/miehex_revolution/recipes/biome_spirit_edit.json"),
            root.resolve("data/miehex_revolution/recipes/biome_spirit_wash.json"),
            root.resolve("data/miehex_revolution/recipes/biome_spirit/plains.json"),
            root.resolve("data/miehex_revolution/recipes/biome_spirit/forest.json"),
            root.resolve("data/miehex_revolution/recipes/biome_spirit/jungle.json"),
            root.resolve("data/miehex_revolution/recipes/biome_spirit/desert.json"),
            root.resolve("data/miehex_revolution/recipes/biome_spirit/ocean.json"),
            root.resolve("data/miehex_revolution/recipes/biome_spirit/warm_ocean.json"),
            root.resolve("data/miehex_revolution/recipes/biome_spirit/frozen_ocean.json"),
            root.resolve("data/miehex_revolution/recipes/biome_spirit/cherry_grove.json"),
            root.resolve("data/miehex_revolution/recipes/biome_spirit/mushroom_fields.json"),
            root.resolve("data/miehex_revolution/recipes/biome_spirit/snowy_slopes.json"),
            root.resolve("data/miehex_revolution/recipes/biome_spirit/badlands.json"),
            root.resolve("data/miehex_revolution/recipes/biome_spirit/crimson_forest.json"),
            root.resolve("data/miehex_revolution/recipes/biome_spirit/warped_forest.json"),
            root.resolve("data/miehex_revolution/recipes/biome_spirit/lush_caves.json"),
            root.resolve("data/miehex_revolution/recipes/biome_spirit/deep_dark.json"),
            root.resolve("assets/miehex_revolution/models/item/biome_spirit.json"),
            root.resolve("assets/miehex_revolution/models/item/chrono_dial.json"),
            root.resolve("data/miehex_revolution/recipes/chrono_dial.json"),
            root.resolve("assets/miehex_revolution/blockstates/realm_keystone.json"),
            root.resolve("assets/miehex_revolution/models/block/realm_keystone.json"),
            root.resolve("assets/miehex_revolution/models/item/realm_keystone.json"),
            root.resolve("data/miehex_revolution/loot_tables/blocks/realm_keystone.json"),
            root.resolve("data/miehex_revolution/recipes/realm_keystone.json"),
            root.resolve("assets/miehex_revolution/blockstates/realm_pylon.json"),
            root.resolve("assets/miehex_revolution/models/block/realm_pylon_lower.json"),
            root.resolve("assets/miehex_revolution/models/block/realm_pylon_upper.json"),
            root.resolve("assets/miehex_revolution/models/item/realm_pylon.json"),
            root.resolve("data/minecraft/tags/blocks/mineable/pickaxe.json"),
            root.resolve("data/miehex_revolution/recipes/realm_pylon.json"),
            root.resolve("data/miehex_revolution/loot_tables/blocks/realm_pylon.json"),
            root.resolve("data/hexcasting/tags/action/can_start_enlighten.json"),
            root.resolve("data/hexcasting/tags/action/per_world_pattern.json"),
            root.resolve("data/hexcasting/tags/action/requires_enlightenment.json"),
            root.resolve("data/hexcasting/tags/hexcasting/action/can_start_enlighten.json"),
            root.resolve("data/hexcasting/tags/hexcasting/action/per_world_pattern.json"),
            root.resolve("data/hexcasting/tags/hexcasting/action/requires_enlightenment.json"),
        )
        for (file in jsonFiles) {
            assertTrue(Files.exists(file), "Missing resource file: $file")
            val parsed = JsonParser.parseString(Files.readString(file))
            assertTrue(parsed.isJsonObject, "Expected JSON object in $file")
        }
    }

    @Test
    fun `biome spirit spec round-trips NBT, converts to DynamicBiomeSpec, and integrates into RealmBlueprint and preview cache`() {
        val custom = BiomeSpiritSpec(
            mode = BiomeSpiritMode.CUSTOM,
            baseBiomeId = ResourceLocation("minecraft", "cherry_grove"),
            skyColor = 0xAA88FF,
            fogColor = 0xEEDDFF,
            waterColor = 0x44BBEE,
            waterFogColor = 0x114466,
            grassColor = 0xFF99CC,
            foliageColor = 0xEE77BB,
            temperature = 0.6f,
            downfall = 0.8f,
            hasPrecipitation = true,
            topBlockId = ResourceLocation("minecraft", "moss_block"),
            underBlockId = ResourceLocation("minecraft", "deepslate"),
            vegetationPreset = BiomeVegetationPreset.CHERRY_GROVE,
            mobSpawns = listOf(
                BiomeSpiritMobEntry(ResourceLocation("minecraft", "bee"), "creature", 10, 2, 4),
            ),
        )

        val decodedSpirit = BiomeSpiritSpec.fromTag(custom.toTag())
        assertEquals(custom, decodedSpirit)

        val dynamicSpec = custom.toDynamicBiomeSpec()
        assertEquals(0xAA88FF, dynamicSpec.skyColor)
        assertEquals(ResourceLocation("minecraft", "cherry_grove"), dynamicSpec.baseBiomeId)
        assertEquals(BiomeVegetationPreset.CHERRY_GROVE, dynamicSpec.vegetationPreset)
        assertEquals(1, dynamicSpec.mobSpawns.size)

        val existing = BiomeSpiritSpec(
            mode = BiomeSpiritMode.EXISTING,
            existingBiomeId = ResourceLocation("minecraft", "badlands"),
        )
        val upgraded = existing.upgradeToCustom(null)
        assertEquals(BiomeSpiritMode.CUSTOM, upgraded.mode)
        assertEquals(ResourceLocation("minecraft", "badlands"), upgraded.baseBiomeId)

        val singleBp = RealmBlueprint()
            .withChannel(NoiseChannel.HEIGHT, NoiseMap.create(1L))
            .withSingleBiome(custom)
        assertTrue(singleBp.isSingleBiome)
        assertEquals(singleBp, RealmBlueprint.fromTag(singleBp.toTag()))

        val customTwo = custom.copy(
            skyColor = 0x44CCFF,
            topBlockId = ResourceLocation("minecraft", "snow_block"),
        )
        val multiBp = singleBp
            .withChannel(NoiseChannel.TEMPERATURE, NoiseMap.create(99L))
            .withClimateBiome(customTwo, 0.2, 0.7, 0.5)
            .withClimateBiome(existing, 0.9, -0.8, 0.3)
        assertFalse(multiBp.isSingleBiome)
        // Promoting the initial single-biome entry keeps all 3 distinct sealed biomes instead of overwriting #1
        assertEquals(3, multiBp.biomes.size)
        assertTrue(multiBp.biomes.all { it.climateAnchor != null })
        assertTrue(multiBp.hasBiome(custom))
        assertTrue(multiBp.hasBiome(existing))
        assertNotEquals(singleBp.cacheKey(), multiBp.cacheKey())
        assertEquals(multiBp, RealmBlueprint.fromTag(multiBp.toTag()))

        // Duplicate spirits are deduplicated: withClimateBiome updates anchor in place; withAutoAddedBiome is a no-op
        val updatedAnchorBp = multiBp.withClimateBiome(existing, -0.7, 0.5, 0.2)
        assertEquals(3, updatedAnchorBp.biomes.size)
        assertEquals(Triple(-0.7, 0.5, 0.2), updatedAnchorBp.biomes[2].climateAnchor)
        val existingDuplicate = BiomeSpiritSpec(
            mode = BiomeSpiritMode.EXISTING,
            existingBiomeId = ResourceLocation("minecraft", "badlands"),
            skyColor = 0x112233,
        )
        assertTrue(multiBp.hasBiome(existingDuplicate))
        assertEquals(multiBp, multiBp.withAutoAddedBiome(existingDuplicate))
        assertEquals(multiBp, multiBp.withAutoAddedBiome(custom))

        // withAutoAddedBiome preserves both distinct spirits with balanced antipodal derived anchors
        val autoBp = RealmBlueprint()
            .withAutoAddedBiome(custom)
            .withAutoAddedBiome(existing)
        assertEquals(2, autoBp.biomes.size)
        assertFalse(autoBp.isSingleBiome)
        assertNotEquals(autoBp.derivedClimateAnchorFor(0), autoBp.derivedClimateAnchorFor(1))

        val pixels = NoisePreviewTextureCache.renderBlueprintPixels(multiBp, 64)
        assertEquals(64 * 64, pixels.size)
        assertTrue(pixels.toSet().size >= 6, "Expected >= 6 distinct colors in multi-biome blueprint preview, got ${pixels.toSet().size}")

        // 96x96 default initial-chunk map (6x6 chunks) should render rich terrain, slope shading, and spawn pin at (48, 48)
        val map96 = NoisePreviewTextureCache.renderBlueprintPixels(multiBp, NoisePreviewTextureCache.BLUEPRINT_MAP_SIZE)
        assertEquals(96 * 96, map96.size)
        assertEquals(0xFF62E6B8.toInt(), map96[48 * 96 + 48], "Expected origin spawn pin core at map center (48, 48)")
        assertTrue(map96.toSet().size >= 16, "Expected >= 16 distinct shaded map colors in 96x96 chunk map, got ${map96.toSet().size}")

        // Void blueprint should render a cosmic chunk chart with spawn pin at center
        val voidMap = NoisePreviewTextureCache.renderBlueprintPixels(RealmBlueprint(), NoisePreviewTextureCache.BLUEPRINT_MAP_SIZE)
        assertEquals(96 * 96, voidMap.size)
        assertEquals(0xFF62E6B8.toInt(), voidMap[48 * 96 + 48], "Expected origin spawn pin core on void chunk chart")

        // Full Keystone Preview map across all 3 layer modes + biome percentage breakdown
        for (mode in NoisePreviewTextureCache.PreviewLayerMode.entries) {
            val ksPixels = NoisePreviewTextureCache.renderKeystoneMapPixels(
                bp = multiBp,
                builtRadius = 0,
                targetRadius = 2,
                layerMode = mode,
                size = NoisePreviewTextureCache.KEYSTONE_MAP_SIZE,
            )
            assertEquals(160 * 160, ksPixels.size)
            assertTrue(ksPixels.toSet().size >= 8, "Expected rich colors for keystone preview mode $mode")
        }
        val breakdown = NoisePreviewTextureCache.computeBiomeBreakdown(multiBp, builtRadius = 0, targetRadius = 2)
        assertTrue(breakdown.isNotEmpty())
        val pctSum = breakdown.sumOf { it.second.toDouble() }
        assertEquals(100.0, pctSum, 0.5)
    }

    @Test
    fun `realm iota extended metadata round-trips NBT and stays compatible with legacy tags`() {
        val owner = java.util.UUID.fromString("12345678-1234-1234-1234-123456789abc")
        val rich = RealmIota.Data(
            dimId = ResourceLocation("ideawork", "hex_test_bp_inf_7"),
            presetIndex = -1,
            ephemeral = false,
            ownerUuid = owner,
            colorRgb = 0xAA88FF,
            infinite = true,
            skyPresetKey = "twilight",
            biomeCount = 3,
            accentColors = listOf(0xFF99CC, 0x44BBEE, 0x62E6B8),
            chunkRadius = 2,
        )
        val decoded = RealmIota.Data.fromTag(rich.toTag())
        assertEquals(rich, decoded)
        assertEquals(25, decoded!!.chunkCount())

        // Legacy NBT without sky / biomes / accents still decodes cleanly
        val legacyTag = net.minecraft.nbt.CompoundTag().apply {
            putString("dim", "ideawork:hex_legacy_1")
            putInt("preset", 0)
            putBoolean("ephemeral", true)
            putUUID("owner", owner)
            putInt("color", 0x7CE8FF)
            putBoolean("infinite", false)
        }
        val legacy = RealmIota.Data.fromTag(legacyTag)
        assertNotNull(legacy)
        assertEquals(ResourceLocation("ideawork", "hex_legacy_1"), legacy!!.dimId)
        assertNull(legacy.skyPresetKey)
        assertEquals(0, legacy.biomeCount)
        assertTrue(legacy.accentColors.isEmpty())
        assertEquals(0, legacy.chunkRadius)
        assertEquals(1, legacy.chunkCount())
    }

    @Test
    fun `finite chunk geometry and keystone proportional cost model enforce anti-smuggling rules`() {
        assertEquals(1, FiniteChunkMath.chunksForRadius(0))
        assertEquals(9, FiniteChunkMath.chunksForRadius(1))
        assertEquals(25, FiniteChunkMath.chunksForRadius(2))
        assertEquals(49, FiniteChunkMath.chunksForRadius(3))
        assertEquals(9, FiniteChunkMath.deltaChunks(-1, 1))
        assertEquals(8, FiniteChunkMath.deltaChunks(0, 1))
        assertEquals(16, FiniteChunkMath.deltaChunks(1, 2))
        assertEquals(0, FiniteChunkMath.deltaChunks(2, 2))

        // Void blueprint cost scales with delta chunks
        val voidReq = RealmKeystoneCost.compute(
            blueprint = RealmBlueprint(),
            builtRadius = -1,
            targetRadius = 1,
            topBlocksPerChunk = 64,
            underBlocksPerChunk = 128,
            baseStonePerChunk = 128,
            mediaDustPerChunk = 80,
            baseIncubationTicks = 200,
            incubationTicksPerChunk = 20,
        )
        assertEquals(9, voidReq.deltaChunks)
        assertEquals(9 * RealmKeystoneCost.VOID_STONE_PER_CHUNK, voidReq.materials[ResourceLocation("minecraft", "stone")])
        assertEquals(9 * RealmKeystoneCost.VOID_AMETHYST_PER_CHUNK, voidReq.materials[ResourceLocation("minecraft", "amethyst_block")])
        assertEquals(380, voidReq.incubationTicks)

        // Actual-chunk biome sampling: unhit biome costs nothing; any hit custom biome pays >= 1 full chunk share (anti-smuggling)
        val diamondSpirit = BiomeSpiritSpec(
            mode = BiomeSpiritMode.CUSTOM,
            topBlockId = ResourceLocation("minecraft", "diamond_block"),
            underBlockId = ResourceLocation("minecraft", "gold_block"),
        )
        val plainsSpirit = BiomeSpiritSpec(
            mode = BiomeSpiritMode.EXISTING,
            existingBiomeId = ResourceLocation("minecraft", "plains"),
        )
        val baseBp = RealmBlueprint()
            // Pin height to standard plains Y = 64 (value = 0.0 -> 1.0x reference stone depth = 124)
            .withChannel(NoiseChannel.HEIGHT, NoiseMap.create(1L).withStamp(0.0, 0.0, 512.0, 0.0, isAdd = false))
            .withSeaLevel(-64)
            .withClimateBiome(plainsSpirit, 0.0, 0.0, 0.0)
            .withClimateBiome(diamondSpirit, 0.8, 0.2, 0.5)

        // Force constant (0, 0, 0) via wide SET stamps so chunk (0, 0) only hits Plains -> Diamond is not charged
        val constantZeroClimateBp = baseBp
            .withChannel(NoiseChannel.TEMPERATURE, NoiseMap.create(10L).withStamp(0.0, 0.0, 512.0, 0.0, isAdd = false))
            .withChannel(NoiseChannel.HUMIDITY, NoiseMap.create(11L).withStamp(0.0, 0.0, 512.0, 0.0, isAdd = false))
            .withChannel(NoiseChannel.CONTINENTS, NoiseMap.create(12L).withStamp(0.0, 0.0, 512.0, 0.0, isAdd = false))
        val plainsOnlyReq = RealmKeystoneCost.compute(
            blueprint = constantZeroClimateBp,
            builtRadius = -1,
            targetRadius = 0,
            topBlocksPerChunk = 64,
            underBlocksPerChunk = 128,
            baseStonePerChunk = 128,
            mediaDustPerChunk = 80,
            baseIncubationTicks = 200,
            incubationTicksPerChunk = 20,
        )
        assertEquals(1, plainsOnlyReq.deltaChunks)
        assertEquals(64, plainsOnlyReq.materials[ResourceLocation("minecraft", "grass_block")])
        assertEquals(128, plainsOnlyReq.materials[ResourceLocation("minecraft", "dirt")])
        assertNull(plainsOnlyReq.materials[ResourceLocation("minecraft", "diamond_block")])
        assertNull(plainsOnlyReq.materials[ResourceLocation("minecraft", "gold_block")])
        assertEquals(128, plainsOnlyReq.materials[ResourceLocation("minecraft", "stone")])

        // computeBiomeBreakdown retains 0%-share sealed biomes alongside 100%-share hit biomes
        val constantZeroBreakdown = NoisePreviewTextureCache.computeBiomeBreakdown(constantZeroClimateBp, -1, 0)
        assertEquals(2, constantZeroBreakdown.size)
        assertEquals(100f, constantZeroBreakdown[0].second, 0.01f)
        assertEquals(0f, constantZeroBreakdown[1].second, 0.01f)

        // Stamp a hot spot at (4, 4) inside chunk (0, 0) so 1 of 4 sub-chunk samples hits Diamond -> anti-smuggling charges >= 1 full share
        val partialHitBp = baseBp
            .withChannel(
                NoiseChannel.TEMPERATURE,
                NoiseMap.create(1L)
                    .withStamp(0.0, 0.0, 512.0, 0.0, isAdd = false)
                    .withStamp(4.0, 4.0, 6.0, 0.9, isAdd = false),
            )
            .withChannel(NoiseChannel.HUMIDITY, NoiseMap.create(2L).withStamp(0.0, 0.0, 512.0, 0.2, isAdd = false))
            .withChannel(NoiseChannel.CONTINENTS, NoiseMap.create(3L).withStamp(0.0, 0.0, 512.0, 0.5, isAdd = false))
        val singleChunkReq = RealmKeystoneCost.compute(
            blueprint = partialHitBp,
            builtRadius = -1,
            targetRadius = 0,
            topBlocksPerChunk = 64,
            underBlocksPerChunk = 128,
            baseStonePerChunk = 128,
            mediaDustPerChunk = 80,
            baseIncubationTicks = 200,
            incubationTicksPerChunk = 20,
        )
        assertEquals(1, singleChunkReq.deltaChunks)
        assertEquals(64, singleChunkReq.materials[ResourceLocation("minecraft", "diamond_block")])
        assertEquals(128, singleChunkReq.materials[ResourceLocation("minecraft", "gold_block")])
        assertEquals(48, singleChunkReq.materials[ResourceLocation("minecraft", "grass_block")])
        assertEquals(96, singleChunkReq.materials[ResourceLocation("minecraft", "dirt")])
        assertEquals(128, singleChunkReq.materials[ResourceLocation("minecraft", "stone")])

        // Expanding radius 0 -> 1 samples strictly the 8 outer ring chunks, not inner (0, 0)
        val innerHotOnlyBp = baseBp
            .withChannel(
                NoiseChannel.TEMPERATURE,
                NoiseMap.create(1L)
                    .withStamp(0.0, 0.0, 512.0, 0.0, isAdd = false)
                    .withStamp(8.0, 8.0, 8.0, 0.9, isAdd = false),
            )
            .withChannel(NoiseChannel.HUMIDITY, NoiseMap.create(2L).withStamp(0.0, 0.0, 512.0, 0.2, isAdd = false))
            .withChannel(NoiseChannel.CONTINENTS, NoiseMap.create(3L).withStamp(0.0, 0.0, 512.0, 0.5, isAdd = false))
        val expandRingReq = RealmKeystoneCost.compute(
            blueprint = innerHotOnlyBp,
            builtRadius = 0,
            targetRadius = 1,
            topBlocksPerChunk = 64,
            underBlocksPerChunk = 128,
            baseStonePerChunk = 128,
            mediaDustPerChunk = 80,
            baseIncubationTicks = 200,
            incubationTicksPerChunk = 20,
        )
        assertEquals(8, expandRingReq.deltaChunks)
        assertEquals(8 * 64, expandRingReq.materials[ResourceLocation("minecraft", "grass_block")])
        assertEquals(8 * 128, expandRingReq.materials[ResourceLocation("minecraft", "dirt")])
        assertNull(expandRingReq.materials[ResourceLocation("minecraft", "diamond_block")])
        assertNull(expandRingReq.materials[ResourceLocation("minecraft", "gold_block")])

        // Survival substitutes allowed only on base strata, never on valuable custom blocks
        assertTrue(RealmKeystoneCost.matchesRequirement(ResourceLocation("minecraft", "grass_block"), ResourceLocation("minecraft", "dirt")))
        assertTrue(RealmKeystoneCost.matchesRequirement(ResourceLocation("minecraft", "stone"), ResourceLocation("minecraft", "cobblestone")))
        assertFalse(RealmKeystoneCost.matchesRequirement(ResourceLocation("minecraft", "diamond_block"), ResourceLocation("minecraft", "dirt")))
        assertTrue(RealmKeystoneCost.matchesRequirement(ResourceLocation("minecraft", "diamond_block"), ResourceLocation("minecraft", "diamond_block")))

        // Height- & water-volume linear scaling: tall terrain bills proportionally more stone & media,
        // underwater volume bills minecraft:ice, and dry/high terrain bills zero ice.
        val flatPlainsBp = RealmBlueprint()
            .withChannel(NoiseChannel.HEIGHT, NoiseMap.create(7L).withStamp(0.0, 0.0, 512.0, 0.0, isAdd = false)) // Y ≈ 64
            .withSeaLevel(63)
        val tallMountainBp = RealmBlueprint()
            .withChannel(NoiseChannel.HEIGHT, NoiseMap.create(7L).withStamp(0.0, 0.0, 512.0, 3.5, isAdd = false)) // tall mountain (~Y=202)
            .withSeaLevel(63)
        val lowBasinDryBp = RealmBlueprint()
            .withChannel(NoiseChannel.HEIGHT, NoiseMap.create(7L).withStamp(0.0, 0.0, 512.0, -1.8, isAdd = false)) // low basin (~Y=11)
            .withSeaLevel(-64)
        val floodedBasinBp = lowBasinDryBp.withSeaLevel(96)

        val plainsVolReq = RealmKeystoneCost.compute(flatPlainsBp, -1, 0, 64, 128, 128, 80, 200, 20)
        val tallVolReq = RealmKeystoneCost.compute(tallMountainBp, -1, 0, 64, 128, 128, 80, 200, 20)
        val lowDryReq = RealmKeystoneCost.compute(lowBasinDryBp, -1, 0, 64, 128, 128, 80, 200, 20)
        val floodedReq = RealmKeystoneCost.compute(floodedBasinBp, -1, 0, 64, 128, 128, 80, 200, 20)

        val plainsStone = plainsVolReq.materials[RealmKeystoneCost.STONE_ID]!!
        val tallStone = tallVolReq.materials[RealmKeystoneCost.STONE_ID]!!
        val lowStone = lowDryReq.materials[RealmKeystoneCost.STONE_ID]!!
        assertTrue(tallStone > plainsStone * 1.8, "Expected tall terrain stone ($tallStone) >> plains ($plainsStone)")
        assertTrue(lowStone < plainsStone * 0.75, "Expected low basin stone ($lowStone) < plains ($plainsStone)")
        assertTrue(tallVolReq.mediaCost > plainsVolReq.mediaCost * 1.8, "Expected tall terrain media >> plains media")
        assertTrue(lowDryReq.mediaCost < plainsVolReq.mediaCost, "Expected low dry basin media < plains media")

        assertNull(plainsVolReq.materials[RealmKeystoneCost.ICE_ID], "Dry/above-sea plains should require no ice")
        assertNull(lowDryReq.materials[RealmKeystoneCost.ICE_ID], "Dry mode should require no ice")
        val floodedIce = floodedReq.materials[RealmKeystoneCost.ICE_ID] ?: 0
        assertTrue(floodedIce > 0, "Flooded underwater realm should require minecraft:ice")
        assertTrue(floodedReq.mediaCost > lowDryReq.mediaCost, "Flooded volume should require more media than dry basin")

        // Portal rift trigger box: strictly above pedestal (never clips player standing beside Keystone/Sanctum)
        val ksPos = net.minecraft.core.BlockPos(10, 64, 10)
        for (formed in listOf(false, true)) {
            val gateBox = RealmPortalSupport.riftTriggerBox(ksPos, formed)
            // Standing on top of Keystone (feet at y = 65.0)
            val onTopBox = net.minecraft.world.phys.AABB(10.2, 65.0, 10.2, 10.8, 66.8, 10.8)
            assertTrue(onTopBox.intersects(gateBox), "Standing on top of Keystone must intersect rift box (formed=$formed)")
            // Standing flush beside Keystone on +Z or +X (floor y = 64.0)
            val besideSouth = net.minecraft.world.phys.AABB(10.2, 64.0, 11.0, 10.8, 65.8, 11.6)
            val besideEast = net.minecraft.world.phys.AABB(11.0, 64.0, 10.2, 11.6, 65.8, 10.8)
            assertFalse(besideSouth.intersects(gateBox), "Standing beside Keystone (+Z) must not clip rift box (formed=$formed)")
            assertFalse(besideEast.intersects(gateBox), "Standing beside Keystone (+X) must not clip rift box (formed=$formed)")
        }

        // Portal exit lock: remains locked while inside, unlocks after > EXIT_CLEAR_TICKS outside
        val testUuid = java.util.UUID.randomUUID()
        RealmPortalSupport.clearTeleportCooldowns()
        RealmPortalSupport.recordTeleportCooldown(testUuid, 100L)
        assertFalse(RealmPortalSupport.canTeleportNow(testUuid, 105L, true))
        assertFalse(RealmPortalSupport.canTeleportNow(testUuid, 110L, true))
        assertTrue(RealmPortalSupport.canTeleportNow(testUuid, 111L, true))
        RealmPortalSupport.clearTeleportCooldowns()
    }

    @Test
    fun `biome spirit render registry supports priority ordering, profiles, and custom naming`() {
        val moddedBiome = ResourceLocation("example_addon", "astral_grove")
        val lowId = ResourceLocation("example_addon", "low_renderer")
        val highId = ResourceLocation("example_addon", "high_renderer")

        val lowRenderer = object : BiomeSpiritIslandRenderer {
            override val id = lowId
            override val priority = 5
            override fun supports(spec: BiomeSpiritSpec, biomeId: ResourceLocation?) = biomeId == moddedBiome
            override fun render(ctx: BiomeSpiritRenderContext) = true
        }
        val highRenderer = object : BiomeSpiritIslandRenderer {
            override val id = highId
            override val priority = 50
            override fun supports(spec: BiomeSpiritSpec, biomeId: ResourceLocation?) = biomeId == moddedBiome
            override fun render(ctx: BiomeSpiritRenderContext) = true
        }

        try {
            BiomeSpiritRenderRegistry.register(lowRenderer)
            BiomeSpiritRenderRegistry.register(highRenderer)
            val profile = BiomeVisualProfile(
                topBlockId = ResourceLocation("minecraft", "amethyst_block"),
                vegetationPreset = BiomeVegetationPreset.AMETHYST_CRYSTALS,
            )
            BiomeSpiritRenderRegistry.registerProfile(moddedBiome, profile)

            val spirit = BiomeSpiritSpec(mode = BiomeSpiritMode.EXISTING, existingBiomeId = moddedBiome)
            val matched = BiomeSpiritRenderRegistry.findMatching(spirit)
            assertEquals(listOf(highId, lowId), matched.map { it.id })
            assertEquals(profile, BiomeSpiritRenderRegistry.getProfile(moddedBiome))
        } finally {
            BiomeSpiritRenderRegistry.unregister(lowId)
            BiomeSpiritRenderRegistry.unregister(highId)
            BiomeSpiritRenderRegistry.unregisterProfile(moddedBiome)
        }

        // Custom BiomeSpiritNaming produces compositional gradient-styled components
        val customCherry = BiomeSpiritSpec(
            mode = BiomeSpiritMode.CUSTOM,
            skyColor = 0xAA66FF,
            fogColor = 0xEEDDFF,
            waterColor = 0x44BBEE,
            grassColor = 0xFF99CC,
            temperature = -0.2f,
            downfall = 0.8f,
            hasPrecipitation = true,
            vegetationPreset = BiomeVegetationPreset.CHERRY_GROVE,
        )
        val builtName = BiomeSpiritNaming.buildName(customCherry)
        assertTrue(builtName.siblings.size >= 4, "Expected multi-slot styled components, got ${builtName.siblings.size}")
        assertTrue(builtName.siblings.all { it.style.color != null || it.string.isEmpty() || it.contents.toString().contains("sep") })
    }

    @Test
    fun `worldgen settings filter excludes runtime ideawork keys and mixin is registered`() {
        assertTrue(WorldGenSettingsFilter.shouldExcludeKey(ResourceLocation("ideawork", "hex_ee42fa47_ks_1")))
        assertFalse(WorldGenSettingsFilter.shouldExcludeKey(ResourceLocation("minecraft", "overworld")))
        assertFalse(WorldGenSettingsFilter.shouldExcludeKey(ResourceLocation("minecraft", "the_nether")))
        assertFalse(WorldGenSettingsFilter.shouldExcludeKey(ResourceLocation("minecraft", "the_end")))
        assertFalse(WorldGenSettingsFilter.shouldExcludeKey(ResourceLocation("twilightforest", "twilight_forest")))

        val mixinJsonPath = Path.of("src", "main", "resources", "miehex_revolution-common.mixins.json")
        assertTrue(Files.exists(mixinJsonPath))
        val mixinsObj = JsonParser.parseString(Files.readString(mixinJsonPath)).asJsonObject
        val mixinNames = mixinsObj.getAsJsonArray("mixins").map { it.asString }
        assertTrue("MixinWorldGenSettings" in mixinNames, "Expected MixinWorldGenSettings in miehex_revolution-common.mixins.json")

        FiniteRealmExpander.clear()
        assertEquals(0 to 0, FiniteRealmExpander.pendingCounts())
    }

    @Test
    fun `issue 9 fixes cover unbound multi-biome climate, resilient blueprint nbt, biome fallback names, and lang keys`() {
        val bp = RealmBlueprint()
            .withChannel(NoiseChannel.HEIGHT, NoiseMap.create(42L).withWavelength(96.0))
            .withAutoAddedBiome(BiomeSpiritSpec(mode = BiomeSpiritMode.EXISTING, existingBiomeId = ResourceLocation("minecraft", "plains")))
            .withAutoAddedBiome(BiomeSpiritSpec(mode = BiomeSpiritMode.EXISTING, existingBiomeId = ResourceLocation("minecraft", "desert")))
            .withAutoAddedBiome(BiomeSpiritSpec(mode = BiomeSpiritMode.EXISTING, existingBiomeId = ResourceLocation("minecraft", "cherry_grove")))
            .withAutoAddedBiome(BiomeSpiritSpec(mode = BiomeSpiritMode.EXISTING, existingBiomeId = ResourceLocation("minecraft", "ocean")))

        assertFalse(bp.hasAnyClimateChannel)
        val breakdown = NoisePreviewTextureCache.computeBiomeBreakdown(bp, builtRadius = -1, targetRadius = 2)
        assertEquals(4, breakdown.size)
        assertTrue(breakdown.count { it.second > 0f } >= 2, "Expected >= 2 biomes with positive share under auto climate")
        assertEquals(100.0, breakdown.sumOf { it.second.toDouble() }, 0.5)

        val zonePixels = NoisePreviewTextureCache.renderKeystoneMapPixels(
            bp = bp,
            builtRadius = -1,
            targetRadius = 2,
            layerMode = NoisePreviewTextureCache.PreviewLayerMode.BIOME_ZONES,
            size = NoisePreviewTextureCache.KEYSTONE_MAP_SIZE,
        )
        assertTrue(zonePixels.toSet().size >= 6, "Expected multi-biome zone colors even without bound T/M/C channels")

        // Corrupted channel NBT should be skipped cleanly without wiping biomes or healthy HEIGHT channel
        val corruptTag = bp.toTag()
        corruptTag.getCompound("channels").put(NoiseChannel.TEMPERATURE.key, net.minecraft.nbt.CompoundTag())
        val recovered = RealmBlueprint.fromTag(corruptTag)
        assertNotNull(recovered)
        assertEquals(4, recovered!!.biomes.size)
        assertNotNull(recovered.heightMap)
        assertNull(recovered.channels[NoiseChannel.TEMPERATURE])

        // Addon & vanilla biome fallback names
        assertEquals("Cherry Grove", BiomeSpiritSpec.formatBiomeFallbackName(ResourceLocation("minecraft", "cherry_grove")))
        assertEquals("Astral Grove (example_addon)", BiomeSpiritSpec.formatBiomeFallbackName(ResourceLocation("example_addon", "astral_grove")))

        // New localization keys present in all 3 languages
        val newKeys = listOf(
            "miehex_revolution.keystone.preview.hover_void_biome",
            "miehex_revolution.keystone.preview.default_biome",
            "miehex_revolution.keystone.preview.default_biome_full",
            "miehex_revolution.keystone.preview.auto_climate",
            "miehex_revolution.keystone.lens.biomes_default",
            "miehex_revolution.keystone.lens.biomes_named",
        )
        val root = Path.of("src", "main", "resources", "assets", "miehex_revolution", "lang")
        val langObjs = HashMap<String, com.google.gson.JsonObject>()
        for (langFile in listOf("en_us.json", "zh_cn.json", "lzh.json")) {
            val obj = JsonParser.parseString(Files.readString(root.resolve(langFile))).asJsonObject
            langObjs[langFile] = obj
            for (k in newKeys) {
                assertTrue(obj.has(k), "Missing $k in $langFile")
            }
        }
        val zh = langObjs["zh_cn.json"]!!
        assertEquals("虚空", zh.get("miehex_revolution.keystone.preview.default_biome").asString)
        assertEquals("虚空（100%）", zh.get("miehex_revolution.keystone.preview.default_biome_full").asString)
        assertEquals("虚空", zh.get("miehex_revolution.keystone.lens.biomes_default").asString)
        assertFalse(zh.get("miehex_revolution.keystone.lens.biomes_default").asString.contains("默认群系"))
        val en = langObjs["en_us.json"]!!
        assertEquals("The Void", en.get("miehex_revolution.keystone.preview.default_biome").asString)
        assertEquals("The Void", en.get("miehex_revolution.keystone.lens.biomes_default").asString)
        val lzh = langObjs["lzh.json"]!!
        assertEquals("虛空", lzh.get("miehex_revolution.keystone.preview.default_biome").asString)
        assertEquals("虛空", lzh.get("miehex_revolution.keystone.lens.biomes_default").asString)
    }

    @Test
    fun `blueprint custom sky rgb round-trips nbt and sanctum multiblock geometry is symmetric`() {
        val bp = RealmBlueprint()
            .withChannel(NoiseChannel.HEIGHT, NoiseMap.create(9L))
            .withCustomSkyRgb(0x3A88FF)
        assertNotEquals(bp.cacheKey(), bp.withCustomSkyRgb(0xFF55AA).cacheKey())
        assertNotEquals(bp.cacheKey(), bp.withCustomSkyRgb(null).cacheKey())

        val decoded = RealmBlueprint.fromTag(bp.toTag())
        assertNotNull(decoded)
        assertEquals(0x3A88FF, decoded!!.customSkyRgb)

        val legacyTag = bp.withCustomSkyRgb(null).toTag()
        assertNull(RealmBlueprint.fromTag(legacyTag)!!.customSkyRgb)

        // Sanctum Patchouli DenseMultiblock pattern invariants
        val pattern = RealmSanctumStructure.PATTERN
        assertEquals(4, pattern.size)
        for (layer in pattern) {
            assertEquals(5, layer.size)
            for (row in layer) {
                assertEquals(5, row.length)
            }
            // 4-way 90-degree rotational symmetry within each horizontal layer
            for (x in 0 until 5) {
                for (z in 0 until 5) {
                    assertEquals(layer[x][z], layer[4 - z][x], "Asymmetric cell at ($x, $z)")
                }
            }
        }
        assertEquals('0', pattern[3][2][2], "Controller '0' must be at center of bottom layer")
        val charCounts = HashMap<Char, Int>()
        for (layer in pattern) {
            for (row in layer) {
                for (ch in row) {
                    charCounts[ch] = (charCounts[ch] ?: 0) + 1
                }
            }
        }
        assertEquals(1, charCounts['0'])
        assertEquals(4, charCounts['A'])
        assertEquals(8, charCounts['D'])
        assertEquals(4, charCounts['S'])
        assertEquals(4, charCounts['P'])
        assertEquals(4, charCounts['U'])
        assertEquals(4, charCounts['K'])
        assertEquals(3, charCounts[' '])
        assertEquals(28, RealmSanctumStructure.STRUCTURAL_TOTAL)
        assertEquals(4, RealmSanctumStructure.CORNER_CROWN_OFFSETS.size)

        val resRoot = Path.of("src", "main", "resources")

        // Multi-color sky pigment round-trips NBT & cacheKey cleanly
        val multiSky = bp.withCustomSkyColors(listOf(0x54398A, 0xCFA0F3, 0xFECBE6))
        assertEquals(0x54398A, multiSky.customSkyRgb)
        assertEquals(listOf(0x54398A, 0xCFA0F3, 0xFECBE6), multiSky.effectiveSkyColors())
        val decodedMultiSky = RealmBlueprint.fromTag(multiSky.toTag())
        assertNotNull(decodedMultiSky)
        assertEquals(listOf(0x54398A, 0xCFA0F3, 0xFECBE6), decodedMultiSky!!.effectiveSkyColors())

        // Issue #10 P0: Multi-biome blueprint with null climateAnchor on index 0 still samples multiple biomes!
        val legacyNullAnchorBp = RealmBlueprint(
            channels = mapOf(NoiseChannel.HEIGHT to NoiseMap.create(42L)),
            biomes = listOf(
                cn.xm1221.MieHexRevolution.ideawork.noise.SealedBiomeEntry(
                    BiomeSpiritSpec(mode = BiomeSpiritMode.EXISTING, existingBiomeId = ResourceLocation("minecraft", "ocean")),
                    climateAnchor = null,
                ),
                cn.xm1221.MieHexRevolution.ideawork.noise.SealedBiomeEntry(
                    BiomeSpiritSpec(mode = BiomeSpiritMode.EXISTING, existingBiomeId = ResourceLocation("minecraft", "deep_dark")),
                    climateAnchor = Triple(0.3, -0.2, 0.4),
                ),
            ),
        )
        val breakdownNullAnchor = NoisePreviewTextureCache.computeBiomeBreakdown(legacyNullAnchorBp, -1, 2)
        assertEquals(2, breakdownNullAnchor.size)
        assertTrue(breakdownNullAnchor.count { it.second > 0f } == 2, "Expected both biomes to get positive share even when biomes[0].climateAnchor == null")

        for (modelRel in listOf(
            "assets/miehex_revolution/models/block/realm_pylon_lower.json",
            "assets/miehex_revolution/models/block/realm_pylon_upper.json",
        )) {
            val obj = JsonParser.parseString(Files.readString(resRoot.resolve(modelRel))).asJsonObject
            assertEquals("minecraft:block/block", obj.get("parent")?.asString, "Missing block/block parent in $modelRel")
        }

        val pylonItemModel = JsonParser.parseString(
            Files.readString(resRoot.resolve("assets/miehex_revolution/models/item/realm_pylon.json")),
        ).asJsonObject
        assertTrue(pylonItemModel.has("display"), "Missing display transforms in realm_pylon item model")

        val pickaxeTag = JsonParser.parseString(
            Files.readString(resRoot.resolve("data/minecraft/tags/blocks/mineable/pickaxe.json")),
        ).asJsonObject
        val tagValues = pickaxeTag.getAsJsonArray("values").map { it.asString }.toSet()
        assertTrue("miehex_revolution:realm_keystone" in tagValues)
        assertFalse("miehex_revolution:realm_astrolabe" in tagValues, "Deprecated realm_astrolabe should be removed from pickaxe tag")
        assertTrue("miehex_revolution:realm_pylon" in tagValues)

        // Patchouli multiblock page present (moved to greatwork/idea_realm.json in PR #13)
        val patchouliEntry = JsonParser.parseString(
            Files.readString(resRoot.resolve("assets/hexcasting/patchouli_books/thehexbook/en_us/entries/greatwork/idea_realm.json")),
        ).asJsonObject
        val hasMultiblockPage = patchouliEntry.getAsJsonArray("pages").any { el ->
            val p = el.asJsonObject
            p.get("type")?.asString == "patchouli:multiblock" &&
                p.get("multiblock_id")?.asString == "miehex_revolution:realm_sanctum"
        }
        assertTrue(hasMultiblockPage, "idea_realm Patchouli entry missing patchouli:multiblock page")

        // Verify all unified Sanctum & channel translation keys exist across en_us, zh_cn, and lzh,
        // and radius_val uses 3 %s placeholders
        val sanctumKeys = listOf(
            "block.miehex_revolution.realm_pylon",
            "miehex_revolution.page.idea_realm.astrolabe",
            "miehex_revolution.page.idea_realm.sanctum_title",
            "miehex_revolution.page.idea_realm.sanctum",
            "miehex_revolution.astrolabe.incomplete",
            "miehex_revolution.astrolabe.guide_on",
            "miehex_revolution.astrolabe.guide_off",
            "miehex_revolution.astrolabe.part.clear_air",
            "miehex_revolution.astrolabe.badge.unformed",
            "miehex_revolution.astrolabe.ui.noise_slots",
            "miehex_revolution.astrolabe.ui.sky_slot",
            "miehex_revolution.astrolabe.ui.feed_slot",
            "miehex_revolution.astrolabe.ui.biome_slots",
            "miehex_revolution.astrolabe.ui.radius_val",
            "miehex_revolution.astrolabe.ui.dry_short",
            "miehex_revolution.astrolabe.ui.btn_guide_on",
            "miehex_revolution.astrolabe.ui.btn_guide_off",
            "miehex_revolution.astrolabe.ui.btn_open",
            "miehex_revolution.astrolabe.ui.btn_supplying",
            "miehex_revolution.astrolabe.tip.sky_color",
            "miehex_revolution.astrolabe.tip.biome_spirit",
            "miehex_revolution.astrolabe.tip.feeder",
            "miehex_revolution.astrolabe.tip.sky_rgb",
            "miehex_revolution.astrolabe.tip.sky_auto",
            "miehex_revolution.keystone.phase.opening",
            "miehex_revolution.keystone.ui.title_sanctum",
            "miehex_revolution.keystone.ui.sky_group",
            "miehex_revolution.keystone.ui.mode_void",
            "miehex_revolution.keystone.ui.mode_terrain",
            "miehex_revolution.keystone.ui.sanctum_boost",
            "miehex_revolution.keystone.ui.media_dust",
            "miehex_revolution.keystone.ui.btn_opening",
            "miehex_revolution.keystone.tip.sky_multi",
            "miehex_revolution.keystone.lens.sanctum_formed",
            "miehex_revolution.channel.height.short",
            "miehex_revolution.channel.temperature.short",
            "miehex_revolution.channel.humidity.short",
            "miehex_revolution.channel.continents.short",
            "miehex_revolution.channel.erosion.short",
            "miehex_revolution.channel.weirdness.short",
            "miehex_revolution.channel.status.bound",
            "miehex_revolution.channel.status.unbound",
            "miehex_revolution.channel.summary.void_none",
            "miehex_revolution.channel.summary.void_with",
        )
        val removedKeys = listOf(
            "block.miehex_revolution.realm_astrolabe",
            "miehex_revolution.astrolabe.part.amethyst_inlay",
            "miehex_revolution.astrolabe.part.floor_tile",
            "miehex_revolution.astrolabe.part.cardinal_accent",
            "miehex_revolution.astrolabe.part.pylon",
            "miehex_revolution.astrolabe.part.crystal_crown",
        )
        val root = resRoot.resolve("assets/miehex_revolution/lang")
        val extraKeys = listOf(
            "item.miehex_revolution.infinite_matter",
            "item.miehex_revolution.infinite_matter.tooltip",
            "miehex_revolution.keystone.feed.infinite",
            "miehex_revolution.keystone.item.stored_media",
            "miehex_revolution.keystone.ui.btn_deposit",
            "miehex_revolution.keystone.ui.btn_infinite",
            "miehex_revolution.keystone.tip.locked",
            "miehex_revolution.keystone.tip.progress_breakdown",
            "miehex_revolution.keystone.biome_scale.compact",
            "miehex_revolution.keystone.biome_scale.normal",
            "miehex_revolution.keystone.biome_scale.large",
        )
        for (langFile in listOf("en_us.json", "zh_cn.json", "lzh.json")) {
            val obj = JsonParser.parseString(Files.readString(root.resolve(langFile))).asJsonObject
            for (k in sanctumKeys + extraKeys) {
                assertTrue(obj.has(k), "Missing $k in $langFile")
            }
            for (rk in removedKeys) {
                assertFalse(obj.has(rk), "Obsolete key $rk still present in $langFile")
            }
            val radiusFmt = obj.get("miehex_revolution.astrolabe.ui.radius_val").asString
            assertEquals(3, Regex("%s").findAll(radiusFmt).count(), "radius_val must have 3 %s placeholders in $langFile: $radiusFmt")
        }
    }

    @Test
    fun `balanced spherical anchors and biome scale produce rich multi-biome distribution without single-biome collapse`() {
        val spirits = listOf(
            BiomeSpiritSpec(mode = BiomeSpiritMode.EXISTING, existingBiomeId = ResourceLocation("minecraft", "plains")),
            BiomeSpiritSpec(mode = BiomeSpiritMode.EXISTING, existingBiomeId = ResourceLocation("minecraft", "desert")),
            BiomeSpiritSpec(mode = BiomeSpiritMode.EXISTING, existingBiomeId = ResourceLocation("minecraft", "badlands")),
            BiomeSpiritSpec(mode = BiomeSpiritMode.EXISTING, existingBiomeId = ResourceLocation("minecraft", "snowy_slopes")),
        )
        var baseBp = RealmBlueprint().withChannel(NoiseChannel.HEIGHT, NoiseMap.create(1024L))
        for (s in spirits) {
            baseBp = baseBp.withAutoAddedBiome(s)
        }

        // All auto anchors sit on an equal-radius sphere so no temperate biome at origin swallows corners,
        // and identical-climate biomes (desert + badlands) stay well separated.
        val anchors = (0 until spirits.size).map { baseBp.derivedClimateAnchorFor(it) }
        for (a in anchors) {
            val norm = kotlin.math.sqrt(a.first * a.first + a.second * a.second + a.third * a.third)
            assertEquals(0.72, norm, 0.02, "Auto anchor $a should lie on equal-radius sphere")
        }
        for (i in anchors.indices) {
            for (j in (i + 1) until anchors.size) {
                val dx = anchors[i].first - anchors[j].first
                val dy = anchors[i].second - anchors[j].second
                val dz = anchors[i].third - anchors[j].third
                val dist = kotlin.math.sqrt(dx * dx + dy * dy + dz * dz)
                assertTrue(dist > 0.85, "Auto anchors $i and $j collided (dist=$dist)")
            }
        }

        // BiomeScale round-trips NBT and changes cacheKey
        val compactBp = baseBp.withBiomeScale(RealmBiomeScale.COMPACT)
        val largeBp = baseBp.withBiomeScale(RealmBiomeScale.LARGE)
        assertNotEquals(compactBp.cacheKey(), baseBp.cacheKey())
        assertNotEquals(largeBp.cacheKey(), baseBp.cacheKey())
        assertEquals(RealmBiomeScale.COMPACT, RealmBlueprint.fromTag(compactBp.toTag())?.biomeScale)
        assertEquals(RealmBiomeScale.LARGE, RealmBlueprint.fromTag(largeBp.toTag())?.biomeScale)

        // Even on a small 5x5 chunk (80x80 block) realm, COMPACT & NORMAL surface >= 3 of 4 biomes (no single-biome dominance)
        val compactBreakdown = NoisePreviewTextureCache.computeBiomeBreakdown(compactBp, builtRadius = -1, targetRadius = 2)
        assertTrue(
            compactBreakdown.count { it.second > 0f } >= 3,
            "Expected >= 3 active biomes in 5x5 compact realm, got $compactBreakdown",
        )
        assertTrue(
            compactBreakdown.first().second < 75f,
            "No single biome should swallow >75% in compact 4-biome realm: $compactBreakdown",
        )

        // Smaller biome scale produces strictly more biome transitions than LARGE across the same area
        fun countTransitions(bp: RealmBlueprint): Int {
            var transitions = 0
            for (z in -64..64 step 4) {
                var prev = bp.sampleBiomeIndexAt(-64.0, z.toDouble())
                for (x in -60..64 step 4) {
                    val cur = bp.sampleBiomeIndexAt(x.toDouble(), z.toDouble())
                    if (cur != prev) transitions++
                    prev = cur
                }
            }
            return transitions
        }
        val compactTransitions = countTransitions(compactBp)
        val largeTransitions = countTransitions(largeBp)
        assertTrue(
            compactTransitions > largeTransitions,
            "Expected COMPACT transitions ($compactTransitions) > LARGE transitions ($largeTransitions)",
        )

        // Reusing the same NoiseMap across all 3 climate slots still channel-salts & preserves multi-biome diversity
        val shared = NoiseMap.create(777L)
        val boundBp = baseBp
            .withChannel(NoiseChannel.TEMPERATURE, shared)
            .withChannel(NoiseChannel.HUMIDITY, shared)
            .withChannel(NoiseChannel.CONTINENTS, shared)
        val boundBreakdown = NoisePreviewTextureCache.computeBiomeBreakdown(boundBp, builtRadius = -1, targetRadius = 2)
        assertTrue(
            boundBreakdown.count { it.second > 0f } >= 3,
            "Expected >= 3 biomes when binding shared climate map, got $boundBreakdown",
        )
        assertTrue(
            boundBreakdown.first().second < 70f,
            "Bound climate map should not collapse to a single biome: $boundBreakdown",
        )

        // Default sea level is vanilla Overworld Y=63, and normalized [-1, 1] height maps cleanly around it (land-dominant)
        assertEquals(63, RealmBlueprint.DEFAULT_SEA_LEVEL)
        val normHeight = NoiseMap.create(12345L).boundToChannel(NoiseChannel.HEIGHT)
        var underwater = 0
        var totalSamples = 0
        for (x in -64..64 step 4) {
            for (z in -64..64 step 4) {
                val y = normHeight.sampleForChannel(x.toDouble(), z.toDouble(), NoiseChannel.HEIGHT)
                assertTrue(y in 40.0..112.0, "Normalized height must sit in Overworld band [40, 112], got $y")
                if (y < RealmBlueprint.DEFAULT_SEA_LEVEL) underwater++
                totalSamples++
            }
        }
        val oceanRatio = underwater.toDouble() / totalSamples.toDouble()
        assertTrue(oceanRatio in 0.05..0.42, "Expected balanced land-dominant ocean ratio at Y=63, got ${oceanRatio * 100}%")
        val centerY = normHeight.sampleForChannel(0.0, 0.0, NoiseChannel.HEIGHT)

        // NoisePaintLayer round-trips NBT, applies O(1) bilinear deltas, keeps border pixels live, and lifts past Y=180
        val g = cn.xm1221.MieHexRevolution.ideawork.noise.NoisePaintLayer.DEFAULT_GRID_SIZE
        val bytes = ByteArray(g * g)
        for (gz in 12..19) {
            for (gx in 12..19) {
                bytes[gz * g + gx] = 90.toByte()
            }
        }
        val paintLayer = cn.xm1221.MieHexRevolution.ideawork.noise.NoisePaintLayer(g, -32, 80, bytes)
        val painted = normHeight.withPaintLayer(paintLayer)
        val decoded = NoiseMap.fromTag(painted.toTag())!!
        assertEquals(painted, decoded)
        val liftedY = decoded.sampleForChannel(8.0, 8.0, NoiseChannel.HEIGHT)
        assertTrue(liftedY > centerY + 25.0, "Expected positive paint delta to lift height ($liftedY vs $centerY)")
        val edgeBytes = ByteArray(g * g) { 100.toByte() }
        val edgeLayer = cn.xm1221.MieHexRevolution.ideawork.noise.NoisePaintLayer(g, 0, 16, edgeBytes)
        assertTrue(edgeLayer.sampleDelta(0.0, 0.0) > 2.5, "Corner (0,0) inside painted realm must keep full delta")
        assertTrue(edgeLayer.sampleDelta(16.0, 16.0) > 2.5, "Far corner (16,16) inside painted realm must keep full delta")
        assertTrue(edgeLayer.sampleDelta(-2.0, 8.0) in 0.8..2.2, "2-block outer feather should smoothly taper")
        assertEquals(0.0, edgeLayer.sampleDelta(-5.0, 8.0), 1e-9, "Beyond feather margin should return 0.0")

        val maxLiftBytes = ByteArray(g * g) { 127.toByte() }
        val maxPainted = normHeight.withPaintLayer(
            cn.xm1221.MieHexRevolution.ideawork.noise.NoisePaintLayer(g, 0, 16, maxLiftBytes),
        )
        val liftedPeakY = maxPainted.sampleForChannel(8.0, 8.0, NoiseChannel.HEIGHT)
        assertTrue(liftedPeakY > 170.0, "Max brush lift must raise terrain well above Y=170 (got $liftedPeakY)")
        val canvasPixels = NoisePreviewTextureCache.renderNoiseCanvasPixels(
            baseBp.withChannel(NoiseChannel.HEIGHT, decoded),
            NoiseChannel.HEIGHT,
            decoded,
            targetRadius = 2,
            size = 64,
        )
        assertEquals(64 * 64, canvasPixels.size)
        assertTrue(canvasPixels.toSet().size >= 6)

        // Noise blend round-trips NBT & produces intermediate values
        val mA = NoiseMap.create(101L)
        val mB = NoiseMap.create(202L)
        val blended = mA.withBlend(mB, 0.5)
        assertEquals(blended, NoiseMap.fromTag(blended.toTag()))
        val vA = mA.sampleNormalized(12.0, -24.0, NoiseChannel.HEIGHT)
        val vB = mB.sampleNormalized(12.0, -24.0, NoiseChannel.HEIGHT)
        val vMix = blended.sampleNormalized(12.0, -24.0, NoiseChannel.HEIGHT)
        assertEquals((vA + vB) * 0.5, vMix, 1e-6)

        // Day-night cycle ticks round-trip in RealmBlueprint and select idea_cycle vs fixed dimension types
        val fastBp = baseBp.withDayCycleTicks(6000L)
        val decodedFast = RealmBlueprint.fromTag(fastBp.toTag())!!
        assertEquals(6000L, decodedFast.dayCycleTicks)
        assertTrue(decodedFast.hasActiveDayCycle())
        assertEquals(cn.xm1221.MieHexRevolution.ideawork.RealmPalette.DIM_TYPE_CYCLE, decodedFast.effectiveDimensionTypeId())

        val frozenBp = baseBp.withDayCycleTicks(0L)
        assertEquals(0L, RealmBlueprint.fromTag(frozenBp.toTag())!!.dayCycleTicks)
        assertFalse(frozenBp.hasActiveDayCycle())
        assertEquals(cn.xm1221.MieHexRevolution.ideawork.RealmPalette.DIM_TYPE_DAY, frozenBp.effectiveDimensionTypeId())
    }

    @Test
    fun `height evaluation is smooth per block within a 4x4 quart and server realm limit defaults to 8`() {
        // Painted & stamped mountain must vary smoothly across all 4 blocks of a single 4x4 quart
        val g = cn.xm1221.MieHexRevolution.ideawork.noise.NoisePaintLayer.DEFAULT_GRID_SIZE
        val paintBytes = ByteArray(g * g)
        for (gz in 14..18) {
            for (gx in 14..18) {
                paintBytes[gz * g + gx] = 110.toByte()
            }
        }
        val steepMap = NoiseMap.create(31415L)
            .withStamp(8.0, 8.0, 10.0, 2.5, isAdd = true)
            .withPaintLayer(cn.xm1221.MieHexRevolution.ideawork.noise.NoisePaintLayer(g, -32, 64, paintBytes))

        val quartHeights = (4..7).map { x ->
            steepMap.sampleForChannel(x.toDouble(), 8.0, NoiseChannel.HEIGHT)
        }
        assertEquals(4, quartHeights.distinct().size, "Expected 4 distinct per-block heights inside one 4x4 quart: $quartHeights")
        assertTrue(
            quartHeights[3] > quartHeights[2] && quartHeights[2] > quartHeights[1] && quartHeights[1] > quartHeights[0],
            "Expected monotonically rising smooth slope toward peak at (8, 8): $quartHeights",
        )

        // Verify NoiseMapDensityFunctions routes HEIGHT to BlockColumnCache2DDensityFunction (not 4x4 flatCache)
        val densitySrc = Files.readString(
            Path.of("src", "main", "kotlin", "cn", "xm1221", "MieHexRevolution", "ideawork", "noise", "NoiseMapDensityFunctions.kt"),
        )
        assertTrue(densitySrc.contains("class BlockColumnCache2DDensityFunction"))
        assertTrue(densitySrc.contains("fun height2D("))
        val stemSrc = Files.readString(
            Path.of("src", "main", "kotlin", "cn", "xm1221", "MieHexRevolution", "ideawork", "noise", "IdeaStemBuilder.kt"),
        )
        assertTrue(stemSrc.contains("NoiseMapDensityFunctions.height2D(heightMap)"))

        // Server-configurable per-player Idea Realm limit defaults to 8
        val serverCfg = cn.xm1221.MieHexRevolution.config.Miehex_revolutionServerConfig.ServerConfig()
        assertEquals(8, serverCfg.maxPersistentRealmsPerPlayer)
        serverCfg.validatePostLoad()
        assertEquals(8, serverCfg.maxPersistentRealmsPerPlayer)
    }

    @Test
    fun `issue 12 audit fixes cover cached dossier stats, async worldgen executor, load ordering, permissions, and ux keys`() {
        val bp = RealmBlueprint()
            .withChannel(NoiseChannel.HEIGHT, NoiseMap.create(2026L))
            .withAutoAddedBiome(BiomeSpiritSpec(mode = BiomeSpiritMode.EXISTING, existingBiomeId = ResourceLocation("minecraft", "plains")))
            .withAutoAddedBiome(BiomeSpiritSpec(mode = BiomeSpiritMode.EXISTING, existingBiomeId = ResourceLocation("minecraft", "cherry_grove")))

        NoisePreviewTextureCache.clear()
        val stats1 = NoisePreviewTextureCache.getOrComputeDossierStats(bp, -1, 2)
        val stats2 = NoisePreviewTextureCache.getOrComputeDossierStats(bp, -1, 2)
        assertTrue(stats1 === stats2, "Dossier stats must return cached instance for identical (blueprint, builtRadius, targetRadius)")
        assertEquals(2, stats1.breakdown.size)
        assertTrue(stats1.minElevation in 40..112)
        assertTrue(stats1.maxElevation >= stats1.minElevation)

        val expanderSrc = Files.readString(
            Path.of("src", "main", "kotlin", "cn", "xm1221", "MieHexRevolution", "ideawork", "FiniteRealmExpander.kt"),
        )
        assertTrue(expanderSrc.contains("Util.backgroundExecutor()"), "FiniteRealmExpander must dispatch async noise on Util.backgroundExecutor()")
        assertFalse(expanderSrc.contains("Runnable::run"), "FiniteRealmExpander must not inline noise futures via Runnable::run")
        assertTrue(expanderSrc.contains("forWorldGenRegion("), "Async noise must use WorldGenRegion-scoped StructureManager")

        val beSrc = Files.readString(
            Path.of("src", "main", "kotlin", "cn", "xm1221", "MieHexRevolution", "block", "keystone", "RealmKeystoneBlockEntity.kt"),
        )
        val loadIdx = beSrc.indexOf("override fun load(tag: CompoundTag)")
        assertTrue(loadIdx > 0)
        val loadBody = beSrc.substring(loadIdx)
        val returnGateReadIdx = loadBody.indexOf("isReturnGate = tag.getBoolean(KEY_IS_RETURN_GATE)")
        val isCreatedUseIdx = loadBody.indexOf("!isCreated")
        assertTrue(
            returnGateReadIdx in 1 until isCreatedUseIdx,
            "isReturnGate must be deserialized before reading isCreated in load()",
        )
        assertFalse(beSrc.contains("fun sealBiomeSpirit("), "Dead sealBiomeSpirit overload should be removed")
        assertFalse(beSrc.contains("fun sendUnneededItemHint("), "Dead sendUnneededItemHint should be removed")

        val blockSrc = Files.readString(
            Path.of("src", "main", "kotlin", "cn", "xm1221", "MieHexRevolution", "block", "keystone", "RealmKeystoneBlock.kt"),
        )
        assertFalse(blockSrc.contains("isWearingScryingLens"), "Dead isWearingScryingLens helper should be removed")

        // Unified 6-mode sky & time system: CYCLE uses Chrono Dial speed; fixed modes freeze time automatically
        val eternalNight = bp.withSkyPreset(RealmSkyPreset.NIGHT)
        assertEquals(0L, eternalNight.dayCycleTicks)
        assertFalse(eternalNight.hasActiveDayCycle())
        assertEquals(cn.xm1221.MieHexRevolution.ideawork.RealmPalette.DIM_TYPE_NIGHT, eternalNight.effectiveDimensionTypeId())

        val backToCycle = eternalNight.withSkyPreset(RealmSkyPreset.CYCLE)
        assertEquals(RealmBlueprint.DEFAULT_DAY_CYCLE_TICKS, backToCycle.dayCycleTicks)
        assertTrue(backToCycle.hasActiveDayCycle())
        assertEquals(cn.xm1221.MieHexRevolution.ideawork.RealmPalette.DIM_TYPE_CYCLE, backToCycle.effectiveDimensionTypeId())

        val imprintedFromNight = eternalNight.withDayCycleTicks(12000L)
        assertEquals(RealmSkyPreset.CYCLE, imprintedFromNight.effectiveSkyPreset())
        assertTrue(imprintedFromNight.hasActiveDayCycle())

        val requiredUxKeys = listOf(
            "miehex_revolution.keystone.sky.cycle",
            "miehex_revolution.keystone.phase.expanding",
            "miehex_revolution.keystone.ui.void_generate_hint",
            "miehex_revolution.keystone.paint.hint",
            "miehex_revolution.keystone.map.pan_hint",
            "miehex_revolution.keystone.map.scroll_hint",
            "miehex_revolution.keystone.ui.btn_ready_cast",
            "miehex_revolution.keystone.tip.sanctum_optional",
            "miehex_revolution.keystone.tip.toggle_guide",
            "miehex_revolution.keystone.tip.noise_inspect_locked",
            "miehex_revolution.keystone.tip.noise_paint_or_clear",
            "miehex_revolution.keystone.tip.noise_generate_or_imprint",
            "miehex_revolution.keystone.tip.chrono_hint",
            "miehex_revolution.keystone.tip.sky_hint",
            "miehex_revolution.keystone.tip.canvas_back",
            "miehex_revolution.keystone.tip.canvas_reroll",
            "miehex_revolution.keystone.tip.canvas_wavelength",
            "miehex_revolution.keystone.tip.canvas_undo",
            "miehex_revolution.keystone.tip.canvas_clear",
            "miehex_revolution.keystone.tip.zoom_out",
            "miehex_revolution.keystone.tip.zoom_in",
            "miehex_revolution.keystone.tip.zoom_reset",
            "miehex_revolution.keystone.tip.radius_blocks",
            "miehex_revolution.keystone.tip.radius_sanctum_cap",
            "miehex_revolution.keystone.tip.sea_toggle",
            "miehex_revolution.keystone.tip.sea_scroll",
            "miehex_revolution.keystone.tip.biome_scale",
            "miehex_revolution.keystone.tip.ready_cast",
            "miehex_revolution.keystone.ui.access_public",
            "miehex_revolution.keystone.ui.access_private",
            "miehex_revolution.keystone.tip.access_public",
            "miehex_revolution.keystone.tip.access_private",
            "miehex_revolution.keystone.ui.open_can_expand",
        )
        val langRoot = Path.of("src", "main", "resources", "assets", "miehex_revolution", "lang")
        for (langFile in listOf("en_us.json", "zh_cn.json", "lzh.json")) {
            val obj = JsonParser.parseString(Files.readString(langRoot.resolve(langFile))).asJsonObject
            for (k in requiredUxKeys) {
                assertTrue(obj.has(k), "Missing UX key $k in $langFile")
            }
        }
    }

    @Test
    fun `finite realm world border geometry aligns flush with chunk perimeter and mixin is registered`() {
        assertEquals(8.0, FiniteChunkMath.WORLD_BORDER_CENTER, 1e-9)
        for (r in 0..8) {
            val size = FiniteChunkMath.worldBorderSize(r)
            val minC = FiniteChunkMath.worldBorderMinCoord(r)
            val maxC = FiniteChunkMath.worldBorderMaxCoord(r)
            assertEquals((2 * r + 1) * 16.0, size, 1e-9, "Border size mismatch for radius $r")
            assertEquals(minC, FiniteChunkMath.WORLD_BORDER_CENTER - size / 2.0, 1e-9, "Min coord mismatch for radius $r")
            assertEquals(maxC, FiniteChunkMath.WORLD_BORDER_CENTER + size / 2.0, 1e-9, "Max coord mismatch for radius $r")

            // Outermost blocks in chunks [-r, r] are strictly inside; adjacent chunks are strictly outside
            val minBlock = -r * 16
            val maxBlock = (r + 1) * 16 - 1
            assertTrue((minBlock + 1) > minC && minBlock < maxC, "Min in-bounds block must lie inside border for r=$r")
            assertTrue((maxBlock + 1) > minC && maxBlock < maxC, "Max in-bounds block must lie inside border for r=$r")
            assertFalse(((minBlock - 1) + 1) > minC, "Block left of -r*16 must lie outside border for r=$r")
            assertFalse((maxBlock + 1) < maxC, "Block right of (r+1)*16-1 must lie outside border for r=$r")
        }

        // Smooth expansion lerp duration scales per ring within [1500, 6000] ms
        assertEquals(1800L, FiniteChunkMath.worldBorderLerpDurationMs(0, 1))
        assertEquals(3600L, FiniteChunkMath.worldBorderLerpDurationMs(1, 3))
        assertEquals(6000L, FiniteChunkMath.worldBorderLerpDurationMs(0, 8))

        val mixinJson = JsonParser.parseString(
            Files.readString(Path.of("src", "main", "resources", "miehex_revolution-common.mixins.json")),
        ).asJsonObject
        val mixins = mixinJson.getAsJsonArray("mixins").map { it.asString }.toSet()
        assertTrue("MixinPlayerListWorldBorder" in mixins, "MixinPlayerListWorldBorder must be registered")
    }
}

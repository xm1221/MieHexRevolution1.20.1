package cn.xm1221.MieHexRevolution.item

import cn.xm1221.ideawork.IdeaWork
import cn.xm1221.ideawork.api.biome.BiomeGrassColorModifier
import cn.xm1221.ideawork.api.biome.BiomeTemperatureModifier
import cn.xm1221.ideawork.api.biome.BiomeVegetationPreset
import cn.xm1221.ideawork.api.biome.DynamicBiomeSpec
import cn.xm1221.ideawork.api.biome.MobSpawnEntry
import net.minecraft.core.RegistryAccess
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.core.registries.Registries
import net.minecraft.nbt.CompoundTag
import net.minecraft.nbt.ListTag
import net.minecraft.nbt.Tag
import net.minecraft.resources.ResourceKey
import net.minecraft.resources.ResourceLocation
import net.minecraft.world.level.biome.Biome
import net.minecraft.world.level.block.Blocks
import java.util.Locale

enum class BiomeSpiritMode {
    BLANK,
    EXISTING,
    CUSTOM,
}

data class BiomeSpiritMobEntry(
    val entityTypeId: ResourceLocation,
    val category: String,
    val weight: Int,
    val minCount: Int,
    val maxCount: Int,
) {
    fun toDynamicEntry(): MobSpawnEntry = MobSpawnEntry(
        entityTypeId = entityTypeId,
        category = category,
        weight = weight,
        minCount = minCount,
        maxCount = maxCount,
    )

    fun toTag(): CompoundTag = CompoundTag().apply {
        putString("entity", entityTypeId.toString())
        putString("category", category)
        putInt("weight", weight)
        putInt("min", minCount)
        putInt("max", maxCount)
    }

    fun cacheKey(): String = "$entityTypeId:$category:$weight:$minCount-$maxCount"

    companion object {
        fun fromTag(tag: CompoundTag): BiomeSpiritMobEntry? {
            val id = ResourceLocation.tryParse(tag.getString("entity")) ?: return null
            val category = tag.getString("category")
            if (category !in MobSpawnEntry.VALID_CATEGORIES) return null
            val weight = tag.getInt("weight").coerceAtLeast(1)
            val min = tag.getInt("min").coerceAtLeast(1)
            val max = tag.getInt("max").coerceAtLeast(min)
            return BiomeSpiritMobEntry(id, category, weight, min, max)
        }
    }
}

data class BiomeSpiritSpec(
    val mode: BiomeSpiritMode = BiomeSpiritMode.BLANK,
    val existingBiomeId: ResourceLocation? = null,
    val baseBiomeId: ResourceLocation? = null,
    val skyColor: Int = DEFAULT_SKY_COLOR,
    val fogColor: Int = DEFAULT_FOG_COLOR,
    val waterColor: Int = DEFAULT_WATER_COLOR,
    val waterFogColor: Int = DEFAULT_WATER_FOG_COLOR,
    val grassColor: Int? = null,
    val foliageColor: Int? = null,
    val temperature: Float = 0.8f,
    val downfall: Float = 0.4f,
    val hasPrecipitation: Boolean = true,
    val topBlockId: ResourceLocation? = null,
    val underBlockId: ResourceLocation? = null,
    val vegetationPreset: BiomeVegetationPreset = BiomeVegetationPreset.INHERIT,
    val mobSpawns: List<BiomeSpiritMobEntry> = emptyList(),
) {
    data class DisplayColors(
        val skyRgb: Int,
        val fogRgb: Int,
        val waterRgb: Int,
        val grassRgb: Int,
        val foliageRgb: Int,
        val surfaceRgb: Int,
    )

    val effectiveSkyColor: Int get() = skyColor and 0xFFFFFF
    val effectiveFogColor: Int get() = fogColor and 0xFFFFFF
    val effectiveWaterColor: Int get() = waterColor and 0xFFFFFF
    val effectiveWaterFogColor: Int get() = waterFogColor and 0xFFFFFF
    val effectiveGrassColor: Int get() = (grassColor ?: DEFAULT_GRASS_COLOR) and 0xFFFFFF
    val effectiveFoliageColor: Int get() = (foliageColor ?: DEFAULT_FOLIAGE_COLOR) and 0xFFFFFF

    fun resolveDisplayColors(
        clientLookup: ((ResourceLocation) -> DisplayColors?)? = null,
    ): DisplayColors {
        if (mode == BiomeSpiritMode.BLANK) {
            return DisplayColors(
                skyRgb = 0xB8C6E8,
                fogRgb = 0xDDE6F8,
                waterRgb = 0x6AA8E8,
                grassRgb = 0x8DB89B,
                foliageRgb = 0x7BA889,
                surfaceRgb = 0x98A2B8,
            )
        }
        if (mode == BiomeSpiritMode.EXISTING && existingBiomeId != null) {
            clientLookup?.invoke(existingBiomeId)?.let { return it }
            CURATED_EXISTING_COLORS[existingBiomeId]?.let { return it }
            return DisplayColors(
                skyRgb = DEFAULT_SKY_COLOR,
                fogRgb = DEFAULT_FOG_COLOR,
                waterRgb = DEFAULT_WATER_COLOR,
                grassRgb = DEFAULT_GRASS_COLOR,
                foliageRgb = DEFAULT_FOLIAGE_COLOR,
                surfaceRgb = DEFAULT_GRASS_COLOR,
            )
        }
        val basePreset = baseBiomeId?.let { clientLookup?.invoke(it) ?: CURATED_EXISTING_COLORS[it] }
        val grass = (grassColor ?: basePreset?.grassRgb ?: DEFAULT_GRASS_COLOR) and 0xFFFFFF
        val foliage = (foliageColor ?: basePreset?.foliageRgb ?: DEFAULT_FOLIAGE_COLOR) and 0xFFFFFF
        val surface = resolveBlockSurfaceRgb(topBlockId) ?: basePreset?.surfaceRgb ?: grass
        return DisplayColors(
            skyRgb = effectiveSkyColor,
            fogRgb = effectiveFogColor,
            waterRgb = effectiveWaterColor,
            grassRgb = grass,
            foliageRgb = foliage,
            surfaceRgb = surface,
        )
    }

    fun upgradeToCustom(registryAccess: RegistryAccess?): BiomeSpiritSpec {
        if (mode == BiomeSpiritMode.CUSTOM) {
            return this
        }
        if (mode == BiomeSpiritMode.BLANK || existingBiomeId == null) {
            return copy(
                mode = BiomeSpiritMode.CUSTOM,
                existingBiomeId = null,
                baseBiomeId = baseBiomeId ?: DEFAULT_BASE_BIOME,
            )
        }

        val biome = registryAccess?.let { access ->
            runCatching {
                access.registryOrThrow(Registries.BIOME)
                    .getOptional(ResourceKey.create(Registries.BIOME, existingBiomeId))
                    .orElse(null)
            }.getOrNull()
        }

        if (biome != null) {
            val effects = biome.specialEffects
            val fallback = CURATED_EXISTING_COLORS[existingBiomeId]
            val curatedClimate = DEFAULT_CURATED_CLIMATE[existingBiomeId]
            val grass = effects.grassColorOverride.orElse(fallback?.grassRgb ?: DEFAULT_GRASS_COLOR)
            val foliage = effects.foliageColorOverride.orElse(fallback?.foliageRgb ?: DEFAULT_FOLIAGE_COLOR)
            return BiomeSpiritSpec(
                mode = BiomeSpiritMode.CUSTOM,
                existingBiomeId = null,
                baseBiomeId = existingBiomeId,
                skyColor = effects.skyColor and 0xFFFFFF,
                fogColor = effects.fogColor and 0xFFFFFF,
                waterColor = effects.waterColor and 0xFFFFFF,
                waterFogColor = effects.waterFogColor and 0xFFFFFF,
                grassColor = grass and 0xFFFFFF,
                foliageColor = foliage and 0xFFFFFF,
                temperature = biome.baseTemperature,
                downfall = curatedClimate?.second ?: 0.4f,
                hasPrecipitation = biome.hasPrecipitation(),
                topBlockId = topBlockId ?: DEFAULT_CURATED_BLOCKS[existingBiomeId]?.first,
                underBlockId = underBlockId ?: DEFAULT_CURATED_BLOCKS[existingBiomeId]?.second,
                vegetationPreset = vegetationPreset,
                mobSpawns = mobSpawns,
            )
        }

        val curated = CURATED_EXISTING_COLORS[existingBiomeId]
        val curatedBlocks = DEFAULT_CURATED_BLOCKS[existingBiomeId]
        val curatedClimate = DEFAULT_CURATED_CLIMATE[existingBiomeId]
        return BiomeSpiritSpec(
            mode = BiomeSpiritMode.CUSTOM,
            existingBiomeId = null,
            baseBiomeId = existingBiomeId,
            skyColor = curated?.skyRgb ?: DEFAULT_SKY_COLOR,
            fogColor = curated?.fogRgb ?: DEFAULT_FOG_COLOR,
            waterColor = curated?.waterRgb ?: DEFAULT_WATER_COLOR,
            waterFogColor = DEFAULT_WATER_FOG_COLOR,
            grassColor = curated?.grassRgb,
            foliageColor = curated?.foliageRgb,
            temperature = curatedClimate?.first ?: 0.8f,
            downfall = curatedClimate?.second ?: 0.4f,
            hasPrecipitation = curatedClimate?.third ?: true,
            topBlockId = topBlockId ?: curatedBlocks?.first,
            underBlockId = underBlockId ?: curatedBlocks?.second,
            vegetationPreset = vegetationPreset,
            mobSpawns = mobSpawns,
        )
    }

    fun toDynamicBiomeSpec(): DynamicBiomeSpec {
        val normalized = if (mode == BiomeSpiritMode.BLANK) upgradeToCustom(null) else this
        val tempMod = if (normalized.temperature < 0.0f) {
            BiomeTemperatureModifier.FROZEN
        } else {
            BiomeTemperatureModifier.NONE
        }
        return DynamicBiomeSpec(
            namespace = IdeaWork.MOD_ID,
            skyColor = normalized.effectiveSkyColor,
            fogColor = normalized.effectiveFogColor,
            waterColor = normalized.effectiveWaterColor,
            waterFogColor = normalized.effectiveWaterFogColor,
            grassColorOverride = normalized.grassColor?.let { it and 0xFFFFFF },
            foliageColorOverride = normalized.foliageColor?.let { it and 0xFFFFFF },
            grassColorModifier = BiomeGrassColorModifier.NONE,
            temperature = normalized.temperature.coerceIn(-2.0f, 2.0f),
            downfall = normalized.downfall.coerceIn(0.0f, 1.0f),
            hasPrecipitation = normalized.hasPrecipitation,
            temperatureModifier = tempMod,
            baseBiomeId = normalized.baseBiomeId ?: DEFAULT_BASE_BIOME,
            vegetationPreset = normalized.vegetationPreset,
            mobSpawns = normalized.mobSpawns.take(MAX_MOB_SPAWNS).map { it.toDynamicEntry() },
            replaceBaseMobSpawns = false,
            biomeTags = DynamicBiomeSpec.DEFAULT_BIOME_TAGS,
        )
    }

    fun effectiveTopBlockId(): ResourceLocation {
        topBlockId?.let { return it }
        val refBiome = if (mode == BiomeSpiritMode.EXISTING) existingBiomeId else baseBiomeId
        return refBiome?.let { DEFAULT_CURATED_BLOCKS[it]?.first } ?: ResourceLocation("minecraft", "grass_block")
    }

    fun effectiveUnderBlockId(): ResourceLocation {
        underBlockId?.let { return it }
        val refBiome = if (mode == BiomeSpiritMode.EXISTING) existingBiomeId else baseBiomeId
        return refBiome?.let { DEFAULT_CURATED_BLOCKS[it]?.second } ?: ResourceLocation("minecraft", "dirt")
    }

    fun effectiveVegetationPreset(): BiomeVegetationPreset {
        if (vegetationPreset != BiomeVegetationPreset.INHERIT) return vegetationPreset
        val refBiome = if (mode == BiomeSpiritMode.EXISTING) existingBiomeId else baseBiomeId
        return refBiome?.let { DEFAULT_CURATED_VEGETATION[it] } ?: BiomeVegetationPreset.OAK_FOREST
    }

    fun effectiveClimate(): Triple<Float, Float, Boolean> {
        if (mode == BiomeSpiritMode.EXISTING && existingBiomeId != null) {
            DEFAULT_CURATED_CLIMATE[existingBiomeId]?.let { return it }
        }
        return Triple(temperature, downfall, hasPrecipitation)
    }

    fun referenceBiomeId(): ResourceLocation? =
        if (mode == BiomeSpiritMode.EXISTING) existingBiomeId else baseBiomeId

    fun isOceanBiome(): Boolean =
        referenceBiomeId()?.path?.contains("ocean") == true

    fun addOrUpdateMob(entry: BiomeSpiritMobEntry): BiomeSpiritSpec? {
        val existingIdx = mobSpawns.indexOfFirst { it.entityTypeId == entry.entityTypeId }
        val next = mobSpawns.toMutableList()
        if (existingIdx >= 0) {
            next[existingIdx] = entry
        } else {
            if (next.size >= MAX_MOB_SPAWNS) {
                return null
            }
            next.add(entry)
        }
        return copy(mobSpawns = next.toList())
    }

    fun identityKey(): String = if (mode == BiomeSpiritMode.EXISTING) {
        "EXISTING|${existingBiomeId ?: DEFAULT_BASE_BIOME}"
    } else {
        cacheKey()
    }

    fun cacheKey(): String = buildString(128) {
        append(mode.name)
        append('|').append(existingBiomeId ?: "-")
        append('|').append(baseBiomeId ?: "-")
        append('|').append(effectiveSkyColor.toString(16))
        append('|').append(effectiveFogColor.toString(16))
        append('|').append(effectiveWaterColor.toString(16))
        append('|').append(effectiveWaterFogColor.toString(16))
        append('|').append(grassColor?.toString(16) ?: "-")
        append('|').append(foliageColor?.toString(16) ?: "-")
        append('|').append(String.format(Locale.ROOT, "%.2f,%.2f,%s", temperature, downfall, hasPrecipitation))
        append('|').append(topBlockId ?: "-")
        append('|').append(underBlockId ?: "-")
        append('|').append(vegetationPreset.name)
        append('|').append(mobSpawns.joinToString(",") { it.cacheKey() })
    }

    fun toTag(): CompoundTag = CompoundTag().apply {
        putString(KEY_MODE, mode.name.lowercase(Locale.ROOT))
        existingBiomeId?.let { putString(KEY_EXISTING, it.toString()) }
        baseBiomeId?.let { putString(KEY_BASE, it.toString()) }
        putInt(KEY_SKY, effectiveSkyColor)
        putInt(KEY_FOG, effectiveFogColor)
        putInt(KEY_WATER, effectiveWaterColor)
        putInt(KEY_WATER_FOG, effectiveWaterFogColor)
        grassColor?.let { putInt(KEY_GRASS, it and 0xFFFFFF) }
        foliageColor?.let { putInt(KEY_FOLIAGE, it and 0xFFFFFF) }
        putFloat(KEY_TEMP, temperature)
        putFloat(KEY_DOWNFALL, downfall)
        putBoolean(KEY_PRECIP, hasPrecipitation)
        topBlockId?.let { putString(KEY_TOP_BLOCK, it.toString()) }
        underBlockId?.let { putString(KEY_UNDER_BLOCK, it.toString()) }
        putString(KEY_VEG, vegetationPreset.name)
        if (mobSpawns.isNotEmpty()) {
            put(KEY_MOBS, ListTag().apply { mobSpawns.forEach { add(it.toTag()) } })
        }
    }

    companion object {
        const val MAX_MOB_SPAWNS = 4
        const val DEFAULT_SKY_COLOR = 0x78A7FF
        const val DEFAULT_FOG_COLOR = 0xC0D8FF
        const val DEFAULT_WATER_COLOR = 0x3F76E4
        const val DEFAULT_WATER_FOG_COLOR = 0x050533
        const val DEFAULT_GRASS_COLOR = 0x7FB855
        const val DEFAULT_FOLIAGE_COLOR = 0x62A843
        val DEFAULT_BASE_BIOME = ResourceLocation("minecraft", "plains")

        private const val KEY_MODE = "mode"
        private const val KEY_EXISTING = "biomeId"
        private const val KEY_BASE = "baseBiomeId"
        private const val KEY_SKY = "skyColor"
        private const val KEY_FOG = "fogColor"
        private const val KEY_WATER = "waterColor"
        private const val KEY_WATER_FOG = "waterFogColor"
        private const val KEY_GRASS = "grassColor"
        private const val KEY_FOLIAGE = "foliageColor"
        private const val KEY_TEMP = "temperature"
        private const val KEY_DOWNFALL = "downfall"
        private const val KEY_PRECIP = "hasPrecipitation"
        private const val KEY_TOP_BLOCK = "topBlock"
        private const val KEY_UNDER_BLOCK = "underBlock"
        private const val KEY_VEG = "vegetationPreset"
        private const val KEY_MOBS = "mobSpawns"

        private val CURATED_EXISTING_COLORS: Map<ResourceLocation, DisplayColors> = mapOf(
            ResourceLocation("minecraft", "plains") to DisplayColors(
                skyRgb = 0x78A7FF, fogRgb = 0xC0D8FF, waterRgb = 0x3F76E4,
                grassRgb = 0x91BD59, foliageRgb = 0x77AB2F, surfaceRgb = 0x8EB957,
            ),
            ResourceLocation("minecraft", "forest") to DisplayColors(
                skyRgb = 0x79A6FF, fogRgb = 0xC0D8FF, waterRgb = 0x3F76E4,
                grassRgb = 0x79C05A, foliageRgb = 0x59AE30, surfaceRgb = 0x74B854,
            ),
            ResourceLocation("minecraft", "jungle") to DisplayColors(
                skyRgb = 0x77A8FF, fogRgb = 0xC0D8FF, waterRgb = 0x3F76E4,
                grassRgb = 0x59C93C, foliageRgb = 0x30BB0B, surfaceRgb = 0x56C23A,
            ),
            ResourceLocation("minecraft", "desert") to DisplayColors(
                skyRgb = 0x6EB1FF, fogRgb = 0xE6D8B8, waterRgb = 0x3F76E4,
                grassRgb = 0xBFB755, foliageRgb = 0xAEA42A, surfaceRgb = 0xE2D098,
            ),
            ResourceLocation("minecraft", "ocean") to DisplayColors(
                skyRgb = 0x7BA4FF, fogRgb = 0xC0D8FF, waterRgb = 0x3F76E4,
                grassRgb = 0x8EB971, foliageRgb = 0x71A74D, surfaceRgb = 0x3F76E4,
            ),
            ResourceLocation("minecraft", "warm_ocean") to DisplayColors(
                skyRgb = 0x78B4FF, fogRgb = 0xC8ECFF, waterRgb = 0x43D5EE,
                grassRgb = 0x8EB971, foliageRgb = 0x71A74D, surfaceRgb = 0x43D5EE,
            ),
            ResourceLocation("minecraft", "frozen_ocean") to DisplayColors(
                skyRgb = 0x84ADFF, fogRgb = 0xD4E6FF, waterRgb = 0x3938C9,
                grassRgb = 0x80B497, foliageRgb = 0x60A17B, surfaceRgb = 0x9AD0F5,
            ),
            ResourceLocation("minecraft", "cherry_grove") to DisplayColors(
                skyRgb = 0x78A7FF, fogRgb = 0xF3D0E2, waterRgb = 0x5DB7EF,
                grassRgb = 0xB6DB61, foliageRgb = 0xB6DB61, surfaceRgb = 0x7FB855,
            ),
            ResourceLocation("minecraft", "mushroom_fields") to DisplayColors(
                skyRgb = 0x78A7FF, fogRgb = 0xC0D8FF, waterRgb = 0x3F76E4,
                grassRgb = 0x55C93F, foliageRgb = 0x55C93F, surfaceRgb = 0x8B6E8C,
            ),
            ResourceLocation("minecraft", "snowy_slopes") to DisplayColors(
                skyRgb = 0x8BB5FF, fogRgb = 0xDDE8FF, waterRgb = 0x3F76E4,
                grassRgb = 0x80B497, foliageRgb = 0x60A17B, surfaceRgb = 0xEEF4FA,
            ),
            ResourceLocation("minecraft", "badlands") to DisplayColors(
                skyRgb = 0x78A7FF, fogRgb = 0xD8BC98, waterRgb = 0x3F76E4,
                grassRgb = 0x90814D, foliageRgb = 0x9E814D, surfaceRgb = 0xD2693C,
            ),
            ResourceLocation("minecraft", "crimson_forest") to DisplayColors(
                skyRgb = 0x4A0E12, fogRgb = 0x330303, waterRgb = 0x3F76E4,
                grassRgb = 0x902828, foliageRgb = 0x902828, surfaceRgb = 0x942424,
            ),
            ResourceLocation("minecraft", "warped_forest") to DisplayColors(
                skyRgb = 0x1A4858, fogRgb = 0x1A051A, waterRgb = 0x3F76E4,
                grassRgb = 0x168077, foliageRgb = 0x168077, surfaceRgb = 0x167E86,
            ),
            ResourceLocation("minecraft", "lush_caves") to DisplayColors(
                skyRgb = 0x78A7FF, fogRgb = 0xC0D8FF, waterRgb = 0x3F76E4,
                grassRgb = 0x6BBF4E, foliageRgb = 0x6BBF4E, surfaceRgb = 0x6B8F3B,
            ),
            ResourceLocation("minecraft", "deep_dark") to DisplayColors(
                skyRgb = 0x0B1520, fogRgb = 0x121C2A, waterRgb = 0x1E3A56,
                grassRgb = 0x335B66, foliageRgb = 0x2B4A54, surfaceRgb = 0x112B36,
            ),
        )

        private val DEFAULT_CURATED_BLOCKS: Map<ResourceLocation, Pair<ResourceLocation, ResourceLocation>> = mapOf(
            ResourceLocation("minecraft", "plains") to (ResourceLocation("minecraft", "grass_block") to ResourceLocation("minecraft", "dirt")),
            ResourceLocation("minecraft", "forest") to (ResourceLocation("minecraft", "grass_block") to ResourceLocation("minecraft", "dirt")),
            ResourceLocation("minecraft", "jungle") to (ResourceLocation("minecraft", "grass_block") to ResourceLocation("minecraft", "dirt")),
            ResourceLocation("minecraft", "desert") to (ResourceLocation("minecraft", "sand") to ResourceLocation("minecraft", "sandstone")),
            ResourceLocation("minecraft", "ocean") to (ResourceLocation("minecraft", "gravel") to ResourceLocation("minecraft", "sand")),
            ResourceLocation("minecraft", "warm_ocean") to (ResourceLocation("minecraft", "sand") to ResourceLocation("minecraft", "sandstone")),
            ResourceLocation("minecraft", "frozen_ocean") to (ResourceLocation("minecraft", "packed_ice") to ResourceLocation("minecraft", "gravel")),
            ResourceLocation("minecraft", "cherry_grove") to (ResourceLocation("minecraft", "grass_block") to ResourceLocation("minecraft", "dirt")),
            ResourceLocation("minecraft", "mushroom_fields") to (ResourceLocation("minecraft", "mycelium") to ResourceLocation("minecraft", "dirt")),
            ResourceLocation("minecraft", "snowy_slopes") to (ResourceLocation("minecraft", "snow_block") to ResourceLocation("minecraft", "packed_ice")),
            ResourceLocation("minecraft", "badlands") to (ResourceLocation("minecraft", "red_sand") to ResourceLocation("minecraft", "terracotta")),
            ResourceLocation("minecraft", "crimson_forest") to (ResourceLocation("minecraft", "crimson_nylium") to ResourceLocation("minecraft", "netherrack")),
            ResourceLocation("minecraft", "warped_forest") to (ResourceLocation("minecraft", "warped_nylium") to ResourceLocation("minecraft", "netherrack")),
            ResourceLocation("minecraft", "lush_caves") to (ResourceLocation("minecraft", "moss_block") to ResourceLocation("minecraft", "clay")),
            ResourceLocation("minecraft", "deep_dark") to (ResourceLocation("minecraft", "sculk") to ResourceLocation("minecraft", "deepslate")),
        )

        private val DEFAULT_CURATED_CLIMATE: Map<ResourceLocation, Triple<Float, Float, Boolean>> = mapOf(
            ResourceLocation("minecraft", "plains") to Triple(0.8f, 0.4f, true),
            ResourceLocation("minecraft", "forest") to Triple(0.7f, 0.8f, true),
            ResourceLocation("minecraft", "jungle") to Triple(0.95f, 0.9f, true),
            ResourceLocation("minecraft", "desert") to Triple(2.0f, 0.0f, false),
            ResourceLocation("minecraft", "ocean") to Triple(0.5f, 0.5f, true),
            ResourceLocation("minecraft", "warm_ocean") to Triple(0.5f, 0.5f, true),
            ResourceLocation("minecraft", "frozen_ocean") to Triple(0.0f, 0.5f, true),
            ResourceLocation("minecraft", "cherry_grove") to Triple(0.5f, 0.8f, true),
            ResourceLocation("minecraft", "mushroom_fields") to Triple(0.9f, 1.0f, true),
            ResourceLocation("minecraft", "snowy_slopes") to Triple(-0.3f, 0.9f, true),
            ResourceLocation("minecraft", "badlands") to Triple(2.0f, 0.0f, false),
            ResourceLocation("minecraft", "crimson_forest") to Triple(2.0f, 0.0f, false),
            ResourceLocation("minecraft", "warped_forest") to Triple(2.0f, 0.0f, false),
            ResourceLocation("minecraft", "lush_caves") to Triple(0.5f, 0.5f, true),
            ResourceLocation("minecraft", "deep_dark") to Triple(0.8f, 0.4f, true),
        )

        private val DEFAULT_CURATED_VEGETATION: Map<ResourceLocation, BiomeVegetationPreset> = mapOf(
            ResourceLocation("minecraft", "plains") to BiomeVegetationPreset.FLOWER_MEADOW,
            ResourceLocation("minecraft", "forest") to BiomeVegetationPreset.OAK_FOREST,
            ResourceLocation("minecraft", "ocean") to BiomeVegetationPreset.NONE,
            ResourceLocation("minecraft", "warm_ocean") to BiomeVegetationPreset.NONE,
            ResourceLocation("minecraft", "frozen_ocean") to BiomeVegetationPreset.NONE,
            ResourceLocation("minecraft", "cherry_grove") to BiomeVegetationPreset.CHERRY_GROVE,
            ResourceLocation("minecraft", "mushroom_fields") to BiomeVegetationPreset.MUSHROOM_ISLAND,
            ResourceLocation("minecraft", "snowy_slopes") to BiomeVegetationPreset.SPRUCE_TAIGA,
            ResourceLocation("minecraft", "badlands") to BiomeVegetationPreset.DESERT_CACTUS,
            ResourceLocation("minecraft", "crimson_forest") to BiomeVegetationPreset.CRIMSON_FUNGUS,
            ResourceLocation("minecraft", "warped_forest") to BiomeVegetationPreset.WARPED_FUNGUS,
            ResourceLocation("minecraft", "lush_caves") to BiomeVegetationPreset.FLOWER_MEADOW,
            ResourceLocation("minecraft", "deep_dark") to BiomeVegetationPreset.AMETHYST_CRYSTALS,
            ResourceLocation("minecraft", "desert") to BiomeVegetationPreset.DESERT_CACTUS,
            ResourceLocation("minecraft", "jungle") to BiomeVegetationPreset.JUNGLE,
            ResourceLocation("minecraft", "bamboo_jungle") to BiomeVegetationPreset.BAMBOO,
            ResourceLocation("minecraft", "birch_forest") to BiomeVegetationPreset.BIRCH_FOREST,
            ResourceLocation("minecraft", "taiga") to BiomeVegetationPreset.SPRUCE_TAIGA,
            ResourceLocation("minecraft", "swamp") to BiomeVegetationPreset.SWAMP_REEDS,
            ResourceLocation("minecraft", "mangrove_swamp") to BiomeVegetationPreset.SWAMP_REEDS,
            ResourceLocation("minecraft", "flower_forest") to BiomeVegetationPreset.FLOWER_MEADOW,
            ResourceLocation("minecraft", "meadow") to BiomeVegetationPreset.FLOWER_MEADOW,
        )

        fun hasCuratedBiome(biomeId: ResourceLocation): Boolean =
            CURATED_EXISTING_COLORS.containsKey(biomeId)

        fun formatBiomeFallbackName(id: ResourceLocation): String {
            val prettyPath = id.path
                .split('_', '/', '.')
                .filter { it.isNotBlank() }
                .joinToString(" ") { part ->
                    part.replaceFirstChar { ch ->
                        if (ch.isLowerCase()) ch.titlecase(Locale.ROOT) else ch.toString()
                    }
                }
                .ifEmpty { id.path }
            return if (id.namespace == "minecraft") prettyPath else "$prettyPath (${id.namespace})"
        }

        fun curatedSurfaceRgb(biomeId: ResourceLocation): Int? =
            CURATED_EXISTING_COLORS[biomeId]?.surfaceRgb
                ?: resolveBlockSurfaceRgb(DEFAULT_CURATED_BLOCKS[biomeId]?.first)

        fun resolveBlockSurfaceRgb(blockId: ResourceLocation?): Int? {
            if (blockId == null) return null
            val block = runCatching { BuiltInRegistries.BLOCK.getOptional(blockId).orElse(null) }.getOrNull()
                ?: return null
            if (block == Blocks.AIR) return null
            val col = block.defaultMapColor().col
            return if (col != 0) col and 0xFFFFFF else null
        }

        fun fromTag(tag: CompoundTag): BiomeSpiritSpec {
            val modeName = tag.getString(KEY_MODE).uppercase(Locale.ROOT)
            val mode = BiomeSpiritMode.entries.firstOrNull { it.name == modeName } ?: BiomeSpiritMode.BLANK
            val existingBiomeId = if (tag.contains(KEY_EXISTING, Tag.TAG_STRING.toInt())) {
                ResourceLocation.tryParse(tag.getString(KEY_EXISTING))
            } else {
                null
            }
            val baseBiomeId = if (tag.contains(KEY_BASE, Tag.TAG_STRING.toInt())) {
                ResourceLocation.tryParse(tag.getString(KEY_BASE))
            } else {
                null
            }
            val sky = if (tag.contains(KEY_SKY)) tag.getInt(KEY_SKY) and 0xFFFFFF else DEFAULT_SKY_COLOR
            val fog = if (tag.contains(KEY_FOG)) tag.getInt(KEY_FOG) and 0xFFFFFF else DEFAULT_FOG_COLOR
            val water = if (tag.contains(KEY_WATER)) tag.getInt(KEY_WATER) and 0xFFFFFF else DEFAULT_WATER_COLOR
            val waterFog = if (tag.contains(KEY_WATER_FOG)) tag.getInt(KEY_WATER_FOG) and 0xFFFFFF else DEFAULT_WATER_FOG_COLOR
            val grass = if (tag.contains(KEY_GRASS)) tag.getInt(KEY_GRASS) and 0xFFFFFF else null
            val foliage = if (tag.contains(KEY_FOLIAGE)) tag.getInt(KEY_FOLIAGE) and 0xFFFFFF else null
            val temp = if (tag.contains(KEY_TEMP)) tag.getFloat(KEY_TEMP) else 0.8f
            val downfall = if (tag.contains(KEY_DOWNFALL)) tag.getFloat(KEY_DOWNFALL) else 0.4f
            val precip = if (tag.contains(KEY_PRECIP)) tag.getBoolean(KEY_PRECIP) else true
            val topBlock = if (tag.contains(KEY_TOP_BLOCK, Tag.TAG_STRING.toInt())) {
                ResourceLocation.tryParse(tag.getString(KEY_TOP_BLOCK))
            } else {
                null
            }
            val underBlock = if (tag.contains(KEY_UNDER_BLOCK, Tag.TAG_STRING.toInt())) {
                ResourceLocation.tryParse(tag.getString(KEY_UNDER_BLOCK))
            } else {
                null
            }
            val vegName = tag.getString(KEY_VEG)
            val vegPreset = BiomeVegetationPreset.entries.firstOrNull { it.name == vegName }
                ?: BiomeVegetationPreset.INHERIT
            val mobs = if (tag.contains(KEY_MOBS, Tag.TAG_LIST.toInt())) {
                val list = tag.getList(KEY_MOBS, Tag.TAG_COMPOUND.toInt())
                (0 until list.size).mapNotNull { BiomeSpiritMobEntry.fromTag(list.getCompound(it)) }
                    .take(MAX_MOB_SPAWNS)
            } else {
                emptyList()
            }
            return BiomeSpiritSpec(
                mode = mode,
                existingBiomeId = existingBiomeId,
                baseBiomeId = baseBiomeId,
                skyColor = sky,
                fogColor = fog,
                waterColor = water,
                waterFogColor = waterFog,
                grassColor = grass,
                foliageColor = foliage,
                temperature = temp,
                downfall = downfall,
                hasPrecipitation = precip,
                topBlockId = topBlock,
                underBlockId = underBlock,
                vegetationPreset = vegPreset,
                mobSpawns = mobs,
            )
        }
    }
}

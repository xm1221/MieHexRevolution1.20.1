package cn.xm1221.MieHexRevolution.client.ideawork

import cn.xm1221.MieHexRevolution.api.client.BiomeSpiritRenderRegistry
import cn.xm1221.MieHexRevolution.item.BiomeSpiritItem
import cn.xm1221.MieHexRevolution.item.BiomeSpiritMode
import cn.xm1221.MieHexRevolution.item.BiomeSpiritSpec
import cn.xm1221.ideawork.api.biome.BiomeVegetationPreset
import net.minecraft.client.Minecraft
import net.minecraft.core.Holder
import net.minecraft.core.registries.Registries
import net.minecraft.resources.ResourceKey
import net.minecraft.resources.ResourceLocation
import net.minecraft.tags.BiomeTags
import net.minecraft.world.item.ItemStack
import net.minecraft.world.level.biome.Biome

/**
 * Client-only visual & color resolver for [BiomeSpiritItem].
 *
 * Resolves built-in curated biomes, developer-registered [cn.xm1221.MieHexRevolution.api.client.BiomeVisualProfile]s,
 * explicit [BiomeSpiritMode.CUSTOM] overrides, and live client `Biome` registry entries (colors,
 * climate, and tags) so any arbitrary vanilla or modded biome renders seamlessly via the unified
 * custom-biome floating-island pipeline.
 */
object BiomeSpiritClientVisuals {

    data class ResolvedIslandVisuals(
        val colors: BiomeSpiritSpec.DisplayColors,
        val topBlockId: ResourceLocation,
        val underBlockId: ResourceLocation,
        val deepBlockId: ResourceLocation?,
        val vegetationPreset: BiomeVegetationPreset,
        val isOcean: Boolean,
        val isDry: Boolean,
        val temperature: Float,
        val downfall: Float,
        val hasPrecipitation: Boolean,
    )

    fun resolveColors(spec: BiomeSpiritSpec): BiomeSpiritSpec.DisplayColors =
        spec.resolveDisplayColors(::lookupClientBiomeColors)

    fun getItemColor(stack: ItemStack, tintIndex: Int): Int {
        val colors = resolveColors(BiomeSpiritItem.readSpec(stack))
        return when (tintIndex) {
            0 -> colors.skyRgb
            1 -> colors.waterRgb
            2 -> colors.grassRgb
            3 -> colors.surfaceRgb
            else -> 0xFFFFFF
        }
    }

    fun resolveIslandVisuals(spec: BiomeSpiritSpec): ResolvedIslandVisuals {
        val colors = resolveColors(spec)
        val refId = spec.referenceBiomeId()
        val profile = BiomeSpiritRenderRegistry.getProfile(refId)
        val holder = refId?.let(::lookupClientBiomeHolder)
        val isCustom = spec.mode == BiomeSpiritMode.CUSTOM

        // 1. Climate: CUSTOM uses explicit spec values; EXISTING uses curated table or live Biome climate
        val (temp, downfall, hasPrecip) = if (isCustom) {
            Triple(spec.temperature, spec.downfall, spec.hasPrecipitation)
        } else if (refId != null && BiomeSpiritSpec.hasCuratedBiome(refId)) {
            spec.effectiveClimate()
        } else if (holder != null) {
            val biome = holder.value()
            val t = biome.baseTemperature
            val precip = biome.hasPrecipitation()
            val df = if (!precip) 0.0f else if (t < 0.15f) 0.7f else 0.5f
            Triple(t, df, precip)
        } else {
            spec.effectiveClimate()
        }

        // 2. Ocean / Dry classification
        val isOcean = when {
            isCustom && spec.topBlockId != null -> false
            profile != null -> profile.isOcean
            spec.isOceanBiome() -> true
            holder != null -> holder.`is`(BiomeTags.IS_OCEAN) || holder.`is`(BiomeTags.IS_DEEP_OCEAN)
            else -> false
        }

        val isDry = when {
            isOcean -> false
            isCustom -> !hasPrecip && temp >= 1.5f && spec.waterColor == BiomeSpiritSpec.DEFAULT_WATER_COLOR
            profile != null -> profile.isDry
            refId?.path == "desert" || refId?.path == "badlands" -> true
            holder != null -> holder.`is`(BiomeTags.IS_NETHER) || holder.`is`(BiomeTags.IS_END) ||
                (!hasPrecip && temp >= 1.5f)
            else -> false
        }

        // 3. Surface & Subsurface blocks: explicit CUSTOM > registered profile > curated > live Biome tag inference
        val inferredBlocks = if (refId != null && !BiomeSpiritSpec.hasCuratedBiome(refId)) {
            inferBlocksFromBiomeHolder(holder, temp, hasPrecip)
        } else {
            null
        }
        val topBlockId = spec.topBlockId
            ?: profile?.topBlockId
            ?: inferredBlocks?.first
            ?: spec.effectiveTopBlockId()
        val underBlockId = spec.underBlockId
            ?: profile?.underBlockId
            ?: inferredBlocks?.second
            ?: spec.effectiveUnderBlockId()
        val deepBlockId = profile?.deepBlockId

        // 4. Vegetation preset: explicit CUSTOM > registered profile > curated > live Biome tag inference
        val vegetationPreset = when {
            spec.vegetationPreset != BiomeVegetationPreset.INHERIT -> spec.vegetationPreset
            profile?.vegetationPreset != null -> profile.vegetationPreset
            refId != null && BiomeSpiritSpec.hasCuratedBiome(refId) -> spec.effectiveVegetationPreset()
            else -> inferVegetationFromBiomeHolder(holder, temp, hasPrecip, isOcean)
        }

        return ResolvedIslandVisuals(
            colors = colors,
            topBlockId = topBlockId,
            underBlockId = underBlockId,
            deepBlockId = deepBlockId,
            vegetationPreset = vegetationPreset,
            isOcean = isOcean,
            isDry = isDry,
            temperature = temp,
            downfall = downfall,
            hasPrecipitation = hasPrecip,
        )
    }

    private fun lookupClientBiomeHolder(biomeId: ResourceLocation): Holder<Biome>? {
        val level = Minecraft.getInstance().level ?: return null
        val registry = runCatching { level.registryAccess().registryOrThrow(Registries.BIOME) }.getOrNull()
            ?: return null
        return registry.getHolder(ResourceKey.create(Registries.BIOME, biomeId)).orElse(null)
    }

    private fun lookupClientBiomeColors(biomeId: ResourceLocation): BiomeSpiritSpec.DisplayColors? {
        BiomeSpiritRenderRegistry.getProfile(biomeId)?.displayColors?.let { return it }
        val holder = lookupClientBiomeHolder(biomeId) ?: return null
        val biome = holder.value()
        val effects = biome.specialEffects
        val grass = runCatching { biome.getGrassColor(0.0, 0.0) }.getOrElse { BiomeSpiritSpec.DEFAULT_GRASS_COLOR }
        val foliage = runCatching { biome.foliageColor }.getOrElse { BiomeSpiritSpec.DEFAULT_FOLIAGE_COLOR }
        val profileSurface = BiomeSpiritRenderRegistry.getProfile(biomeId)?.topBlockId
            ?.let { BiomeSpiritSpec.resolveBlockSurfaceRgb(it) }
        val inferredSurface = if (profileSurface == null && !BiomeSpiritSpec.hasCuratedBiome(biomeId)) {
            inferBlocksFromBiomeHolder(holder, biome.baseTemperature, biome.hasPrecipitation())?.first
                ?.let { BiomeSpiritSpec.resolveBlockSurfaceRgb(it) }
        } else {
            null
        }
        val surface = profileSurface
            ?: BiomeSpiritSpec.curatedSurfaceRgb(biomeId)
            ?: inferredSurface
            ?: (grass and 0xFFFFFF)
        return BiomeSpiritSpec.DisplayColors(
            skyRgb = effects.skyColor and 0xFFFFFF,
            fogRgb = effects.fogColor and 0xFFFFFF,
            waterRgb = effects.waterColor and 0xFFFFFF,
            grassRgb = grass and 0xFFFFFF,
            foliageRgb = foliage and 0xFFFFFF,
            surfaceRgb = surface and 0xFFFFFF,
        )
    }

    private fun inferBlocksFromBiomeHolder(
        holder: Holder<Biome>?,
        temp: Float,
        hasPrecip: Boolean,
    ): Pair<ResourceLocation, ResourceLocation>? {
        if (holder == null) return null
        return when {
            holder.`is`(BiomeTags.IS_END) ->
                ResourceLocation("minecraft", "end_stone") to ResourceLocation("minecraft", "end_stone")
            holder.`is`(BiomeTags.IS_NETHER) ->
                ResourceLocation("minecraft", "netherrack") to ResourceLocation("minecraft", "blackstone")
            holder.`is`(BiomeTags.IS_BADLANDS) ->
                ResourceLocation("minecraft", "red_sand") to ResourceLocation("minecraft", "terracotta")
            holder.`is`(BiomeTags.IS_BEACH) ->
                ResourceLocation("minecraft", "sand") to ResourceLocation("minecraft", "sandstone")
            holder.`is`(BiomeTags.IS_OCEAN) || holder.`is`(BiomeTags.IS_DEEP_OCEAN) ->
                ResourceLocation("minecraft", "sand") to ResourceLocation("minecraft", "gravel")
            !hasPrecip && temp >= 1.5f ->
                ResourceLocation("minecraft", "sand") to ResourceLocation("minecraft", "sandstone")
            hasPrecip && temp < 0.05f ->
                ResourceLocation("minecraft", "snow_block") to ResourceLocation("minecraft", "packed_ice")
            else ->
                ResourceLocation("minecraft", "grass_block") to ResourceLocation("minecraft", "dirt")
        }
    }

    private fun inferVegetationFromBiomeHolder(
        holder: Holder<Biome>?,
        temp: Float,
        hasPrecip: Boolean,
        isOcean: Boolean,
    ): BiomeVegetationPreset {
        if (isOcean || holder == null) return BiomeVegetationPreset.NONE
        return when {
            holder.`is`(BiomeTags.IS_END) -> BiomeVegetationPreset.NONE
            holder.`is`(BiomeTags.IS_NETHER) -> BiomeVegetationPreset.CRIMSON_FUNGUS
            holder.`is`(BiomeTags.IS_JUNGLE) -> BiomeVegetationPreset.JUNGLE
            holder.`is`(BiomeTags.IS_TAIGA) -> BiomeVegetationPreset.SPRUCE_TAIGA
            holder.`is`(BiomeTags.IS_BADLANDS) -> BiomeVegetationPreset.DESERT_CACTUS
            holder.`is`(BiomeTags.IS_BEACH) -> BiomeVegetationPreset.NONE
            holder.`is`(BiomeTags.IS_FOREST) -> BiomeVegetationPreset.OAK_FOREST
            !hasPrecip && temp >= 1.5f -> BiomeVegetationPreset.DESERT_CACTUS
            hasPrecip && temp < 0.15f -> BiomeVegetationPreset.SPRUCE_TAIGA
            else -> BiomeVegetationPreset.OAK_FOREST
        }
    }
}

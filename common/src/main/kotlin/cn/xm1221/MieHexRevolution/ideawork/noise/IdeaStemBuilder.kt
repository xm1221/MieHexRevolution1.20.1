package cn.xm1221.MieHexRevolution.ideawork.noise

import cn.xm1221.MieHexRevolution.ideawork.IdeaRealmSavedData
import cn.xm1221.MieHexRevolution.ideawork.RealmPalette
import net.minecraft.core.Holder
import net.minecraft.core.HolderSet
import net.minecraft.core.registries.Registries
import net.minecraft.resources.ResourceKey
import net.minecraft.resources.ResourceLocation
import net.minecraft.server.MinecraftServer
import net.minecraft.world.level.biome.Biome
import net.minecraft.world.level.biome.Biomes
import net.minecraft.world.level.biome.MultiNoiseBiomeSource
import net.minecraft.world.level.biome.MultiNoiseBiomeSourceParameterLists
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.dimension.BuiltinDimensionTypes
import net.minecraft.world.level.dimension.DimensionType
import net.minecraft.world.level.dimension.LevelStem
import net.minecraft.world.level.levelgen.DensityFunctions
import net.minecraft.world.level.levelgen.FlatLevelSource
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator
import net.minecraft.world.level.levelgen.NoiseGeneratorSettings
import net.minecraft.world.level.levelgen.NoiseRouter
import net.minecraft.world.level.levelgen.NoiseSettings
import net.minecraft.world.level.levelgen.flat.FlatLayerInfo
import net.minecraft.world.level.levelgen.flat.FlatLevelGeneratorSettings
import net.minecraft.world.level.levelgen.structure.StructureSet
import java.util.Optional

/**
 * Constructs fresh [LevelStem] instances for MieHexRevolution realms (both finite void realms with
 * custom `idea_*` [DimensionType]s and 6-channel [RealmBlueprint]-backed [NoiseBasedChunkGenerator]s).
 */
object IdeaStemBuilder {
    const val PRESET_VOID = 0

    fun buildFiniteVoidStem(
        server: MinecraftServer,
        dimensionTypeId: ResourceLocation,
        biomeKey: ResourceKey<Biome>,
    ): LevelStem {
        val typeHolder = resolveDimensionType(server, dimensionTypeId)
        val biomeHolder = resolveBiome(server, biomeKey)
        val emptyStructures = Optional.of<HolderSet<StructureSet>>(HolderSet.direct(emptyList()))
        val settings = FlatLevelGeneratorSettings(emptyStructures, biomeHolder, emptyList())
            .withBiomeAndLayers(listOf(FlatLayerInfo(1, Blocks.AIR)), emptyStructures, biomeHolder)
        return LevelStem(typeHolder, FlatLevelSource(settings))
    }

    fun buildBlueprintStem(
        server: MinecraftServer,
        palette: RealmPalette,
        blueprint: RealmBlueprint,
    ): LevelStem {
        val heightMap = blueprint.heightMap
        if (blueprint.isVoid || heightMap == null) {
            val voidTypeId = blueprint.skyPreset?.dimensionTypeId ?: RealmPalette.DIM_TYPE_TWILIGHT
            return buildFiniteVoidStem(server, voidTypeId, palette.biomeKey)
        }
        val effectiveDimTypeId = blueprint.skyPreset?.dimensionTypeId ?: RealmPalette.DIM_TYPE_DAY

        val registries = server.registryAccess()
        val overworldSettings = registries
            .registryOrThrow(Registries.NOISE_SETTINGS)
            .getOrThrow(NoiseGeneratorSettings.OVERWORLD)
        val paramLists = registries.registryOrThrow(Registries.MULTI_NOISE_BIOME_SOURCE_PARAMETER_LIST)
        val biomeSource = MultiNoiseBiomeSource.createFromPreset(
            paramLists.getHolderOrThrow(MultiNoiseBiomeSourceParameterLists.OVERWORLD),
        )

        val fallback = overworldSettings.noiseRouter()
        val zero = DensityFunctions.zero()

        val cachedHeight = NoiseMapDensityFunctions.cached2D(heightMap, NoiseChannel.HEIGHT)
        val terrainDensity = NoiseMapDensityFunctions.terrainDensity(cachedHeight)
        val derivedDepth = NoiseMapDensityFunctions.derivedDepth(cachedHeight)

        val temperature = blueprint.channels[NoiseChannel.TEMPERATURE]
            ?.let { NoiseMapDensityFunctions.cached2D(it, NoiseChannel.TEMPERATURE) }
            ?: fallback.temperature()
        val vegetation = blueprint.channels[NoiseChannel.HUMIDITY]
            ?.let { NoiseMapDensityFunctions.cached2D(it, NoiseChannel.HUMIDITY) }
            ?: fallback.vegetation()
        val continents = blueprint.channels[NoiseChannel.CONTINENTS]
            ?.let { NoiseMapDensityFunctions.cached2D(it, NoiseChannel.CONTINENTS) }
            ?: fallback.continents()
        val erosion = blueprint.channels[NoiseChannel.EROSION]
            ?.let { NoiseMapDensityFunctions.cached2D(it, NoiseChannel.EROSION) }
            ?: fallback.erosion()
        val ridges = blueprint.channels[NoiseChannel.WEIRDNESS]
            ?.let { NoiseMapDensityFunctions.cached2D(it, NoiseChannel.WEIRDNESS) }
            ?: fallback.ridges()

        val router = NoiseRouter(
            zero, // barrierNoise
            zero, // fluidLevelFloodednessNoise
            zero, // fluidLevelSpreadNoise
            zero, // lavaNoise
            temperature,
            vegetation,
            continents,
            erosion,
            derivedDepth,
            ridges,
            terrainDensity, // initialDensityWithoutJaggedness
            terrainDensity, // finalDensity
            zero, // veinToggle
            zero, // veinRidged
            zero, // veinGap
        )

        val typeHolder = resolveDimensionType(server, effectiveDimTypeId)
        val isShortHeight = effectiveDimTypeId == RealmPalette.DIM_TYPE_END ||
            effectiveDimTypeId == RealmPalette.DIM_TYPE_NETHER
        val noiseSettings = if (isShortHeight) {
            NoiseSettings.create(0, 256, 1, 2)
        } else {
            overworldSettings.noiseSettings()
        }

        val isDry = blueprint.seaLevel <= -64
        val defaultBlock = overworldSettings.defaultBlock()
        val defaultFluid = if (isDry) Blocks.AIR.defaultBlockState() else overworldSettings.defaultFluid()
        val surfaceRule = overworldSettings.surfaceRule()
        val seaLevel = if (isDry) -64 else blueprint.seaLevel

        val genSettings = NoiseGeneratorSettings(
            noiseSettings,
            defaultBlock,
            defaultFluid,
            router,
            surfaceRule,
            overworldSettings.spawnTarget(),
            seaLevel,
            false,
            false,
            false,
            false,
        )
        return LevelStem(typeHolder, NoiseBasedChunkGenerator(biomeSource, Holder.direct(genSettings)))
    }

    fun resolveForRestart(server: MinecraftServer, dimensionId: ResourceLocation): LevelStem? {
        val meta = IdeaRealmSavedData.get(server).get(dimensionId) ?: return null
        val palette = RealmPalette.fromMeta(meta.primaryRgb, meta.secondaryRgb, meta.seedItemId)
        if (meta.blueprintTag != null) {
            val blueprint = RealmBlueprint.fromTag(meta.blueprintTag) ?: return null
            return buildBlueprintStem(server, palette, blueprint)
        }
        if (meta.infinite) {
            return buildFiniteVoidStem(server, meta.dimensionTypeId, palette.biomeKey)
        }
        // Only override VOID preset (PRESET_VOID == 0) with custom idea_* DimensionType;
        // other IdeaWork presets keep IdeaWork's built-in DimensionStemFactory.
        if (meta.presetIndex == PRESET_VOID) {
            return buildFiniteVoidStem(server, meta.dimensionTypeId, palette.biomeKey)
        }
        return null
    }

    private fun resolveDimensionType(
        server: MinecraftServer,
        dimensionTypeId: ResourceLocation,
    ): Holder<DimensionType> {
        val registry = server.registryAccess().registryOrThrow(Registries.DIMENSION_TYPE)
        val customKey = ResourceKey.create(Registries.DIMENSION_TYPE, dimensionTypeId)
        return registry.getHolder(customKey)
            .map { it as Holder<DimensionType> }
            .orElseGet {
                registry.getHolder(BuiltinDimensionTypes.OVERWORLD)
                    .orElseThrow { IllegalStateException("Builtin DimensionType minecraft:overworld is missing") }
            }
    }

    private fun resolveBiome(
        server: MinecraftServer,
        biomeKey: ResourceKey<Biome>,
    ): Holder<Biome> {
        val biomes = server.registryAccess().registryOrThrow(Registries.BIOME)
        return biomes.getHolder(biomeKey)
            .map { it as Holder<Biome> }
            .orElseGet {
                biomes.getHolder(Biomes.THE_VOID)
                    .orElseThrow { IllegalStateException("Builtin Biome minecraft:the_void is missing") }
            }
    }
}

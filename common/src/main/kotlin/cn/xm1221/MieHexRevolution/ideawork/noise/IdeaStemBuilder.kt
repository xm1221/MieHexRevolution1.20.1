package cn.xm1221.MieHexRevolution.ideawork.noise

import cn.xm1221.MieHexRevolution.ideawork.IdeaRealmSavedData
import cn.xm1221.MieHexRevolution.ideawork.RealmPalette
import cn.xm1221.ideawork.api.dimension.DimensionPreset
import net.minecraft.core.Holder
import net.minecraft.core.HolderSet
import net.minecraft.core.registries.Registries
import net.minecraft.resources.ResourceKey
import net.minecraft.resources.ResourceLocation
import net.minecraft.server.MinecraftServer
import net.minecraft.world.level.biome.Biome
import net.minecraft.world.level.biome.Biomes
import net.minecraft.world.level.biome.FixedBiomeSource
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
import net.minecraft.world.level.levelgen.SurfaceRules
import net.minecraft.world.level.levelgen.flat.FlatLayerInfo
import net.minecraft.world.level.levelgen.flat.FlatLevelGeneratorSettings
import net.minecraft.world.level.levelgen.structure.StructureSet
import java.util.Optional

/**
 * Constructs fresh [LevelStem] instances for MieHexRevolution realms (both finite void realms with
 * custom `idea_*` [DimensionType]s and infinite [NoiseExpr]-backed [NoiseBasedChunkGenerator] realms).
 */
object IdeaStemBuilder {
    const val PRESET_VOID = 0
    const val PRESET_FLAT = 1
    const val PRESET_OVERWORLD = 2
    const val PRESET_NETHER = 3
    const val PRESET_END = 4

    fun presetFromIndex(index: Int): DimensionPreset? = when (index) {
        PRESET_VOID -> DimensionPreset.VOID
        PRESET_FLAT -> DimensionPreset.FLAT
        PRESET_OVERWORLD -> DimensionPreset.OVERWORLD_LIKE
        PRESET_NETHER -> DimensionPreset.NETHER_LIKE
        PRESET_END -> DimensionPreset.END_LIKE
        else -> null
    }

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

    fun buildInfiniteNoiseStem(
        server: MinecraftServer,
        palette: RealmPalette,
        expr: NoiseExpr,
    ): LevelStem {
        val typeHolder = resolveDimensionType(server, palette.dimensionTypeId)
        val biomeHolder = resolveBiome(server, palette.biomeKey)
        val isShortHeight = palette.dimensionTypeId == RealmPalette.DIM_TYPE_END ||
            palette.dimensionTypeId == RealmPalette.DIM_TYPE_NETHER
        val noiseSettings = if (isShortHeight) {
            NoiseSettings.create(0, 256, 1, 2)
        } else {
            NoiseSettings.create(-64, 384, 1, 2)
        }
        val zero = DensityFunctions.zero()
        val router = NoiseRouter(
            zero, // barrierNoise
            zero, // fluidLevelFloodednessNoise
            zero, // fluidLevelSpreadNoise
            zero, // lavaNoise
            zero, // temperature
            zero, // vegetation
            zero, // continents
            zero, // erosion
            zero, // depth
            zero, // ridges
            zero, // initialDensityWithoutJaggedness
            NoiseExprDensityFunction(expr), // finalDensity
            zero, // veinToggle
            zero, // veinRidged
            zero, // veinGap
        )
        val surfaceRule = SurfaceRules.sequence(
            SurfaceRules.ifTrue(SurfaceRules.ON_FLOOR, SurfaceRules.state(palette.surfaceBlock)),
            SurfaceRules.ifTrue(SurfaceRules.UNDER_FLOOR, SurfaceRules.state(palette.subsurfaceBlock)),
        )
        val genSettings = NoiseGeneratorSettings(
            noiseSettings,
            palette.coreBlock,
            palette.fluidBlock,
            router,
            surfaceRule,
            emptyList(),
            palette.seaLevel,
            true,
            false,
            false,
            false,
        )
        return LevelStem(typeHolder, NoiseBasedChunkGenerator(FixedBiomeSource(biomeHolder), Holder.direct(genSettings)))
    }

    fun resolveForRestart(server: MinecraftServer, dimensionId: ResourceLocation): LevelStem? {
        val meta = IdeaRealmSavedData.get(server).get(dimensionId) ?: return null
        val palette = RealmPalette.fromMeta(meta.primaryRgb, meta.secondaryRgb, meta.seedItemId)
        if (meta.infinite && meta.noiseExprTag != null) {
            val expr = NoiseExpr.fromTag(meta.noiseExprTag) ?: return null
            return buildInfiniteNoiseStem(server, palette, expr)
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

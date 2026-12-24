package cn.xm1221.MieHexRevolution.ideawork.noise

import cn.xm1221.MieHexRevolution.ideawork.IdeaRealmSavedData
import cn.xm1221.MieHexRevolution.ideawork.RealmPalette
import cn.xm1221.MieHexRevolution.item.BiomeSpiritMode
import cn.xm1221.MieHexRevolution.item.BiomeSpiritSpec
import cn.xm1221.ideawork.IdeaWork
import com.mojang.datafixers.util.Pair as MojangPair
import net.minecraft.core.Holder
import net.minecraft.core.HolderSet
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.core.registries.Registries
import net.minecraft.resources.ResourceKey
import net.minecraft.resources.ResourceLocation
import net.minecraft.server.MinecraftServer
import net.minecraft.tags.BiomeTags
import net.minecraft.world.level.biome.Biome
import net.minecraft.world.level.biome.BiomeSource
import net.minecraft.world.level.biome.Biomes
import net.minecraft.world.level.biome.Climate
import net.minecraft.world.level.biome.FixedBiomeSource
import net.minecraft.world.level.biome.MultiNoiseBiomeSource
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
        chunkRadius: Int = 0,
    ): LevelStem {
        val resolvedBiomes = resolveBlueprintBiomes(server, blueprint)
        val heightMap = blueprint.heightMap
        if (blueprint.isVoid || heightMap == null) {
            val voidTypeId = blueprint.effectiveDimensionTypeId()
            val voidBiomeKey = resolvedBiomes.firstOrNull()?.biomeKey ?: Biomes.THE_VOID
            return buildFiniteVoidStem(server, voidTypeId, voidBiomeKey)
        }
        val effectiveDimTypeId = blueprint.effectiveDimensionTypeId()

        val registries = server.registryAccess()
        val overworldSettings = registries
            .registryOrThrow(Registries.NOISE_SETTINGS)
            .getOrThrow(NoiseGeneratorSettings.OVERWORLD)
        val voidBiomeHolder = resolveBiome(server, Biomes.THE_VOID)
        val biomeSource: BiomeSource = buildBiomeSource(blueprint, resolvedBiomes, voidBiomeHolder)

        val fallback = overworldSettings.noiseRouter()
        val zero = DensityFunctions.zero()

        val cachedHeight = NoiseMapDensityFunctions.cached2D(heightMap, NoiseChannel.HEIGHT)
        val terrainDensity = NoiseMapDensityFunctions.terrainDensity(cachedHeight)
        val derivedDepth = NoiseMapDensityFunctions.derivedDepth(cachedHeight)

        val useAutoClimate = resolvedBiomes.size > 1
        val scale = blueprint.biomeScale
        val temperature = blueprint.channels[NoiseChannel.TEMPERATURE]
            ?.let { NoiseMapDensityFunctions.cached2D(it, NoiseChannel.TEMPERATURE, blueprint.climateWavelengthScaleFor(it)) }
            ?: if (useAutoClimate) NoiseMapDensityFunctions.defaultClimate2D(NoiseChannel.TEMPERATURE, heightMap.seed, scale)
            else if (resolvedBiomes.isNotEmpty()) zero else fallback.temperature()
        val vegetation = blueprint.channels[NoiseChannel.HUMIDITY]
            ?.let { NoiseMapDensityFunctions.cached2D(it, NoiseChannel.HUMIDITY, blueprint.climateWavelengthScaleFor(it)) }
            ?: if (useAutoClimate) NoiseMapDensityFunctions.defaultClimate2D(NoiseChannel.HUMIDITY, heightMap.seed, scale)
            else if (resolvedBiomes.isNotEmpty()) zero else fallback.vegetation()
        val continents = blueprint.channels[NoiseChannel.CONTINENTS]
            ?.let { NoiseMapDensityFunctions.cached2D(it, NoiseChannel.CONTINENTS, blueprint.climateWavelengthScaleFor(it)) }
            ?: if (useAutoClimate) NoiseMapDensityFunctions.defaultClimate2D(NoiseChannel.CONTINENTS, heightMap.seed, scale)
            else if (resolvedBiomes.isNotEmpty()) zero else fallback.continents()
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
        val surfaceRule = buildCustomSurfaceRule(resolvedBiomes, overworldSettings.surfaceRule())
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
        val noiseLookup = registries.lookupOrThrow(Registries.NOISE)
        val worldSeed = server.overworld().seed
        return LevelStem(
            typeHolder,
            FiniteRealmChunkGenerator(biomeSource, Holder.direct(genSettings), noiseLookup, worldSeed, chunkRadius),
        )
    }

    fun resolveForRestart(server: MinecraftServer, dimensionId: ResourceLocation): LevelStem? {
        val meta = IdeaRealmSavedData.get(server).get(dimensionId) ?: return null
        val palette = RealmPalette.fromMeta(meta.primaryRgb, meta.secondaryRgb, meta.seedItemId)
        if (meta.blueprintTag != null) {
            val blueprint = RealmBlueprint.fromTag(meta.blueprintTag) ?: return null
            val effectiveRadius = if (meta.initialGenesisCompleted) meta.chunkRadius else -1
            return buildBlueprintStem(server, palette, blueprint, effectiveRadius)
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

    private data class ResolvedSealedBiome(
        val entry: SealedBiomeEntry,
        val biomeKey: ResourceKey<Biome>,
        val holder: Holder<Biome>,
    )

    private fun resolveBlueprintBiomes(
        server: MinecraftServer,
        blueprint: RealmBlueprint,
    ): List<ResolvedSealedBiome> {
        if (blueprint.biomes.isEmpty()) return emptyList()
        val biomeRegistry = server.registryAccess().registryOrThrow(Registries.BIOME)
        return blueprint.biomes.map { entry ->
            val spirit = entry.spirit
            val key: ResourceKey<Biome> = if (spirit.mode == BiomeSpiritMode.EXISTING) {
                ResourceKey.create(Registries.BIOME, spirit.existingBiomeId ?: BiomeSpiritSpec.DEFAULT_BASE_BIOME)
            } else {
                val op = IdeaWork.biomeService().registerOrGet(spirit.toDynamicBiomeSpec())
                val record = op.value
                    ?: throw IllegalStateException("Failed to register dynamic biome for blueprint: ${op.message}")
                record.key
            }
            val holder = biomeRegistry.getHolder(key)
                .map { it as Holder<Biome> }
                .orElseGet { resolveBiome(server, Biomes.PLAINS) }
            ResolvedSealedBiome(entry, key, holder)
        }
    }

    private fun buildBiomeSource(
        blueprint: RealmBlueprint,
        resolved: List<ResolvedSealedBiome>,
        voidBiomeHolder: Holder<Biome>,
    ): BiomeSource {
        if (resolved.isEmpty()) {
            return FixedBiomeSource(voidBiomeHolder)
        }
        if (blueprint.isSingleBiome || resolved.size == 1 && resolved[0].entry.climateAnchor == null) {
            return FixedBiomeSource(resolved[0].holder)
        }
        val fullSpan = Climate.Parameter.span(-1.0f, 1.0f)
        val depthSpan = Climate.Parameter.span(0.0f, 1.0f)
        val pairs = resolved.mapIndexed { idx, item ->
            val anchor = item.entry.climateAnchor ?: blueprint.derivedClimateAnchorFor(idx)
            val point = Climate.parameters(
                Climate.Parameter.point(anchor.first.toFloat().coerceIn(-1.0f, 1.0f)),
                Climate.Parameter.point(anchor.second.toFloat().coerceIn(-1.0f, 1.0f)),
                Climate.Parameter.point(anchor.third.toFloat().coerceIn(-1.0f, 1.0f)),
                fullSpan,
                depthSpan,
                fullSpan,
                0.0f,
            )
            MojangPair.of(point, item.holder)
        }
        return MultiNoiseBiomeSource.createFromList(Climate.ParameterList(pairs))
    }

    private val NETHER_BIOME_SURFACES: Map<ResourceLocation, Pair<ResourceLocation, ResourceLocation>> = mapOf(
        ResourceLocation("minecraft", "crimson_forest") to (ResourceLocation("minecraft", "crimson_nylium") to ResourceLocation("minecraft", "netherrack")),
        ResourceLocation("minecraft", "warped_forest") to (ResourceLocation("minecraft", "warped_nylium") to ResourceLocation("minecraft", "netherrack")),
        ResourceLocation("minecraft", "soul_sand_valley") to (ResourceLocation("minecraft", "soul_sand") to ResourceLocation("minecraft", "soul_soil")),
        ResourceLocation("minecraft", "basalt_deltas") to (ResourceLocation("minecraft", "basalt") to ResourceLocation("minecraft", "blackstone")),
    )

    private fun buildCustomSurfaceRule(
        resolved: List<ResolvedSealedBiome>,
        fallbackRule: SurfaceRules.RuleSource,
    ): SurfaceRules.RuleSource {
        val customRules = ArrayList<SurfaceRules.RuleSource>()
        for (item in resolved) {
            val spirit = item.entry.spirit
            val (topBlockId, underBlockId) = if (spirit.mode == BiomeSpiritMode.EXISTING) {
                val id = spirit.existingBiomeId ?: continue
                when {
                    // Only supply non-Overworld fallback rules (Nether / End); Overworld biomes
                    // (including snowy_slopes, badlands, modded Overworld, and cave biomes) stay on
                    // vanilla's Overworld SurfaceRule so cliffs, snowlines, and modded rules remain intact.
                    item.holder.`is`(BiomeTags.IS_NETHER) ->
                        NETHER_BIOME_SURFACES[id] ?: (ResourceLocation("minecraft", "netherrack") to ResourceLocation("minecraft", "netherrack"))
                    item.holder.`is`(BiomeTags.IS_END) ->
                        ResourceLocation("minecraft", "end_stone") to ResourceLocation("minecraft", "end_stone")
                    else -> continue
                }
            } else {
                val t = spirit.topBlockId
                val u = spirit.underBlockId
                if (t == null && u == null) continue
                t to u
            }

            val topState = topBlockId?.let { id ->
                BuiltInRegistries.BLOCK.getOptional(id).orElse(null)?.defaultBlockState()
            }
            val underState = underBlockId?.let { id ->
                BuiltInRegistries.BLOCK.getOptional(id).orElse(null)?.defaultBlockState()
            }

            val layers = ArrayList<SurfaceRules.RuleSource>()
            if (topState != null) {
                val floorRule = SurfaceRules.state(topState)
                val guardedFloor = if (topState.block == Blocks.GRASS_BLOCK) {
                    SurfaceRules.ifTrue(
                        SurfaceRules.waterBlockCheck(-1, 0),
                        floorRule,
                    )
                } else {
                    floorRule
                }
                layers.add(SurfaceRules.ifTrue(SurfaceRules.ON_FLOOR, guardedFloor))
            }
            if (underState != null) {
                if (topState != null && topState.block == Blocks.GRASS_BLOCK) {
                    layers.add(SurfaceRules.ifTrue(SurfaceRules.ON_FLOOR, SurfaceRules.state(underState)))
                }
                layers.add(SurfaceRules.ifTrue(SurfaceRules.UNDER_FLOOR, SurfaceRules.state(underState)))
                layers.add(SurfaceRules.ifTrue(SurfaceRules.DEEP_UNDER_FLOOR, SurfaceRules.state(underState)))
            }
            if (layers.isNotEmpty()) {
                val biomeRule = SurfaceRules.ifTrue(
                    SurfaceRules.abovePreliminarySurface(),
                    SurfaceRules.ifTrue(
                        SurfaceRules.isBiome(item.biomeKey),
                        SurfaceRules.sequence(*layers.toTypedArray()),
                    ),
                )
                customRules.add(biomeRule)
            }
        }
        if (customRules.isEmpty()) {
            return fallbackRule
        }
        return SurfaceRules.sequence(*(customRules + fallbackRule).toTypedArray())
    }
}

package cn.xm1221.MieHexRevolution.ideawork.noise

import com.mojang.serialization.Codec
import net.minecraft.core.Holder
import net.minecraft.core.HolderGetter
import net.minecraft.core.RegistryAccess
import net.minecraft.server.level.WorldGenRegion
import net.minecraft.world.level.LevelHeightAccessor
import net.minecraft.world.level.NoiseColumn
import net.minecraft.world.level.StructureManager
import net.minecraft.world.level.WorldGenLevel
import net.minecraft.world.level.biome.BiomeManager
import net.minecraft.world.level.biome.BiomeSource
import net.minecraft.world.level.chunk.ChunkAccess
import net.minecraft.world.level.chunk.ChunkGenerator
import net.minecraft.world.level.chunk.ChunkGeneratorStructureState
import net.minecraft.world.level.levelgen.GenerationStep
import net.minecraft.world.level.levelgen.Heightmap
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator
import net.minecraft.world.level.levelgen.NoiseGeneratorSettings
import net.minecraft.world.level.levelgen.RandomState
import net.minecraft.world.level.levelgen.blending.Blender
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplateManager
import net.minecraft.world.level.levelgen.synth.NormalNoise
import java.util.concurrent.CompletableFuture
import java.util.concurrent.Executor
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.abs

/**
 * Finite-bounds [ChunkGenerator] wrapping a [NoiseBasedChunkGenerator] delegate via composition
 * (since `NoiseBasedChunkGenerator` is `final` in vanilla/Fabric 1.20.1).
 *
 * Holds its own [RandomState] constructed from [settings] because `ChunkMap` only builds a real
 * noise `RandomState` for direct instances of `NoiseBasedChunkGenerator`.
 */
class FiniteRealmChunkGenerator(
    biomeSource: BiomeSource,
    val settings: Holder<NoiseGeneratorSettings>,
    noiseLookup: HolderGetter<NormalNoise.NoiseParameters>,
    worldSeed: Long,
    initialChunkRadius: Int,
) : ChunkGenerator(biomeSource) {

    val delegate = NoiseBasedChunkGenerator(biomeSource, settings)
    val ownRandomState: RandomState = RandomState.create(settings.value(), noiseLookup, worldSeed)
    val chunkRadius: AtomicInteger = AtomicInteger(initialChunkRadius.coerceAtLeast(-1))

    fun isInBounds(cx: Int, cz: Int): Boolean {
        val r = chunkRadius.get()
        return r >= 0 && abs(cx) <= r && abs(cz) <= r
    }

    override fun codec(): Codec<out ChunkGenerator> = Codec.unit(this)

    override fun createBiomes(
        executor: Executor,
        randomState: RandomState,
        blender: Blender,
        structureManager: StructureManager,
        chunk: ChunkAccess,
    ): CompletableFuture<ChunkAccess> =
        delegate.createBiomes(executor, ownRandomState, blender, structureManager, chunk)

    override fun fillFromNoise(
        executor: Executor,
        blender: Blender,
        randomState: RandomState,
        structureManager: StructureManager,
        chunk: ChunkAccess,
    ): CompletableFuture<ChunkAccess> {
        val pos = chunk.pos
        if (!isInBounds(pos.x, pos.z)) {
            return CompletableFuture.completedFuture(chunk)
        }
        return delegate.fillFromNoise(executor, blender, ownRandomState, structureManager, chunk)
    }

    override fun buildSurface(
        region: WorldGenRegion,
        structureManager: StructureManager,
        randomState: RandomState,
        chunk: ChunkAccess,
    ) {
        val pos = chunk.pos
        if (!isInBounds(pos.x, pos.z)) return
        delegate.buildSurface(region, structureManager, ownRandomState, chunk)
    }

    override fun applyCarvers(
        region: WorldGenRegion,
        seed: Long,
        randomState: RandomState,
        biomeManager: BiomeManager,
        structureManager: StructureManager,
        chunk: ChunkAccess,
        carvingStep: GenerationStep.Carving,
    ) {
        val pos = chunk.pos
        if (!isInBounds(pos.x, pos.z)) return
        delegate.applyCarvers(region, seed, ownRandomState, biomeManager, structureManager, chunk, carvingStep)
    }

    override fun applyBiomeDecoration(
        level: WorldGenLevel,
        chunk: ChunkAccess,
        structureManager: StructureManager,
    ) {
        val pos = chunk.pos
        if (!isInBounds(pos.x, pos.z)) return
        delegate.applyBiomeDecoration(level, chunk, structureManager)
    }

    override fun createStructures(
        registryAccess: RegistryAccess,
        structureState: ChunkGeneratorStructureState,
        structureManager: StructureManager,
        chunk: ChunkAccess,
        templateManager: StructureTemplateManager,
    ) {
        val pos = chunk.pos
        if (!isInBounds(pos.x, pos.z)) return
        delegate.createStructures(registryAccess, structureState, structureManager, chunk, templateManager)
    }

    override fun createReferences(
        level: WorldGenLevel,
        structureManager: StructureManager,
        chunk: ChunkAccess,
    ) {
        val pos = chunk.pos
        if (!isInBounds(pos.x, pos.z)) return
        delegate.createReferences(level, structureManager, chunk)
    }

    override fun spawnOriginalMobs(region: WorldGenRegion) {
        val center = region.center
        if (!isInBounds(center.x, center.z)) return
        delegate.spawnOriginalMobs(region)
    }

    fun fillFromNoiseUnbounded(
        executor: Executor,
        blender: Blender,
        structureManager: StructureManager,
        chunk: ChunkAccess,
    ): CompletableFuture<ChunkAccess> =
        delegate.fillFromNoise(executor, blender, ownRandomState, structureManager, chunk)

    fun buildSurfaceUnbounded(
        region: WorldGenRegion,
        structureManager: StructureManager,
        chunk: ChunkAccess,
    ) {
        delegate.buildSurface(region, structureManager, ownRandomState, chunk)
    }

    fun applyBiomeDecorationUnbounded(
        level: WorldGenLevel,
        chunk: ChunkAccess,
        structureManager: StructureManager,
    ) {
        delegate.applyBiomeDecoration(level, chunk, structureManager)
    }

    override fun getGenDepth(): Int = delegate.genDepth

    override fun getSeaLevel(): Int = delegate.seaLevel

    override fun getMinY(): Int = delegate.minY

    override fun getBaseHeight(
        x: Int,
        z: Int,
        type: Heightmap.Types,
        level: LevelHeightAccessor,
        randomState: RandomState,
    ): Int {
        if (!isInBounds(x shr 4, z shr 4)) return level.minBuildHeight
        return delegate.getBaseHeight(x, z, type, level, ownRandomState)
    }

    override fun getBaseColumn(
        x: Int,
        z: Int,
        level: LevelHeightAccessor,
        randomState: RandomState,
    ): NoiseColumn {
        if (!isInBounds(x shr 4, z shr 4)) {
            return NoiseColumn(level.minBuildHeight, emptyArray())
        }
        return delegate.getBaseColumn(x, z, level, ownRandomState)
    }

    override fun addDebugScreenInfo(
        list: MutableList<String>,
        randomState: RandomState,
        pos: net.minecraft.core.BlockPos,
    ) {
        delegate.addDebugScreenInfo(list, ownRandomState, pos)
    }

    companion object {
        fun chunksForRadius(radius: Int): Int = FiniteChunkMath.chunksForRadius(radius)

        fun deltaChunks(builtRadius: Int, targetRadius: Int): Int =
            FiniteChunkMath.deltaChunks(builtRadius, targetRadius)
    }
}

/** Pure math helpers for finite square chunk rings (safe to call without Minecraft bootstrap). */
object FiniteChunkMath {
    /**
     * Exact X/Z geometric center of every finite square chunk ring `cx, cz in [-r, r]`:
     * chunk `(0, 0)` occupies `[0.0, 16.0)`, so `[-r*16, (r+1)*16)` is always centered at `(8.0, 8.0)`.
     */
    const val WORLD_BORDER_CENTER: Double = 8.0

    fun chunksForRadius(radius: Int): Int {
        val side = 2 * radius.coerceAtLeast(0) + 1
        return side * side
    }

    fun deltaChunks(builtRadius: Int, targetRadius: Int): Int {
        val target = targetRadius.coerceAtLeast(0)
        if (builtRadius < 0) return chunksForRadius(target)
        if (target <= builtRadius) return 0
        return chunksForRadius(target) - chunksForRadius(builtRadius)
    }

    /** Exact block diameter `(2r + 1) * 16` flush with the outer edge of chunk ring `r`. */
    fun worldBorderSize(radius: Int): Double =
        (2 * radius.coerceAtLeast(0) + 1) * 16.0

    fun worldBorderMinCoord(radius: Int): Double =
        -radius.coerceAtLeast(0) * 16.0

    fun worldBorderMaxCoord(radius: Int): Double =
        (radius.coerceAtLeast(0) + 1) * 16.0

    /** Duration in milliseconds for the smooth green WorldBorder expansion sweep across rings. */
    fun worldBorderLerpDurationMs(oldRadius: Int, newRadius: Int): Long {
        val rings = (newRadius.coerceAtLeast(0) - oldRadius.coerceAtLeast(0)).coerceAtLeast(1)
        return (rings * 1800L).coerceIn(1500L, 6000L)
    }
}

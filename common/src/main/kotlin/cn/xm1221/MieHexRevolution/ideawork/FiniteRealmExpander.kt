package cn.xm1221.MieHexRevolution.ideawork

import cn.xm1221.MieHexRevolution.Miehex_revolution
import cn.xm1221.MieHexRevolution.ideawork.noise.FiniteRealmChunkGenerator
import cn.xm1221.MieHexRevolution.ideawork.noise.NoiseChannel
import cn.xm1221.MieHexRevolution.ideawork.noise.RealmBlueprint
import cn.xm1221.ideawork.IdeaWork
import cn.xm1221.ideawork.api.vfx.BuiltinVfxPresets
import cn.xm1221.ideawork.api.vfx.VfxCue
import net.minecraft.core.BlockPos
import net.minecraft.core.SectionPos
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.core.registries.Registries
import net.minecraft.network.protocol.game.ClientboundLevelChunkWithLightPacket
import net.minecraft.resources.ResourceKey
import net.minecraft.resources.ResourceLocation
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.WorldGenRegion
import net.minecraft.world.level.ChunkPos
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.chunk.ChunkAccess
import net.minecraft.world.level.chunk.ChunkStatus
import net.minecraft.world.level.chunk.LevelChunk
import net.minecraft.world.level.chunk.ProtoChunk
import net.minecraft.world.level.chunk.UpgradeData
import net.minecraft.world.level.levelgen.Heightmap
import net.minecraft.world.level.levelgen.blending.Blender
import net.minecraft.world.phys.Vec3
import java.util.ArrayDeque
import java.util.EnumSet
import java.util.concurrent.CompletableFuture
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Progressively populates newly unlocked outer ring chunks (`1 -> 9 -> 25 -> 49 ...`)
 * using the full [FiniteRealmChunkGenerator] pipeline without ever blocking the server thread,
 * while strictly preserving all previously built inner chunks (`r <= safeOldRadius`) and any
 * existing non-air blocks.
 */
object FiniteRealmExpander {
    private data class PendingChunk(
        val dimId: ResourceLocation,
        val cx: Int,
        val cz: Int,
        val minOuterRing: Int,
        val blueprint: RealmBlueprint,
        val primaryRgb: Int,
    )

    private data class InFlightTerrain(
        val task: PendingChunk,
        val proto: ProtoChunk,
        val future: CompletableFuture<ChunkAccess>,
        val startedTick: Int,
    )

    private val terrainQueue = ArrayDeque<PendingChunk>()
    private val decorateQueue = ArrayDeque<PendingChunk>()

    @Volatile
    private var inFlight: InFlightTerrain? = null

    fun clear() {
        inFlight?.future?.cancel(false)
        inFlight = null
        terrainQueue.clear()
        decorateQueue.clear()
    }

    fun pendingCounts(): Pair<Int, Int> =
        (terrainQueue.size + if (inFlight != null) 1 else 0) to decorateQueue.size

    fun expandRealm(
        server: MinecraftServer,
        dimId: ResourceLocation,
        oldRadius: Int,
        newRadius: Int,
        blueprint: RealmBlueprint,
        primaryRgb: Int,
    ) {
        val saved = IdeaRealmSavedData.get(server)
        val existingMeta = saved.get(dimId)
        val safeOldRadius = max(oldRadius, existingMeta?.chunkRadius ?: oldRadius)
        if (newRadius <= safeOldRadius) return

        existingMeta?.let { meta ->
            saved.put(meta.copy(chunkRadius = newRadius))
        }

        val key = ResourceKey.create(Registries.DIMENSION, dimId)
        val level = server.getLevel(key)
        val gen = level?.chunkSource?.generator
        if (gen is FiniteRealmChunkGenerator) {
            gen.chunkRadius.set(newRadius)
        }

        if (blueprint.isVoid) return

        val startRing = (safeOldRadius + 1).coerceAtLeast(0)
        for (r in startRing..newRadius) {
            for (cx in -r..r) {
                for (cz in -r..r) {
                    if (max(abs(cx), abs(cz)) != r) continue
                    val entry = PendingChunk(dimId, cx, cz, startRing, blueprint, primaryRgb)
                    terrainQueue.addLast(entry)
                }
            }
        }
    }

    fun tick(server: MinecraftServer) {
        runCatching {
            tickInternal(server)
        }.onFailure { err ->
            Miehex_revolution.LOGGER.error("FiniteRealmExpander tick failed", err)
            inFlight = null
        }
    }

    private fun tickInternal(server: MinecraftServer) {
        // Phase A: poll any non-blocking in-flight terrain generation future
        val current = inFlight
        if (current != null) {
            val key = ResourceKey.create(Registries.DIMENSION, current.task.dimId)
            val level = server.getLevel(key)
            if (level == null) {
                current.future.cancel(false)
                inFlight = null
                return
            }

            if (current.future.isCompletedExceptionally || current.future.isCancelled) {
                Miehex_revolution.LOGGER.warn(
                    "FiniteRealmExpander async terrain failed for {} ({}, {}); using fallback",
                    current.task.dimId,
                    current.task.cx,
                    current.task.cz,
                )
                inFlight = null
                val realChunk = runCatching { level.getChunk(current.task.cx, current.task.cz) }.getOrNull()
                if (realChunk != null && isChunkEmptyAir(realChunk)) {
                    populateFallbackTerrain(level, realChunk, current.task)
                    decorateQueue.addLast(current.task)
                }
                return
            }

            if (!current.future.isDone) {
                if (server.tickCount - current.startedTick > 200) {
                    Miehex_revolution.LOGGER.warn(
                        "FiniteRealmExpander terrain timed out for {} ({}, {}); cancelling",
                        current.task.dimId,
                        current.task.cx,
                        current.task.cz,
                    )
                    current.future.cancel(false)
                    inFlight = null
                }
                return
            }

            inFlight = null
            finishTerrainOnMainThread(level, current.task, current.proto)
            decorateQueue.addLast(current.task)
            return
        }

        // Phase B: start next outer-ring chunk terrain pass without blocking
        while (terrainQueue.isNotEmpty()) {
            val task = terrainQueue.pollFirst() ?: break
            if (max(abs(task.cx), abs(task.cz)) < task.minOuterRing) continue
            val key = ResourceKey.create(Registries.DIMENSION, task.dimId)
            val level = server.getLevel(key) ?: continue
            val realChunk = runCatching { level.getChunk(task.cx, task.cz) }.getOrNull() ?: continue

            // If this outer chunk was never loaded before expansion, FiniteRealmChunkGenerator already
            // generated and decorated it cleanly after chunkRadius was raised.
            if (!isChunkEmptyAir(realChunk)) {
                continue
            }

            val gen = level.chunkSource.generator as? FiniteRealmChunkGenerator
            if (gen != null) {
                val biomeReg = level.registryAccess().registryOrThrow(Registries.BIOME)
                val proto = ProtoChunk(ChunkPos(task.cx, task.cz), UpgradeData.EMPTY, level, biomeReg, null)
                proto.setStatus(ChunkStatus.EMPTY)
                val future = gen.createBiomes(Runnable::run, gen.ownRandomState, Blender.empty(), level.structureManager(), proto)
                    .thenCompose {
                        proto.setStatus(ChunkStatus.BIOMES)
                        gen.fillFromNoise(Runnable::run, Blender.empty(), gen.ownRandomState, level.structureManager(), proto)
                    }
                inFlight = InFlightTerrain(task, proto, future, server.tickCount)
                return
            } else {
                populateFallbackTerrain(level, realChunk, task)
                decorateQueue.addLast(task)
                return
            }
        }

        // Phase C: decorate, relight, and broadcast one finished chunk per tick
        if (decorateQueue.isNotEmpty()) {
            val task = decorateQueue.pollFirst() ?: return
            val key = ResourceKey.create(Registries.DIMENSION, task.dimId)
            val level = server.getLevel(key) ?: return
            decorateAndSyncChunk(server, level, task)
        }
    }

    private fun isChunkEmptyAir(chunk: LevelChunk): Boolean =
        chunk.sections.all { it.hasOnlyAir() }

    private fun finishTerrainOnMainThread(
        level: ServerLevel,
        task: PendingChunk,
        proto: ProtoChunk,
    ) {
        if (max(abs(task.cx), abs(task.cz)) < task.minOuterRing) return
        val realChunk = runCatching { level.getChunk(task.cx, task.cz) }.getOrNull() ?: return
        val gen = level.chunkSource.generator as? FiniteRealmChunkGenerator ?: return

        proto.setStatus(ChunkStatus.NOISE)
        val chunks3x3 = buildSafeChunkWindow(level, task.cx, task.cz, centerOverride = proto)
        val surfaceRegion = WorldGenRegion(level, chunks3x3, ChunkStatus.SURFACE, 0)
        gen.buildSurface(surfaceRegion, level.structureManager(), gen.ownRandomState, proto)

        copyNonAirIntoAir(proto, realChunk, level.minBuildHeight, level.maxBuildHeight - 1)
        runCatching {
            realChunk.fillBiomesFromNoise(gen.biomeSource, gen.ownRandomState.sampler())
        }
        Heightmap.primeHeightmaps(realChunk, ALL_HEIGHTMAPS)
        realChunk.isUnsaved = true
    }

    private fun decorateAndSyncChunk(
        @Suppress("UNUSED_PARAMETER") server: MinecraftServer,
        level: ServerLevel,
        task: PendingChunk,
    ) {
        if (max(abs(task.cx), abs(task.cz)) < task.minOuterRing) return
        val realChunk = runCatching { level.getChunk(task.cx, task.cz) }.getOrNull() ?: return
        val gen = level.chunkSource.generator as? FiniteRealmChunkGenerator

        if (gen != null) {
            val chunks3x3 = buildSafeChunkWindow(level, task.cx, task.cz, centerOverride = realChunk)
            val featureRegion = WorldGenRegion(level, chunks3x3, ChunkStatus.FEATURES, 0)
            runCatching {
                gen.applyBiomeDecoration(featureRegion, realChunk, level.structureManager())
            }
            Heightmap.primeHeightmaps(realChunk, ALL_HEIGHTMAPS)
        }

        realChunk.isUnsaved = true

        val chunkPos = ChunkPos(task.cx, task.cz)
        val lightEngine = level.chunkSource.lightEngine
        for (sectionIdx in 0 until realChunk.sectionsCount) {
            val secY = realChunk.getSectionYFromSectionIndex(sectionIdx)
            val empty = realChunk.getSection(sectionIdx).hasOnlyAir()
            lightEngine.updateSectionStatus(SectionPos.of(chunkPos, secY), empty)
        }
        lightEngine.setLightEnabled(chunkPos, true)
        realChunk.initializeLightSources()
        lightEngine.propagateLightSources(chunkPos)

        val startX = task.cx shl 4
        val startZ = task.cz shl 4
        val mutPos = BlockPos.MutableBlockPos()
        for (lx in 0 until 16) {
            for (lz in 0 until 16) {
                val topY = realChunk.getHeight(Heightmap.Types.WORLD_SURFACE, lx, lz)
                    .coerceIn(level.minBuildHeight, level.maxBuildHeight - 2)
                mutPos.set(startX + lx, topY, startZ + lz)
                lightEngine.checkBlock(mutPos)
                mutPos.set(startX + lx, topY + 1, startZ + lz)
                lightEngine.checkBlock(mutPos)
            }
        }
        lightEngine.tryScheduleUpdate()

        val packet = ClientboundLevelChunkWithLightPacket(realChunk, lightEngine, null, null)
        for (player in level.chunkSource.chunkMap.getPlayers(chunkPos, false)) {
            player.connection.send(packet)
        }

        val surfaceY = realChunk.getHeight(Heightmap.Types.MOTION_BLOCKING, 8, 8)
            .coerceAtLeast(level.minBuildHeight + 8)
        runCatching {
            IdeaWork.vfxService().play(
                VfxCue.builder(
                    BuiltinVfxPresets.TERRA_PULSE,
                    task.dimId,
                    Vec3(startX + 8.0, surfaceY + 0.5, startZ + 8.0),
                )
                    .radius(8.5f)
                    .durationTicks(32)
                    .colorRgb(task.primaryRgb)
                    .build(),
            )
        }
    }

    private fun buildSafeChunkWindow(
        level: ServerLevel,
        cx: Int,
        cz: Int,
        centerOverride: ChunkAccess,
    ): List<ChunkAccess> {
        val biomeReg = level.registryAccess().registryOrThrow(Registries.BIOME)
        val chunkSource = level.chunkSource
        val list = ArrayList<ChunkAccess>(9)
        // WorldGenRegion expects row-major ordering: dz in -1..1, dx in -1..1
        for (dz in -1..1) {
            for (dx in -1..1) {
                if (dx == 0 && dz == 0) {
                    list.add(centerOverride)
                } else {
                    val nx = cx + dx
                    val nz = cz + dz
                    val loaded = chunkSource.getChunkNow(nx, nz)
                    if (loaded != null) {
                        list.add(loaded)
                    } else {
                        val dummy = ProtoChunk(ChunkPos(nx, nz), UpgradeData.EMPTY, level, biomeReg, null)
                        dummy.setStatus(ChunkStatus.NOISE)
                        list.add(dummy)
                    }
                }
            }
        }
        return list
    }

    private fun copyNonAirIntoAir(
        source: ProtoChunk,
        target: LevelChunk,
        minY: Int,
        maxY: Int,
    ) {
        val startX = target.pos.minBlockX
        val startZ = target.pos.minBlockZ
        val mutPos = BlockPos.MutableBlockPos()
        for (lx in 0 until 16) {
            val wx = startX + lx
            for (lz in 0 until 16) {
                val wz = startZ + lz
                for (y in minY..maxY) {
                    mutPos.set(wx, y, wz)
                    val genState = source.getBlockState(mutPos)
                    if (genState.isAir) continue
                    if (!target.getBlockState(mutPos).isAir) continue
                    target.setBlockState(mutPos, genState, false)
                }
            }
        }
    }

    private fun populateFallbackTerrain(
        level: ServerLevel,
        chunk: LevelChunk,
        task: PendingChunk,
    ) {
        val bp = task.blueprint
        val heightMap = bp.heightMap ?: return
        val minY = level.minBuildHeight
        val maxY = level.maxBuildHeight - 1
        val seaLevel = bp.seaLevel
        val isDry = seaLevel <= -64

        val tempMap = bp.channels[NoiseChannel.TEMPERATURE]
        val humidMap = bp.channels[NoiseChannel.HUMIDITY]
        val contMap = bp.channels[NoiseChannel.CONTINENTS]

        val stoneState = Blocks.STONE.defaultBlockState()
        val bedrockState = Blocks.BEDROCK.defaultBlockState()
        val waterState = Blocks.WATER.defaultBlockState()

        val biomeBlocks = bp.biomes.map { entry ->
            val top = BuiltInRegistries.BLOCK.getOptional(entry.spirit.effectiveTopBlockId())
                .orElse(Blocks.GRASS_BLOCK).defaultBlockState()
            val under = BuiltInRegistries.BLOCK.getOptional(entry.spirit.effectiveUnderBlockId())
                .orElse(Blocks.DIRT).defaultBlockState()
            top to under
        }
        val fallbackTop = Blocks.GRASS_BLOCK.defaultBlockState()
        val fallbackUnder = Blocks.DIRT.defaultBlockState()

        val startX = task.cx shl 4
        val startZ = task.cz shl 4
        val mutPos = BlockPos.MutableBlockPos()

        for (lx in 0 until 16) {
            val wx = startX + lx
            for (lz in 0 until 16) {
                val wz = startZ + lz
                val topY = heightMap.sample(wx.toDouble(), wz.toDouble(), minY + 1.0, maxY - 1.0)
                    .roundToInt()
                    .coerceIn(minY + 1, maxY - 1)

                val t = tempMap?.sampleForChannel(wx.toDouble(), wz.toDouble(), NoiseChannel.TEMPERATURE) ?: 0.0
                val m = humidMap?.sampleForChannel(wx.toDouble(), wz.toDouble(), NoiseChannel.HUMIDITY) ?: 0.0
                val c = contMap?.sampleForChannel(wx.toDouble(), wz.toDouble(), NoiseChannel.CONTINENTS) ?: 0.0
                val biomeIdx = bp.pickBiomeIndex(t, m, c)
                val (topState, underState) = if (biomeIdx in biomeBlocks.indices) {
                    biomeBlocks[biomeIdx]
                } else {
                    fallbackTop to fallbackUnder
                }

                val effectiveTop: BlockState = if (!isDry && topY < seaLevel && topState.block == Blocks.GRASS_BLOCK) {
                    underState
                } else {
                    topState
                }

                for (y in minY..topY) {
                    mutPos.set(wx, y, wz)
                    if (!chunk.getBlockState(mutPos).isAir) continue
                    val targetState = when {
                        y == minY -> bedrockState
                        y == topY -> effectiveTop
                        y >= topY - 3 -> underState
                        else -> stoneState
                    }
                    chunk.setBlockState(mutPos, targetState, false)
                }

                if (!isDry && topY < seaLevel) {
                    for (y in (topY + 1)..seaLevel) {
                        mutPos.set(wx, y, wz)
                        if (!chunk.getBlockState(mutPos).isAir) continue
                        chunk.setBlockState(mutPos, waterState, false)
                    }
                }
            }
        }
        Heightmap.primeHeightmaps(chunk, ALL_HEIGHTMAPS)
        chunk.isUnsaved = true
    }

    private val ALL_HEIGHTMAPS: Set<Heightmap.Types> = EnumSet.of(
        Heightmap.Types.WORLD_SURFACE,
        Heightmap.Types.OCEAN_FLOOR,
        Heightmap.Types.MOTION_BLOCKING,
        Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,
    )
}

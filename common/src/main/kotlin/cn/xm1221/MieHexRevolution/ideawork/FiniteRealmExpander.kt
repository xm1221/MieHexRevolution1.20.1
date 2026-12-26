package cn.xm1221.MieHexRevolution.ideawork

import cn.xm1221.MieHexRevolution.Miehex_revolution
import cn.xm1221.MieHexRevolution.block.keystone.RealmKeystoneBlock
import cn.xm1221.MieHexRevolution.compat.cinematics.KaitianCinematicCompat
import cn.xm1221.MieHexRevolution.ideawork.noise.FiniteRealmChunkGenerator
import cn.xm1221.MieHexRevolution.ideawork.noise.NoiseChannel
import cn.xm1221.MieHexRevolution.ideawork.noise.RealmBlueprint
import cn.xm1221.ideawork.IdeaWork
import cn.xm1221.ideawork.api.vfx.BuiltinVfxPresets
import cn.xm1221.ideawork.api.vfx.GenesisTimeline
import cn.xm1221.ideawork.api.vfx.VfxCue
import net.minecraft.Util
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
import net.minecraft.sounds.SoundEvents
import net.minecraft.sounds.SoundSource
import net.minecraft.world.level.ChunkPos
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.chunk.ChunkAccess
import net.minecraft.world.level.chunk.ChunkStatus
import net.minecraft.world.level.chunk.ImposterProtoChunk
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
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Time-sliced, visually staged chunk materializer powering BOTH:
 * 1. **First-Entry Progressive Genesis Showcase** (`startFirstEntryGenesis`): choreographed via
 *    IdeaWork's [GenesisTimeline] so the caster arrives on a floating dais in serene void and
 *    literally watches bedrock, stone, strata, oceans, and trees materialize radially outward
 *    beneath their feet and across surrounding rings in real time!
 * 2. **Outer Ring Expansion** (`expandRealm`): progressively populates newly unlocked outer rings
 *    (`1 -> 9 -> 25 -> 49 ...`) while strictly preserving all previously built inner chunks.
 */
object FiniteRealmExpander {
    private data class PendingChunk(
        val dimId: ResourceLocation,
        val cx: Int,
        val cz: Int,
        val minOuterRing: Int,
        val blueprint: RealmBlueprint,
        val primaryRgb: Int,
        val secondaryRgb: Int,
        val isFirstEntry: Boolean,
        val isFinalFirstEntryChunk: Boolean,
        val finalTargetRadius: Int,
        val useRadialColumnWave: Boolean,
    )

    private data class InFlightTerrain(
        val task: PendingChunk,
        val proto: ProtoChunk,
        val future: CompletableFuture<ChunkAccess>,
        val startedTick: Int,
    )

    /**
     * Streams a finished [ProtoChunk]'s columns radially outward from `(0, 0)` over several ticks
     * with an adaptive MSPT-aware tick budget so the player sees the land rise and bloom in real time.
     */
    private class ActiveColumnWave(
        val task: PendingChunk,
        val proto: ProtoChunk,
        val orderedColumns: IntArray, // packed (lx shl 4) or lz sorted by radial distance from (0, 0)
        val columnsPerTick: Int,
    ) {
        var cursor: Int = 0
        var tickAge: Int = 0
    }

    private val terrainQueue = ArrayDeque<PendingChunk>()
    private val decorateQueue = ArrayDeque<PendingChunk>()

    @Volatile
    private var inFlight: InFlightTerrain? = null

    @Volatile
    private var activeWave: ActiveColumnWave? = null

    fun clear() {
        inFlight?.future?.cancel(false)
        inFlight = null
        activeWave = null
        terrainQueue.clear()
        decorateQueue.clear()
    }

    fun pendingCounts(): Pair<Int, Int> {
        val tCount = terrainQueue.size + (if (inFlight != null) 1 else 0) + (if (activeWave != null) 1 else 0)
        return tCount to decorateQueue.size
    }

    /**
     * Launches the ceremonial first-entry "开天辟地" progressive genesis sequence using IdeaWork's
     * [GenesisTimeline] + time-sliced radial column & chunk wave materialization.
     */
    fun startFirstEntryGenesis(
        server: MinecraftServer,
        dimId: ResourceLocation,
        targetRadius: Int,
        blueprint: RealmBlueprint,
        primaryRgb: Int,
        secondaryRgb: Int,
        landingPos: BlockPos,
        worldSeed: Long,
    ) {
        val safeTarget = targetRadius.coerceIn(0, 8)
        val timeline = GenesisTimeline.builder(dimId, landingPos, worldSeed)
            .addVfxAt(
                startTick = 2,
                presetId = BuiltinVfxPresets.GENESIS_RIFT,
                radius = 7.0f,
                durationTicks = 65,
                colorRgb = primaryRgb,
            )
            .addVfxAt(
                startTick = 12,
                presetId = BuiltinVfxPresets.GENESIS_BLOOM,
                radius = 12.0f,
                durationTicks = 60,
                colorRgb = secondaryRgb,
            )
            .addCallbackAt(8) { srv ->
                val lvl = srv.getLevel(ResourceKey.create(Registries.DIMENSION, dimId)) ?: return@addCallbackAt
                lvl.playSound(null, landingPos, SoundEvents.BEACON_ACTIVATE, SoundSource.AMBIENT, 1.0f, 0.9f)
                if (!blueprint.isVoid && blueprint.heightMap != null) {
                    enqueueFirstEntryRings(dimId, safeTarget, blueprint, primaryRgb, secondaryRgb)
                }
            }
            .build()

        runCatching {
            IdeaWork.timelineService().launch(timeline)
        }.onFailure { err ->
            Miehex_revolution.LOGGER.warn("GenesisTimeline launch fallback for {}: {}", dimId, err.message)
            if (!blueprint.isVoid && blueprint.heightMap != null) {
                enqueueFirstEntryRings(dimId, safeTarget, blueprint, primaryRgb, secondaryRgb)
            }
        }
    }

    private fun enqueueFirstEntryRings(
        dimId: ResourceLocation,
        targetRadius: Int,
        blueprint: RealmBlueprint,
        primaryRgb: Int,
        secondaryRgb: Int,
    ) {
        val orderedCoords = ArrayList<Pair<Int, Int>>()
        for (r in 0..targetRadius) {
            val ringCoords = ArrayList<Pair<Int, Int>>()
            for (cx in -r..r) {
                for (cz in -r..r) {
                    if (max(abs(cx), abs(cz)) != r) continue
                    ringCoords.add(cx to cz)
                }
            }
            // Sort each ring in circular angle order so land unfolds gracefully around the player
            ringCoords.sortBy { (cx, cz) -> kotlin.math.atan2(cz.toDouble(), cx.toDouble()) }
            orderedCoords.addAll(ringCoords)
        }

        val lastIdx = orderedCoords.lastIndex
        orderedCoords.forEachIndexed { idx, (cx, cz) ->
            val ring = max(abs(cx), abs(cz))
            terrainQueue.addLast(
                PendingChunk(
                    dimId = dimId,
                    cx = cx,
                    cz = cz,
                    minOuterRing = 0,
                    blueprint = blueprint,
                    primaryRgb = primaryRgb,
                    secondaryRgb = secondaryRgb,
                    isFirstEntry = true,
                    isFinalFirstEntryChunk = (idx == lastIdx),
                    finalTargetRadius = targetRadius,
                    // Use live radial column-by-column rising wave for inner rings (r <= 1) right around the player!
                    useRadialColumnWave = ring <= 1,
                ),
            )
        }
    }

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
        if (level != null) {
            IdeaRealmRuntime.expandRealmWorldBorder(level, safeOldRadius, newRadius)
            KaitianCinematicCompat.playInteriorExpand(level, safeOldRadius, newRadius, primaryRgb)
        }

        if (blueprint.isVoid) return

        val startRing = (safeOldRadius + 1).coerceAtLeast(0)
        for (r in startRing..newRadius) {
            for (cx in -r..r) {
                for (cz in -r..r) {
                    if (max(abs(cx), abs(cz)) != r) continue
                    terrainQueue.addLast(
                        PendingChunk(
                            dimId = dimId,
                            cx = cx,
                            cz = cz,
                            minOuterRing = startRing,
                            blueprint = blueprint,
                            primaryRgb = primaryRgb,
                            secondaryRgb = primaryRgb,
                            isFirstEntry = false,
                            isFinalFirstEntryChunk = false,
                            finalTargetRadius = newRadius,
                            useRadialColumnWave = false,
                        ),
                    )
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
            activeWave = null
        }
    }

    private fun tickInternal(server: MinecraftServer) {
        // Phase 0: Step any active radial column-wave materialization (adaptive time budget!)
        val wave = activeWave
        if (wave != null) {
            val level = server.getLevel(ResourceKey.create(Registries.DIMENSION, wave.task.dimId))
            if (level == null) {
                activeWave = null
            } else {
                val finished = stepColumnWave(server, level, wave)
                if (finished) {
                    activeWave = null
                    decorateQueue.addLast(wave.task)
                }
                return
            }
        }

        // Phase A: Poll any non-blocking in-flight terrain generation future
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
                val cause = runCatching {
                    current.future.join()
                    null
                }.exceptionOrNull()
                Miehex_revolution.LOGGER.warn(
                    "FiniteRealmExpander async terrain failed for {} ({}, {}): {}; using fallback",
                    current.task.dimId,
                    current.task.cx,
                    current.task.cz,
                    cause?.message ?: "cancelled",
                )
                inFlight = null
                val realChunk = runCatching { level.getChunk(current.task.cx, current.task.cz) }.getOrNull()
                if (realChunk != null && (current.task.isFirstEntry || isChunkUnpopulated(realChunk))) {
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
                } else {
                    // Overlap 1 pending chunk decoration while async terrain noise runs in background
                    stepDecorateQueueIfAny(server)
                }
                return
            }

            inFlight = null
            val readyProto = buildSurfaceOnMainThread(level, current.task, current.proto)
            if (readyProto != null && current.task.useRadialColumnWave) {
                // Begin smooth radial column-by-column materialization wave!
                activeWave = createColumnWave(current.task, readyProto)
                return
            }
            if (readyProto != null) {
                copyChunkTerrainImmediate(level, current.task, readyProto)
                decorateQueue.addLast(current.task)
            } else if (current.task.isFinalFirstEntryChunk) {
                finalizeFirstEntryRealm(level, current.task)
            }
            return
        }

        // Phase B: Start next chunk terrain pass without blocking
        while (terrainQueue.isNotEmpty()) {
            val task = terrainQueue.pollFirst() ?: break
            if (!task.isFirstEntry && max(abs(task.cx), abs(task.cz)) < task.minOuterRing) continue
            val key = ResourceKey.create(Registries.DIMENSION, task.dimId)
            val level = server.getLevel(key) ?: continue
            val realChunk = runCatching { level.getChunk(task.cx, task.cz) }.getOrNull() ?: continue

            // For ring expansion, skip chunks already containing terrain; allow chunks with only
            // stray landing-dais/return-gate blocks to still materialize cleanly around them.
            if (!task.isFirstEntry && !isChunkUnpopulated(realChunk)) {
                continue
            }

            val gen = level.chunkSource.generator as? FiniteRealmChunkGenerator
            if (gen != null) {
                val biomeReg = level.registryAccess().registryOrThrow(Registries.BIOME)
                val proto = ProtoChunk(ChunkPos(task.cx, task.cz), UpgradeData.EMPTY, level, biomeReg, null)
                // Must be >= STRUCTURE_REFERENCES/NOISE so WorldGenRegion.getChunk(...) inside
                // StructureManager/Beardifier never fails its requiredStatus check on the center chunk.
                proto.setStatus(ChunkStatus.NOISE)
                val chunks3x3 = buildSafeChunkWindow(
                    level = level,
                    cx = task.cx,
                    cz = task.cz,
                    centerOverride = proto,
                    wrapLoadedAsImposter = true,
                    allowNeighborWrites = false,
                    maxBoundsRadius = task.finalTargetRadius,
                )
                val noiseRegion = WorldGenRegion(level, chunks3x3, ChunkStatus.NOISE, 0)
                val regionStructureMgr = level.structureManager().forWorldGenRegion(noiseRegion)
                val bgExecutor = Util.backgroundExecutor()
                val future = gen.createBiomes(bgExecutor, gen.ownRandomState, Blender.empty(), regionStructureMgr, proto)
                    .thenCompose {
                        gen.fillFromNoiseUnbounded(bgExecutor, Blender.empty(), regionStructureMgr, proto)
                    }
                inFlight = InFlightTerrain(task, proto, future, server.tickCount)
                // Pipeline decoration if any completed chunk is already waiting
                stepDecorateQueueIfAny(server)
                return
            } else {
                populateFallbackTerrain(level, realChunk, task)
                decorateQueue.addLast(task)
                return
            }
        }

        // Phase C: Decorate, relight, and broadcast one finished chunk per tick
        stepDecorateQueueIfAny(server)
    }

    private fun stepDecorateQueueIfAny(server: MinecraftServer) {
        if (decorateQueue.isNotEmpty()) {
            val task = decorateQueue.pollFirst() ?: return
            val key = ResourceKey.create(Registries.DIMENSION, task.dimId)
            val level = server.getLevel(key) ?: return
            decorateAndSyncChunk(server, level, task)
        }
    }

    private fun isChunkUnpopulated(chunk: LevelChunk): Boolean {
        if (chunk.sections.all { it.hasOnlyAir() }) return true
        // If an older landing dais or return gate spilled a few blocks into an adjacent ring-1 chunk,
        // it still has no generated bottom bedrock/stone layer — allow expansion to populate around it.
        val minY = chunk.minBuildHeight
        val startX = chunk.pos.minBlockX
        val startZ = chunk.pos.minBlockZ
        val mutPos = BlockPos.MutableBlockPos()
        var solidFloorSamples = 0
        for (lx in 0 until 16 step 4) {
            for (lz in 0 until 16 step 4) {
                mutPos.set(startX + lx, minY, startZ + lz)
                if (!chunk.getBlockState(mutPos).isAir) {
                    solidFloorSamples++
                }
            }
        }
        return solidFloorSamples == 0
    }

    private fun buildSurfaceOnMainThread(
        level: ServerLevel,
        task: PendingChunk,
        proto: ProtoChunk,
    ): ProtoChunk? {
        if (!task.isFirstEntry && max(abs(task.cx), abs(task.cz)) < task.minOuterRing) return null
        val gen = level.chunkSource.generator as? FiniteRealmChunkGenerator ?: return null

        proto.setStatus(ChunkStatus.NOISE)
        val chunks3x3 = buildSafeChunkWindow(
            level = level,
            cx = task.cx,
            cz = task.cz,
            centerOverride = proto,
            wrapLoadedAsImposter = true,
            allowNeighborWrites = false,
            maxBoundsRadius = task.finalTargetRadius,
        )
        val surfaceRegion = WorldGenRegion(level, chunks3x3, ChunkStatus.SURFACE, 0)
        val regionStructureMgr = level.structureManager().forWorldGenRegion(surfaceRegion)
        gen.buildSurfaceUnbounded(surfaceRegion, regionStructureMgr, proto)
        return proto
    }

    private fun createColumnWave(task: PendingChunk, proto: ProtoChunk): ActiveColumnWave {
        val startX = task.cx shl 4
        val startZ = task.cz shl 4
        val cols = ArrayList<Pair<Int, Double>>(256)
        for (lx in 0 until 16) {
            val wx = startX + lx + 0.5
            for (lz in 0 until 16) {
                val wz = startZ + lz + 0.5
                cols.add(((lx shl 4) or lz) to hypot(wx, wz))
            }
        }
        cols.sortBy { it.second }
        val packed = IntArray(256) { cols[it].first }
        val isSpawnChunk = task.cx == 0 && task.cz == 0
        // Spawn chunk (0,0): ~16 cols/tick (~0.8s wave); Ring 1: ~32 cols/tick (~0.4s/chunk)
        val rate = if (isSpawnChunk) 16 else 32
        return ActiveColumnWave(task, proto, packed, rate)
    }

    private fun stepColumnWave(
        server: MinecraftServer,
        level: ServerLevel,
        wave: ActiveColumnWave,
    ): Boolean {
        val realChunk = runCatching { level.getChunk(wave.task.cx, wave.task.cz) }.getOrNull() ?: return true
        val gen = level.chunkSource.generator as? FiniteRealmChunkGenerator
        val minY = level.minBuildHeight
        val maxY = level.maxBuildHeight - 1
        val startX = wave.task.cx shl 4
        val startZ = wave.task.cz shl 4
        val mutPos = BlockPos.MutableBlockPos()

        // Adaptive tick budget (similar to IdeaWork's AdaptiveTickBudget: throttle smoothly if MSPT spikes)
        val recentMspt = server.averageTickTime.toDouble()
        val budgetCols = when {
            recentMspt > 42.0 -> (wave.columnsPerTick / 2).coerceAtLeast(6)
            recentMspt > 32.0 -> (wave.columnsPerTick * 3 / 4).coerceAtLeast(8)
            else -> wave.columnsPerTick
        }
        val tickStartNs = System.nanoTime()
        val timeBudgetNs = 5_000_000L // 5ms soft budget

        var processed = 0
        val writeFlags = Block.UPDATE_CLIENTS or Block.UPDATE_KNOWN_SHAPE
        val gatePos = resolveReturnGatePos(level)

        while (wave.cursor < wave.orderedColumns.size && processed < budgetCols) {
            if (processed > 0 && System.nanoTime() - tickStartNs >= timeBudgetNs) break
            val packed = wave.orderedColumns[wave.cursor]
            val lx = (packed ushr 4) and 0xF
            val lz = packed and 0xF
            val wx = startX + lx
            val wz = startZ + lz

            // Scan top non-air Y in proto column so visible upper strata broadcast live block updates!
            var topY = minY
            for (y in maxY downTo minY) {
                mutPos.set(wx, y, wz)
                if (!wave.proto.getBlockState(mutPos).isAir) {
                    topY = y
                    break
                }
            }
            val visibleStart = (topY - 5).coerceAtLeast(minY)

            for (y in minY..topY) {
                mutPos.set(wx, y, wz)
                val genState = wave.proto.getBlockState(mutPos)
                if (genState.isAir) continue
                if (isProtectedReturnGateSpace(level, realChunk, mutPos, gatePos)) continue
                val existing = realChunk.getBlockState(mutPos)
                if (!existing.isAir) continue
                if (y >= visibleStart) {
                    level.setBlock(mutPos, genState, writeFlags)
                } else {
                    realChunk.setBlockState(mutPos, genState, false)
                }
            }

            // Gently lift any player standing at (wx, wz) if the rising terrain would touch their feet
            if (topY > minY) {
                for (player in level.players()) {
                    if (player.blockPosition().x == wx && player.blockPosition().z == wz && player.y < topY + 1.0) {
                        player.teleportTo(player.x, topY + 1.08, player.z)
                    }
                }
            }

            wave.cursor++
            processed++
        }

        wave.tickAge++
        if (wave.tickAge % 4 == 0) {
            val midIdx = (wave.cursor - 1).coerceIn(0, 255)
            val p = wave.orderedColumns[midIdx]
            val sx = startX + ((p ushr 4) and 0xF) + 0.5
            val sz = startZ + (p and 0xF) + 0.5
            level.playSound(null, sx, 64.0, sz, SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.AMBIENT, 0.35f, 0.95f + (wave.cursor / 256f) * 0.45f)
        }

        if (wave.cursor >= wave.orderedColumns.size) {
            if (gen != null) {
                runCatching { realChunk.fillBiomesFromNoise(gen.biomeSource, gen.ownRandomState.sampler()) }
            }
            Heightmap.primeHeightmaps(realChunk, ALL_HEIGHTMAPS)
            realChunk.isUnsaved = true
            return true
        }
        return false
    }

    private fun resolveReturnGatePos(level: ServerLevel): BlockPos? =
        IdeaRealmSavedData.get(level.server).get(level.dimension().location())?.returnGatePos

    private fun isProtectedReturnGateSpace(
        level: ServerLevel,
        chunk: LevelChunk,
        pos: BlockPos,
        gatePos: BlockPos?,
    ): Boolean {
        // Protect Return Gate Keystone and its symmetrical 3×4×3 chamber + 3×3 foundation centered on gatePos
        if (gatePos != null) {
            if (pos.x in (gatePos.x - 1)..(gatePos.x + 1) &&
                pos.z in (gatePos.z - 1)..(gatePos.z + 1) &&
                pos.y in (gatePos.y - 1)..(gatePos.y + 3)
            ) {
                return true
            }
        }
        if (chunk.getBlockState(pos).block is RealmKeystoneBlock) return true
        if (pos.y > level.minBuildHeight && chunk.getBlockState(pos.below()).block is RealmKeystoneBlock) return true
        if (pos.y > level.minBuildHeight + 1 && chunk.getBlockState(pos.below(2)).block is RealmKeystoneBlock) return true
        return false
    }

    private fun copyChunkTerrainImmediate(
        level: ServerLevel,
        task: PendingChunk,
        proto: ProtoChunk,
    ) {
        val realChunk = runCatching { level.getChunk(task.cx, task.cz) }.getOrNull() ?: return
        val gen = level.chunkSource.generator as? FiniteRealmChunkGenerator ?: return
        copyNonAirIntoAir(level, proto, realChunk, level.minBuildHeight, level.maxBuildHeight - 1)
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
        if (!task.isFirstEntry && max(abs(task.cx), abs(task.cz)) < task.minOuterRing) return
        val realChunk = runCatching { level.getChunk(task.cx, task.cz) }.getOrNull() ?: return
        val gen = level.chunkSource.generator as? FiniteRealmChunkGenerator

        if (gen != null) {
            // Wrap real LevelChunks in ImposterProtoChunk so WorldGenRegion.markPosForPostprocessing
            // is a silent no-op (no WARN spam), and use vanilla writeRadiusCutoff = 1 so trees/ores/flowers
            // crossing chunk borders never spam "Detected setBlock in a far chunk" errors.
            val centerImposter = ImposterProtoChunk(realChunk, true)
            val chunks3x3 = buildSafeChunkWindow(
                level = level,
                cx = task.cx,
                cz = task.cz,
                centerOverride = centerImposter,
                wrapLoadedAsImposter = true,
                allowNeighborWrites = true,
                maxBoundsRadius = task.finalTargetRadius,
            )
            val featureRegion = WorldGenRegion(level, chunks3x3, ChunkStatus.FEATURES, 1)
            val featureStructureMgr = level.structureManager().forWorldGenRegion(featureRegion)
            runCatching {
                gen.applyBiomeDecorationUnbounded(featureRegion, centerImposter, featureStructureMgr)
            }
            // Re-clear the Return Gate's 3×4×3 chamber in case a newly decorated tree grew over the gate pad
            if (task.cx == 0 && task.cz == 0) {
                val gatePos = IdeaRealmSavedData.get(server).get(task.dimId)?.returnGatePos
                if (gatePos != null) {
                    val st = level.getBlockState(gatePos)
                    val facing = if (st.hasProperty(RealmKeystoneBlock.FACING)) {
                        st.getValue(RealmKeystoneBlock.FACING)
                    } else {
                        net.minecraft.core.Direction.SOUTH
                    }
                    val padBlock = RealmPortalSupport.resolveLandingPadBlock(task.blueprint, Blocks.STONE.defaultBlockState())
                    RealmPortalSupport.ensureGatePadAndClearance(level, gatePos, facing, padBlock)
                }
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

        if (task.isFinalFirstEntryChunk) {
            finalizeFirstEntryRealm(level, task)
        }
    }

    private fun finalizeFirstEntryRealm(level: ServerLevel, task: PendingChunk) {
        val gen = level.chunkSource.generator
        if (gen is FiniteRealmChunkGenerator) {
            gen.chunkRadius.set(task.finalTargetRadius.coerceAtLeast(0))
        }
        val centerY = level.getHeight(Heightmap.Types.MOTION_BLOCKING, 0, 0)
            .coerceAtLeast(RealmBlueprint.DEFAULT_SEA_LEVEL)
        level.playSound(null, 0.5, centerY + 1.0, 0.5, SoundEvents.AMETHYST_CLUSTER_BREAK, SoundSource.AMBIENT, 1.0f, 1.15f)
        runCatching {
            IdeaWork.vfxService().play(
                VfxCue.builder(
                    BuiltinVfxPresets.GENESIS_BLOOM,
                    task.dimId,
                    Vec3(0.5, centerY + 1.0, 0.5),
                )
                    .radius(14.0f)
                    .durationTicks(60)
                    .colorRgb(task.secondaryRgb)
                    .build(),
            )
        }
    }

    private fun buildSafeChunkWindow(
        level: ServerLevel,
        cx: Int,
        cz: Int,
        centerOverride: ChunkAccess,
        wrapLoadedAsImposter: Boolean = false,
        allowNeighborWrites: Boolean = false,
        maxBoundsRadius: Int = Int.MAX_VALUE,
    ): List<ChunkAccess> {
        val biomeReg = level.registryAccess().registryOrThrow(Registries.BIOME)
        val chunkSource = level.chunkSource
        val list = ArrayList<ChunkAccess>(9)
        for (dz in -1..1) {
            for (dx in -1..1) {
                if (dx == 0 && dz == 0) {
                    list.add(centerOverride)
                } else {
                    val nx = cx + dx
                    val nz = cz + dz
                    val withinRealm = max(abs(nx), abs(nz)) <= maxBoundsRadius
                    val loaded = if (withinRealm) chunkSource.getChunkNow(nx, nz) else null
                    if (loaded != null) {
                        list.add(if (wrapLoadedAsImposter) ImposterProtoChunk(loaded, allowNeighborWrites) else loaded)
                    } else {
                        val dummy = ProtoChunk(ChunkPos(nx, nz), UpgradeData.EMPTY, level, biomeReg, null)
                        dummy.setStatus(ChunkStatus.FEATURES)
                        list.add(dummy)
                    }
                }
            }
        }
        return list
    }

    private fun copyNonAirIntoAir(
        level: ServerLevel,
        source: ProtoChunk,
        target: LevelChunk,
        minY: Int,
        maxY: Int,
    ) {
        val startX = target.pos.minBlockX
        val startZ = target.pos.minBlockZ
        val gatePos = resolveReturnGatePos(level)
        val checkGate = gatePos != null &&
            gatePos.x in (startX - 2)..(startX + 17) &&
            gatePos.z in (startZ - 2)..(startZ + 17)
        val mutPos = BlockPos.MutableBlockPos()
        for (sectionIdx in 0 until source.sectionsCount) {
            val srcSec = source.getSection(sectionIdx)
            if (srcSec.hasOnlyAir()) continue
            val secMinY = (source.getSectionYFromSectionIndex(sectionIdx) shl 4).coerceAtLeast(minY)
            val secMaxY = (secMinY + 15).coerceAtMost(maxY)
            for (lx in 0 until 16) {
                val wx = startX + lx
                for (lz in 0 until 16) {
                    val wz = startZ + lz
                    for (y in secMinY..secMaxY) {
                        val genState = srcSec.getBlockState(lx, y and 15, lz)
                        if (genState.isAir) continue
                        mutPos.set(wx, y, wz)
                        if (checkGate && isProtectedReturnGateSpace(level, target, mutPos, gatePos)) continue
                        if (!target.getBlockState(mutPos).isAir) continue
                        target.setBlockState(mutPos, genState, false)
                    }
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
        val gatePos = resolveReturnGatePos(level)
        val mutPos = BlockPos.MutableBlockPos()

        for (lx in 0 until 16) {
            val wx = startX + lx
            for (lz in 0 until 16) {
                val wz = startZ + lz
                val topY = heightMap.sampleForChannel(wx.toDouble(), wz.toDouble(), NoiseChannel.HEIGHT)
                    .roundToInt()
                    .coerceIn(minY + 1, maxY - 1)

                val biomeIdx = bp.sampleBiomeIndexAt(wx.toDouble(), wz.toDouble())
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
                    if (isProtectedReturnGateSpace(level, chunk, mutPos, gatePos)) continue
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
                        if (isProtectedReturnGateSpace(level, chunk, mutPos, gatePos)) continue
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

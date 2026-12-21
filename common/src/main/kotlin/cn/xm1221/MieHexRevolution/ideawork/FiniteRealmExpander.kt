package cn.xm1221.MieHexRevolution.ideawork

import cn.xm1221.MieHexRevolution.ideawork.noise.FiniteRealmChunkGenerator
import cn.xm1221.MieHexRevolution.ideawork.noise.NoiseChannel
import cn.xm1221.MieHexRevolution.ideawork.noise.RealmBlueprint
import cn.xm1221.ideawork.IdeaWork
import cn.xm1221.ideawork.api.vfx.BuiltinVfxPresets
import cn.xm1221.ideawork.api.vfx.VfxCue
import net.minecraft.core.BlockPos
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
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Progressively populates newly unlocked outer ring chunks (`1 -> 9 -> 25 -> 49 ...`)
 * using the full [FiniteRealmChunkGenerator] pipeline (terrain, surface rules, biome decoration,
 * heightmaps, relighting, and full chunk packet broadcast) while strictly preserving all
 * previously built inner chunks (`r <= safeOldRadius`) and any existing non-air blocks.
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

    private val terrainQueue = ArrayDeque<PendingChunk>()
    private val decorateQueue = ArrayDeque<PendingChunk>()

    fun clear() {
        terrainQueue.clear()
        decorateQueue.clear()
    }

    fun pendingCounts(): Pair<Int, Int> = terrainQueue.size to decorateQueue.size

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
                    decorateQueue.addLast(entry)
                }
            }
        }
    }

    fun tick(server: MinecraftServer) {
        if (terrainQueue.isNotEmpty()) {
            repeat(2) {
                val task = terrainQueue.pollFirst() ?: return@repeat
                val key = ResourceKey.create(Registries.DIMENSION, task.dimId)
                val level = server.getLevel(key) ?: return@repeat
                populateChunkTerrain(level, task)
            }
            return
        }
        repeat(2) {
            val task = decorateQueue.pollFirst() ?: return
            val key = ResourceKey.create(Registries.DIMENSION, task.dimId)
            val level = server.getLevel(key) ?: return@repeat
            decorateAndSyncChunk(server, level, task)
        }
    }

    private fun populateChunkTerrain(
        level: ServerLevel,
        task: PendingChunk,
    ) {
        // Hard invariant: never touch original inner chunks.
        if (max(abs(task.cx), abs(task.cz)) < task.minOuterRing) return
        val realChunk = runCatching { level.getChunk(task.cx, task.cz) }.getOrNull() ?: return
        val gen = level.chunkSource.generator as? FiniteRealmChunkGenerator

        if (gen != null) {
            val biomeReg = level.registryAccess().registryOrThrow(Registries.BIOME)
            val proto = ProtoChunk(ChunkPos(task.cx, task.cz), UpgradeData.EMPTY, level, biomeReg, null)
            proto.setStatus(ChunkStatus.EMPTY)
            gen.createBiomes(Runnable::run, gen.ownRandomState, Blender.empty(), level.structureManager(), proto).join()
            proto.setStatus(ChunkStatus.BIOMES)
            gen.fillFromNoise(Runnable::run, Blender.empty(), gen.ownRandomState, level.structureManager(), proto).join()
            proto.setStatus(ChunkStatus.NOISE)

            val chunks3x3 = buildChunkWindow(level, task.cx, task.cz, centerOverride = proto)
            val surfaceRegion = WorldGenRegion(level, chunks3x3, ChunkStatus.SURFACE, 0)
            gen.buildSurface(surfaceRegion, level.structureManager(), gen.ownRandomState, proto)

            copyNonAirIntoAir(proto, realChunk, level.minBuildHeight, level.maxBuildHeight - 1)
            runCatching {
                realChunk.fillBiomesFromNoise(gen.biomeSource, gen.ownRandomState.sampler())
            }
            Heightmap.primeHeightmaps(realChunk, ALL_HEIGHTMAPS)
            realChunk.isUnsaved = true
            return
        }

        // Fallback if generator is unavailable
        populateFallbackTerrain(level, realChunk, task)
    }

    private fun decorateAndSyncChunk(
        server: MinecraftServer,
        level: ServerLevel,
        task: PendingChunk,
    ) {
        if (max(abs(task.cx), abs(task.cz)) < task.minOuterRing) return
        val realChunk = runCatching { level.getChunk(task.cx, task.cz) }.getOrNull() ?: return
        val gen = level.chunkSource.generator as? FiniteRealmChunkGenerator

        if (gen != null) {
            val chunks3x3 = buildChunkWindow(level, task.cx, task.cz, centerOverride = realChunk)
            val featureRegion = WorldGenRegion(level, chunks3x3, ChunkStatus.FEATURES, 0)
            runCatching {
                gen.applyBiomeDecoration(featureRegion, realChunk, level.structureManager())
            }
            Heightmap.primeHeightmaps(realChunk, ALL_HEIGHTMAPS)
        }

        realChunk.isUnsaved = true
        realChunk.isLightCorrect = false

        val lightEngine = level.chunkSource.lightEngine
        lightEngine.lightChunk(realChunk, false).thenRun {
            server.execute {
                val chunkPos = ChunkPos(task.cx, task.cz)
                val packet = ClientboundLevelChunkWithLightPacket(realChunk, lightEngine, null, null)
                for (player in level.chunkSource.chunkMap.getPlayers(chunkPos, false)) {
                    player.connection.send(packet)
                }
            }
        }

        val startX = task.cx shl 4
        val startZ = task.cz shl 4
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

    private fun buildChunkWindow(
        level: ServerLevel,
        cx: Int,
        cz: Int,
        centerOverride: ChunkAccess,
    ): List<ChunkAccess> {
        val list = ArrayList<ChunkAccess>(9)
        // WorldGenRegion expects row-major ordering: dz in -1..1, dx in -1..1
        for (dz in -1..1) {
            for (dx in -1..1) {
                if (dx == 0 && dz == 0) {
                    list.add(centerOverride)
                } else {
                    list.add(level.getChunk(cx + dx, cz + dz))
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

package cn.xm1221.MieHexRevolution.ideawork

import cn.xm1221.MieHexRevolution.ideawork.noise.FiniteRealmChunkGenerator
import cn.xm1221.MieHexRevolution.ideawork.noise.RealmBlueprint
import cn.xm1221.ideawork.IdeaWork
import cn.xm1221.ideawork.api.vfx.BuiltinVfxPresets
import cn.xm1221.ideawork.api.vfx.VfxCue
import net.minecraft.core.BlockPos
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.core.registries.Registries
import net.minecraft.resources.ResourceKey
import net.minecraft.resources.ResourceLocation
import net.minecraft.server.MinecraftServer
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.phys.Vec3
import java.util.ArrayDeque
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Progressively populates newly unlocked outer ring chunks (`1 -> 9 -> 25 -> 49 ...`)
 * strictly into AIR blocks so player-built void bridges are never overwritten.
 */
object FiniteRealmExpander {
    private data class PendingChunk(
        val dimId: ResourceLocation,
        val cx: Int,
        val cz: Int,
        val blueprint: RealmBlueprint,
        val primaryRgb: Int,
    )

    private val queue = ArrayDeque<PendingChunk>()

    fun clear() {
        queue.clear()
    }

    fun expandRealm(
        server: MinecraftServer,
        dimId: ResourceLocation,
        oldRadius: Int,
        newRadius: Int,
        blueprint: RealmBlueprint,
        primaryRgb: Int,
    ) {
        if (newRadius <= oldRadius) return
        val saved = IdeaRealmSavedData.get(server)
        saved.get(dimId)?.let { meta ->
            saved.put(meta.copy(chunkRadius = newRadius))
        }

        val key = ResourceKey.create(Registries.DIMENSION, dimId)
        val level = server.getLevel(key)
        val gen = level?.chunkSource?.generator
        if (gen is FiniteRealmChunkGenerator) {
            gen.chunkRadius.set(newRadius)
        }

        if (blueprint.isVoid) return

        val startRing = (oldRadius + 1).coerceAtLeast(0)
        for (r in startRing..newRadius) {
            for (cx in -r..r) {
                for (cz in -r..r) {
                    if (max(abs(cx), abs(cz)) != r) continue
                    queue.addLast(PendingChunk(dimId, cx, cz, blueprint, primaryRgb))
                }
            }
        }
    }

    fun tick(server: MinecraftServer) {
        val task = queue.pollFirst() ?: return
        val key = ResourceKey.create(Registries.DIMENSION, task.dimId)
        val level = server.getLevel(key) ?: return
        populateChunkRing(level, task)
    }

    private fun populateChunkRing(
        level: net.minecraft.server.level.ServerLevel,
        task: PendingChunk,
    ) {
        val bp = task.blueprint
        val heightMap = bp.heightMap ?: return
        val chunk = runCatching { level.getChunk(task.cx, task.cz) }.getOrNull() ?: return
        val minY = level.minBuildHeight
        val maxY = level.maxBuildHeight - 1
        val seaLevel = bp.seaLevel
        val isDry = seaLevel <= -64

        val tempMap = bp.channels[cn.xm1221.MieHexRevolution.ideawork.noise.NoiseChannel.TEMPERATURE]
        val humidMap = bp.channels[cn.xm1221.MieHexRevolution.ideawork.noise.NoiseChannel.HUMIDITY]
        val contMap = bp.channels[cn.xm1221.MieHexRevolution.ideawork.noise.NoiseChannel.CONTINENTS]

        val stoneState = Blocks.STONE.defaultBlockState()
        val bedrockState = Blocks.BEDROCK.defaultBlockState()
        val waterState = Blocks.WATER.defaultBlockState()

        val biomeBlocks = bp.biomes.map { entry ->
            val top = BuiltInRegistries.BLOCK.getOptional(entry.spirit.effectiveTopBlockId())
                .orElse(Blocks.GRASS_BLOCK).defaultBlockState()
            val under = BuiltInRegistries.BLOCK.getOptional(entry.spirit.effectiveUnderBlockId())
                .orElse(Blocks.DIRT).defaultBlockState()
            Triple(entry.climateAnchor, top, under)
        }
        val fallbackTop = Blocks.GRASS_BLOCK.defaultBlockState()
        val fallbackUnder = Blocks.DIRT.defaultBlockState()

        val startX = task.cx shl 4
        val startZ = task.cz shl 4
        val mutPos = BlockPos.MutableBlockPos()
        var centerSurfaceY = seaLevel.coerceAtLeast(minY + 8)

        for (lx in 0 until 16) {
            val wx = startX + lx
            for (lz in 0 until 16) {
                val wz = startZ + lz
                val topY = heightMap.sample(wx.toDouble(), wz.toDouble(), minY + 1.0, maxY - 1.0)
                    .roundToInt()
                    .coerceIn(minY + 1, maxY - 1)
                if (lx == 8 && lz == 8) {
                    centerSurfaceY = if (isDry) topY else max(topY, seaLevel)
                }

                val (topState, underState) = pickColumnBlocks(
                    biomeBlocks, fallbackTop, fallbackUnder,
                    tempMap?.sampleForChannel(wx.toDouble(), wz.toDouble(), cn.xm1221.MieHexRevolution.ideawork.noise.NoiseChannel.TEMPERATURE) ?: 0.0,
                    humidMap?.sampleForChannel(wx.toDouble(), wz.toDouble(), cn.xm1221.MieHexRevolution.ideawork.noise.NoiseChannel.HUMIDITY) ?: 0.0,
                    contMap?.sampleForChannel(wx.toDouble(), wz.toDouble(), cn.xm1221.MieHexRevolution.ideawork.noise.NoiseChannel.CONTINENTS) ?: 0.0,
                )

                val effectiveTop: BlockState = if (!isDry && topY < seaLevel && topState.block == Blocks.GRASS_BLOCK) {
                    underState
                } else {
                    topState
                }

                // Fill strictly into AIR so player-built void bridges and platforms are preserved
                for (y in minY..topY) {
                    mutPos.set(wx, y, wz)
                    if (!level.getBlockState(mutPos).isAir) continue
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
                        if (!level.getBlockState(mutPos).isAir) continue
                        chunk.setBlockState(mutPos, waterState, false)
                    }
                }
            }
        }

        val gen = level.chunkSource.generator
        val sampler = (gen as? FiniteRealmChunkGenerator)?.ownRandomState?.sampler()
            ?: level.chunkSource.randomState().sampler()
        runCatching {
            chunk.fillBiomesFromNoise(gen.biomeSource, sampler)
        }
        chunk.isUnsaved = true
        level.chunkSource.chunkMap.let {
            // Notify clients inside the realm of the newly populated chunk
            val blockPos = BlockPos(startX + 8, centerSurfaceY, startZ + 8)
            level.sendBlockUpdated(blockPos, level.getBlockState(blockPos), level.getBlockState(blockPos), 3)
        }

        runCatching {
            IdeaWork.vfxService().play(
                VfxCue.builder(
                    BuiltinVfxPresets.TERRA_PULSE,
                    task.dimId,
                    Vec3(startX + 8.0, centerSurfaceY + 0.5, startZ + 8.0),
                )
                    .radius(8.5f)
                    .durationTicks(32)
                    .colorRgb(task.primaryRgb)
                    .build(),
            )
        }
    }

    private fun pickColumnBlocks(
        biomeBlocks: List<Triple<Triple<Double, Double, Double>?, BlockState, BlockState>>,
        fallbackTop: BlockState,
        fallbackUnder: BlockState,
        t: Double,
        m: Double,
        c: Double,
    ): Pair<BlockState, BlockState> {
        if (biomeBlocks.isEmpty()) return fallbackTop to fallbackUnder
        if (biomeBlocks.size == 1 || biomeBlocks[0].first == null) {
            return biomeBlocks[0].second to biomeBlocks[0].third
        }
        var bestDist = Double.MAX_VALUE
        var best = biomeBlocks[0]
        for (item in biomeBlocks) {
            val anchor = item.first ?: continue
            val dt = t - anchor.first
            val dm = m - anchor.second
            val dc = c - anchor.third
            val d2 = dt * dt + dm * dm + dc * dc
            if (d2 < bestDist) {
                bestDist = d2
                best = item
            }
        }
        return best.second to best.third
    }
}

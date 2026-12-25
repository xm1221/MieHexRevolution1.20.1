package cn.xm1221.MieHexRevolution.client.ideawork

import cn.xm1221.MieHexRevolution.block.keystone.client.RealmKeystoneBlockEntityRenderer
import cn.xm1221.MieHexRevolution.ideawork.noise.NoiseChannel
import cn.xm1221.MieHexRevolution.ideawork.noise.NoiseMap
import cn.xm1221.MieHexRevolution.ideawork.noise.NoisePaintLayer
import cn.xm1221.MieHexRevolution.ideawork.noise.RealmBlueprint
import cn.xm1221.MieHexRevolution.ideawork.noise.RealmSkyPreset
import cn.xm1221.MieHexRevolution.ideawork.noise.SealedBiomeEntry
import cn.xm1221.MieHexRevolution.ideawork.noise.StampMode
import cn.xm1221.MieHexRevolution.item.BiomeSpiritSpec
import cn.xm1221.ideawork.api.biome.BiomeVegetationPreset
import com.mojang.blaze3d.platform.NativeImage
import net.minecraft.client.Minecraft
import net.minecraft.client.renderer.texture.DynamicTexture
import net.minecraft.resources.ResourceLocation
import net.minecraft.server.packs.resources.ResourceManagerReloadListener
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Client-side LRU cache of [DynamicTexture] thumbnails for [NoiseMap] and [RealmBlueprint]
 * tooltips and Inline glyphs. Noise sampling runs only on cache miss.
 *
 * [RealmBlueprint] previews render as authentic Minecraft-style top-down chunk maps covering the
 * initial chunks around `(0, 0)` (6x6 chunks = 96x96 blocks at 1px/block by default).
 */
object NoisePreviewTextureCache {
    data class CachedTexture(
        val textureId: ResourceLocation,
        val texture: DynamicTexture,
        val width: Int,
        val height: Int,
    )

    data class KeystoneDossierStats(
        val breakdown: List<Pair<SealedBiomeEntry, Float>>,
        val minElevation: Int,
        val maxElevation: Int,
    )

    const val BLUEPRINT_MAP_SIZE = 96
    const val BLUEPRINT_CHUNKS_ACROSS = 6
    const val KEYSTONE_MAP_SIZE = 160
    private const val MAX_ENTRIES = 48
    private const val MAX_STATS_ENTRIES = 64

    enum class PreviewLayerMode {
        TERRAIN_BIOME,
        ELEVATION,
        BIOME_ZONES,
    }

    private val cache = object : LinkedHashMap<String, CachedTexture>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, CachedTexture>?): Boolean {
            if (size <= MAX_ENTRIES || eldest == null) return false
            val removed = eldest.value
            val mc = Minecraft.getInstance()
            mc.textureManager.release(removed.textureId)
            removed.texture.close()
            return true
        }
    }

    private val statsCache = object : LinkedHashMap<String, KeystoneDossierStats>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, KeystoneDossierStats>?): Boolean =
            size > MAX_STATS_ENTRIES
    }

    val RELOAD_LISTENER: ResourceManagerReloadListener = ResourceManagerReloadListener {
        clear()
        BiomeSpiritRenderer.clearResources()
        RealmRiftTextureCache.clear()
        RealmKeystoneBlockEntityRenderer.clearHoloCache()
    }

    fun clear() {
        val tm = Minecraft.getInstance()?.textureManager
        for (entry in cache.values) {
            runCatching { tm?.release(entry.textureId) }
            runCatching { entry.texture.close() }
        }
        cache.clear()
        statsCache.clear()
    }

    fun getOrCreateNoiseMap(map: NoiseMap): CachedTexture {
        val key = "nm:${map.cacheKey()}"
        cache[key]?.let { return it }
        val size = 48
        val pixelsArgb = renderNoiseMapPixels(map, size)
        val image = NativeImage(size, size, false)
        for (y in 0 until size) {
            for (x in 0 until size) {
                image.setPixelRGBA(x, y, argbToAbgr(pixelsArgb[y * size + x]))
            }
        }
        val built = registerTexture(image)
        cache[key] = built
        return built
    }

    fun getOrCreateBlueprint(bp: RealmBlueprint): CachedTexture {
        val key = "bp_map:${bp.cacheKey()}"
        cache[key]?.let { return it }
        val built = buildBlueprintTexture(bp)
        cache[key] = built
        return built
    }

    fun getOrCreateKeystoneMap(
        bp: RealmBlueprint,
        builtRadius: Int,
        targetRadius: Int,
        layerMode: PreviewLayerMode,
        mapSize: Int = KEYSTONE_MAP_SIZE,
    ): CachedTexture {
        val key = "ks_map:${bp.cacheKey()}:$builtRadius:$targetRadius:${layerMode.name}:$mapSize"
        cache[key]?.let { return it }
        val pixels = renderKeystoneMapPixels(bp, builtRadius, targetRadius, layerMode, mapSize) { spec ->
            BiomeSpiritClientVisuals.resolveColors(spec)
        }
        val image = NativeImage(mapSize, mapSize, false)
        for (y in 0 until mapSize) {
            for (x in 0 until mapSize) {
                image.setPixelRGBA(x, y, argbToAbgr(pixels[y * mapSize + x]))
            }
        }
        val built = registerTexture(image)
        cache[key] = built
        return built
    }

    /**
     * Pure-JVM ARGB pixel renderer for the live in-GUI NoiseMap painting canvas across the
     * target Keystone bounds `(2*targetRadius + 1) × 16` blocks.
     */
    fun renderNoiseCanvasPixels(
        bp: RealmBlueprint,
        channel: NoiseChannel,
        map: NoiseMap,
        targetRadius: Int,
        size: Int = 128,
    ): IntArray {
        val pixels = IntArray(size * size)
        val safeR = targetRadius.coerceIn(0, 8)
        val chunksAcross = 2 * safeR + 1
        val totalBlocks = chunksAcross * 16
        val minBlock = -safeR * 16
        val step = totalBlocks.toDouble() / size.toDouble()
        val wlScale = if (channel == NoiseChannel.HEIGHT) 1.0 else bp.climateWavelengthScaleFor(map)
        val isHeight = channel == NoiseChannel.HEIGHT
        val isDry = bp.seaLevel <= -64
        val seaNorm = if (isHeight && !isDry) {
            (bp.seaLevel - NoiseMap.HEIGHT_BASE_Y) / NoiseMap.HEIGHT_AMPLITUDE
        } else {
            Double.NaN
        }

        for (py in 0 until size) {
            val wz = minBlock + (py + 0.5) * step
            val blockZ = floor(wz).toInt()
            for (px in 0 until size) {
                val wx = minBlock + (px + 0.5) * step
                val blockX = floor(wx).toInt()
                val v = map.sampleNormalized(wx, wz, channel, wlScale)
                val t = if (isHeight) {
                    ((v + 2.0) / 5.0).coerceIn(0.0, 1.0)
                } else {
                    ((v + 1.25) / 2.5).coerceIn(0.0, 1.0)
                }
                var argb = sampleChannelColor(channel, isHeight, t)

                if (isHeight && !isDry && abs(v - seaNorm) < 0.045) {
                    argb = blendArgb(argb, 0xFF8BE9FD.toInt(), 0.72)
                } else {
                    val contourPeriod = if (isHeight) 0.40 else 0.25
                    val mod = (((v + 8.0) % contourPeriod) + contourPeriod) % contourPeriod
                    if (mod < contourPeriod * 0.09) {
                        argb = darkenArgb(argb, 0.80)
                    }
                }

                val onChunkEdgeX = floorMod(blockX, 16) == 0
                val onChunkEdgeZ = floorMod(blockZ, 16) == 0
                if (onChunkEdgeX || onChunkEdgeZ) {
                    val isOrigin = blockX == 0 || blockZ == 0
                    argb = blendArgb(argb, if (isOrigin) 0xFFEFE6C8.toInt() else 0xFF151824.toInt(), if (isOrigin) 0.38 else 0.20)
                }
                pixels[py * size + px] = argb
            }
        }
        drawSpawnChunkOverlay(pixels, size, minBlock, minBlock, totalBlocks, 0xFF62E6B8.toInt())
        return pixels
    }

    /** Writes a live noise canvas directly into an existing [NativeImage] without GPU reallocation. */
    fun writeNoiseCanvasInto(
        image: NativeImage,
        bp: RealmBlueprint,
        channel: NoiseChannel,
        map: NoiseMap,
        targetRadius: Int,
    ) {
        val size = image.width
        val pixels = renderNoiseCanvasPixels(bp, channel, map, targetRadius, size)
        for (y in 0 until size) {
            val row = y * size
            for (x in 0 until size) {
                image.setPixelRGBA(x, y, argbToAbgr(pixels[row + x]))
            }
        }
    }

    /**
     * Pure-JVM ARGB pixel renderer for a 48x48 [NoiseMap] preview (used by Iota tooltips and
     * Inline glyphs), unified with [renderNoiseCanvasPixels] so Iota previews and Keystone GUI
     * noise canvases share identical `[-1.25, 1.25]` color ramps, `0.25` contours, and palettes.
     */
    fun renderNoiseMapPixels(map: NoiseMap, size: Int = 48): IntArray {
        val pixels = IntArray(size * size) { 0xFF141824.toInt() }
        val (centerX, centerZ) = map.previewCenter()
        val span = max(map.wavelength * 2.5, 80.0).coerceIn(80.0, 512.0)
        val halfSpan = span * 0.5
        val plotSize = size - 4 // 1px border + 3px bottom legend bar

        val effectiveChannel = map.channelHint ?: NoiseChannel.HEIGHT
        val isHeight = effectiveChannel == NoiseChannel.HEIGHT
        val step = span / plotSize.toDouble()

        for (py in 0 until plotSize) {
            val wz = centerZ - halfSpan + (py + 0.5) * step
            val blockZ = floor(wz).toInt()
            for (px in 0 until plotSize) {
                val wx = centerX - halfSpan + (px + 0.5) * step
                val blockX = floor(wx).toInt()
                val v = map.sampleNormalized(wx, wz, effectiveChannel)
                val t = if (isHeight) {
                    ((v + 2.0) / 5.0).coerceIn(0.0, 1.0)
                } else {
                    ((v + 1.25) / 2.5).coerceIn(0.0, 1.0)
                }
                var argb = sampleChannelColor(effectiveChannel, isHeight, t)

                val contourPeriod = if (isHeight) 0.40 else 0.25
                val mod = (((v + 8.0) % contourPeriod) + contourPeriod) % contourPeriod
                if (mod < contourPeriod * 0.10) {
                    argb = darkenArgb(argb, 0.80)
                }

                if (floorMod(blockX, 16) == 0 || floorMod(blockZ, 16) == 0) {
                    argb = blendArgb(argb, 0xFF151824.toInt(), 0.16)
                }
                pixels[(py + 1) * size + (px + 1)] = argb
            }
        }

        // Bottom 2px value ramp legend bar matching the exact channel palette
        for (px in 1..plotSize) {
            val t = (px - 1).toDouble() / max(1, plotSize - 1)
            val argb = sampleChannelColor(effectiveChannel, isHeight, t)
            pixels[(size - 3) * size + px] = argb
            pixels[(size - 2) * size + px] = argb
        }

        return pixels
    }

    private fun buildBlueprintTexture(bp: RealmBlueprint): CachedTexture {
        val size = BLUEPRINT_MAP_SIZE
        val pixels = renderBlueprintPixels(bp, size) { spec ->
            BiomeSpiritClientVisuals.resolveColors(spec)
        }
        val image = NativeImage(size, size, false)
        for (y in 0 until size) {
            for (x in 0 until size) {
                image.setPixelRGBA(x, y, argbToAbgr(pixels[y * size + x]))
            }
        }
        return registerTexture(image)
    }

    /**
     * Pure-JVM ARGB pixel renderer for a Minecraft-map-style top-down initial-chunk preview of
     * [RealmBlueprint].
     *
     * Maps `chunksAcross x chunksAcross` initial chunks around `(0, 0)` (at `size = 96`: exact
     * 6x6 chunks = 96x96 blocks, 1 pixel per block; at `size = 64`: exact 4x4 chunks = 64x64
     * blocks) with vanilla-style north-south slope shading, dithered water bathymetry, biome
     * surface + vegetation speckles, chunk boundaries, spawn chunk `(0, 0)` highlight, and origin pin.
     */
    fun renderBlueprintPixels(
        bp: RealmBlueprint,
        size: Int = BLUEPRINT_MAP_SIZE,
        colorResolver: (BiomeSpiritSpec) -> BiomeSpiritSpec.DisplayColors = { it.resolveDisplayColors() },
    ): IntArray {
        val pixels = IntArray(size * size)
        val chunksAcross = (size / 16).coerceIn(4, 8)
        val totalBlocks = chunksAcross * 16
        val minBlockX = -(chunksAcross / 2) * 16
        val minBlockZ = -(chunksAcross / 2) * 16

        val firstBiomeColors = bp.biomes.firstOrNull()?.let { colorResolver(it.spirit) }
        val hMap = bp.heightMap
        if (bp.isVoid || hMap == null) {
            drawVoidChunkMapPixels(pixels, size, chunksAcross, minBlockX, minBlockZ, totalBlocks, bp, firstBiomeColors)
            return pixels
        }

        val resolvedEntries = bp.biomes.map { it to colorResolver(it.spirit) }
        val isDry = bp.seaLevel <= -64

        // Pre-sample height grid with 1 extra north row for authentic Minecraft map north-south slope shading.
        val heights = DoubleArray((size + 1) * size)
        for (row in 0..size) {
            val wz = minBlockZ + (row - 1) * (totalBlocks.toDouble() / size.toDouble())
            for (px in 0 until size) {
                val wx = minBlockX + px * (totalBlocks.toDouble() / size.toDouble())
                heights[row * size + px] = hMap.sampleForChannel(wx, wz, NoiseChannel.HEIGHT)
            }
        }

        for (py in 0 until size) {
            val wz = minBlockZ + py * (totalBlocks.toDouble() / size.toDouble())
            val blockZ = floor(wz).toInt()
            for (px in 0 until size) {
                val wx = minBlockX + px * (totalBlocks.toDouble() / size.toDouble())
                val blockX = floor(wx).toInt()

                val h = heights[(py + 1) * size + px]
                val hNorth = heights[py * size + px]
                val dh = h - hNorth

                val temp = bp.sampleClimateChannel(NoiseChannel.TEMPERATURE, wx, wz)
                val hum = bp.sampleClimateChannel(NoiseChannel.HUMIDITY, wx, wz)
                val cont = bp.sampleClimateChannel(NoiseChannel.CONTINENTS, wx, wz)

                val biomeIdx = bp.pickBiomeIndex(temp, hum, cont)
                val matched = if (biomeIdx in resolvedEntries.indices) resolvedEntries[biomeIdx] else null
                val isUnderwater = !isDry && h < bp.seaLevel.toDouble()

                var argb = if (isUnderwater) {
                    val depth = bp.seaLevel.toDouble() - h
                    val waterBase = matched?.second?.let { (0xFF shl 24) or it.waterRgb } ?: 0xFF3F76E4.toInt()
                    val waterDeep = matched?.second?.let {
                        blendArgb(darkenArgb(waterBase, 0.56), (0xFF shl 24) or it.fogRgb, 0.12)
                    } ?: 0xFF1D4491.toInt()
                    val waterShallow = brightenArgb(waterBase, 0.18)
                    val checker = ((px + py) and 1) == 0
                    when {
                        depth < 2.2 -> if (checker) waterShallow else waterBase
                        depth < 5.5 -> if (checker) waterBase else darkenArgb(waterBase, 0.88)
                        depth < 11.0 -> darkenArgb(waterBase, 0.80)
                        depth < 18.0 -> if (checker) darkenArgb(waterBase, 0.74) else waterDeep
                        else -> waterDeep
                    }
                } else {
                    val baseLand = if (matched != null) {
                        val (entry, colors) = matched
                        val surfaceArgb = (0xFF shl 24) or colors.surfaceRgb
                        applyVegetationSpeckle(surfaceArgb, entry.spirit, colors, blockX, blockZ)
                    } else {
                        classifyVoidTerrainMapColor(h, bp.seaLevel, isDry)
                    }

                    // Minecraft Map-style directional slope brightness bands
                    val shade = when {
                        dh > 0.75 -> 1.07
                        dh > 0.22 -> 0.99
                        dh < -0.75 -> 0.71
                        dh < -0.22 -> 0.82
                        else -> 0.90
                    }
                    // Subtle shoreline edge brighten just above water
                    val shoreBoost = if (!isDry && h - bp.seaLevel < 1.35 && matched == null) {
                        blendArgb(baseLand, 0xFFE6D59B.toInt(), 0.35)
                    } else {
                        baseLand
                    }
                    scaleArgb(shoreBoost, shade)
                }

                // Subtle 16x16 initial-chunk grid lines
                val onChunkEdgeX = floorMod(blockX, 16) == 0
                val onChunkEdgeZ = floorMod(blockZ, 16) == 0
                if (onChunkEdgeX || onChunkEdgeZ) {
                    val isOriginAxis = blockX == 0 || blockZ == 0
                    val gridColor = if (isOriginAxis) 0xFFEFE6C8.toInt() else 0xFF1B1F2E.toInt()
                    val gridAlpha = if (isOriginAxis) 0.34 else 0.20
                    argb = blendArgb(argb, gridColor, gridAlpha)
                }

                pixels[py * size + px] = argb
            }
        }

        // Overlay height stamps that fall inside the initial-chunk window
        for (stamp in hMap.stamps) {
            val sx = ((stamp.cx - minBlockX) / totalBlocks) * size
            val sz = ((stamp.cz - minBlockZ) / totalBlocks) * size
            val sr = (stamp.radius / totalBlocks) * size
            if (sx + sr < 0 || sx - sr >= size || sz + sr < 0 || sz - sr >= size) continue
            val ringArgb = if (stamp.mode == StampMode.ADD) 0xFFFFC15E.toInt() else 0xFF8BE9FD.toInt()
            val steps = (sr * 6.0).roundToInt().coerceIn(24, 180)
            for (i in 0 until steps step 2) {
                val angle = (2.0 * Math.PI * i) / steps
                val rx = (sx + cos(angle) * sr).roundToInt()
                val rz = (sz + sin(angle) * sr).roundToInt()
                if (rx in 1 until (size - 1) && rz in 1 until (size - 1)) {
                    pixels[rz * size + rx] = blendArgb(pixels[rz * size + rx], ringArgb, 0.72)
                }
            }
        }

        // Highlight spawn chunk (0, 0) border and draw map spawn cursor at (0, 0)
        drawSpawnChunkOverlay(pixels, size, minBlockX, minBlockZ, totalBlocks, 0xFF62E6B8.toInt())
        return pixels
    }

    /**
     * Pure-JVM ARGB pixel renderer for the full target Keystone realm `(2*targetRadius + 1)^2` chunks,
     * aligned strictly to Minecraft chunk bounds (`chunk (0,0) = [0..15]`) and supporting Terrain,
     * Elevation, and Biome Zone inspection layers plus built-vs-pending expansion borders.
     */
    fun renderKeystoneMapPixels(
        bp: RealmBlueprint,
        builtRadius: Int,
        targetRadius: Int,
        layerMode: PreviewLayerMode = PreviewLayerMode.TERRAIN_BIOME,
        size: Int = KEYSTONE_MAP_SIZE,
        colorResolver: (BiomeSpiritSpec) -> BiomeSpiritSpec.DisplayColors = { it.resolveDisplayColors() },
    ): IntArray {
        val pixels = IntArray(size * size)
        val safeRadius = targetRadius.coerceIn(0, 8)
        val chunksAcross = 2 * safeRadius + 1
        val totalBlocks = chunksAcross * 16
        val minBlockX = -safeRadius * 16
        val minBlockZ = -safeRadius * 16

        val firstBiomeColors = bp.biomes.firstOrNull()?.let { colorResolver(it.spirit) }
        val hMap = bp.heightMap
        if (bp.isVoid || hMap == null) {
            drawVoidChunkMapPixels(pixels, size, chunksAcross, minBlockX, minBlockZ, totalBlocks, bp, firstBiomeColors)
            drawRadiusRingBorders(pixels, size, safeRadius, builtRadius)
            return pixels
        }

        val resolvedEntries = bp.biomes.map { it to colorResolver(it.spirit) }
        val isDry = bp.seaLevel <= -64
        val step = totalBlocks.toDouble() / size.toDouble()

        val heights = DoubleArray((size + 1) * size)
        var minH = Double.POSITIVE_INFINITY
        var maxH = Double.NEGATIVE_INFINITY
        for (row in 0..size) {
            val wz = minBlockZ + (row - 1) * step
            for (px in 0 until size) {
                val wx = minBlockX + px * step
                val h = hMap.sampleForChannel(wx, wz, NoiseChannel.HEIGHT)
                heights[row * size + px] = h
                if (row > 0) {
                    if (h < minH) minH = h
                    if (h > maxH) maxH = h
                }
            }
        }
        val hSpan = (maxH - minH).coerceAtLeast(1.0)
        val biomeIndices = IntArray(size * size)

        for (py in 0 until size) {
            val wz = minBlockZ + py * step
            val blockZ = floor(wz).toInt()
            for (px in 0 until size) {
                val wx = minBlockX + px * step
                val blockX = floor(wx).toInt()
                val h = heights[(py + 1) * size + px]
                val dh = h - heights[py * size + px]
                val temp = bp.sampleClimateChannel(NoiseChannel.TEMPERATURE, wx, wz)
                val hum = bp.sampleClimateChannel(NoiseChannel.HUMIDITY, wx, wz)
                val cont = bp.sampleClimateChannel(NoiseChannel.CONTINENTS, wx, wz)

                val biomeIdx = bp.pickBiomeIndex(temp, hum, cont)
                biomeIndices[py * size + px] = biomeIdx
                val matched = if (biomeIdx in resolvedEntries.indices) resolvedEntries[biomeIdx] else null
                val isUnderwater = !isDry && h < bp.seaLevel.toDouble()

                var argb = when (layerMode) {
                    PreviewLayerMode.TERRAIN_BIOME -> {
                        if (isUnderwater) {
                            val depth = bp.seaLevel.toDouble() - h
                            val waterBase = matched?.second?.let { (0xFF shl 24) or it.waterRgb } ?: 0xFF3F76E4.toInt()
                            val waterDeep = matched?.second?.let {
                                blendArgb(darkenArgb(waterBase, 0.56), (0xFF shl 24) or it.fogRgb, 0.12)
                            } ?: 0xFF1D4491.toInt()
                            val waterShallow = brightenArgb(waterBase, 0.18)
                            val checker = ((px + py) and 1) == 0
                            when {
                                depth < 2.2 -> if (checker) waterShallow else waterBase
                                depth < 5.5 -> if (checker) waterBase else darkenArgb(waterBase, 0.88)
                                depth < 11.0 -> darkenArgb(waterBase, 0.80)
                                depth < 18.0 -> if (checker) darkenArgb(waterBase, 0.74) else waterDeep
                                else -> waterDeep
                            }
                        } else {
                            val baseLand = if (matched != null) {
                                val (entry, colors) = matched
                                val surfaceArgb = (0xFF shl 24) or colors.surfaceRgb
                                applyVegetationSpeckle(surfaceArgb, entry.spirit, colors, blockX, blockZ)
                            } else {
                                classifyVoidTerrainMapColor(h, bp.seaLevel, isDry)
                            }
                            val shade = when {
                                dh > 0.75 -> 1.07
                                dh > 0.22 -> 0.99
                                dh < -0.75 -> 0.71
                                dh < -0.22 -> 0.82
                                else -> 0.90
                            }
                            scaleArgb(baseLand, shade)
                        }
                    }

                    PreviewLayerMode.ELEVATION -> {
                        val norm = ((h - minH) / hSpan).coerceIn(0.0, 1.0)
                        var col = if (isUnderwater) {
                            val waterT = (1.0 - (bp.seaLevel - h) / 36.0).coerceIn(0.0, 1.0)
                            rampArgb(
                                waterT,
                                intArrayOf(0xFF142854.toInt(), 0xFF21559E.toInt(), 0xFF4BA3D8.toInt()),
                            )
                        } else {
                            rampArgb(
                                norm,
                                intArrayOf(
                                    0xFF2E6F40.toInt(),
                                    0xFF69A84F.toInt(),
                                    0xFFD9C06C.toInt(),
                                    0xFFB86B3D.toInt(),
                                    0xFFEAEFF7.toInt(),
                                ),
                            )
                        }
                        if (!isDry && abs(h - bp.seaLevel) < 1.1) {
                            col = blendArgb(col, 0xFF8BE9FD.toInt(), 0.70)
                        } else {
                            val contourStep = (hSpan / 10.0).coerceAtLeast(4.0)
                            val mod = (((h - minH) % contourStep) + contourStep) % contourStep
                            if (mod < contourStep * 0.09) {
                                col = darkenArgb(col, 0.78)
                            }
                        }
                        col
                    }

                    PreviewLayerMode.BIOME_ZONES -> {
                        var col = if (matched != null) {
                            val (_, colors) = matched
                            val zoneColor = (0xFF shl 24) or colors.surfaceRgb
                            if (isUnderwater) blendArgb(zoneColor, (0xFF shl 24) or colors.waterRgb, 0.55) else zoneColor
                        } else {
                            if (isUnderwater) 0xFF232B4D.toInt() else 0xFF453D5E.toInt()
                        }
                        if (px > 0 && biomeIndices[py * size + (px - 1)] != biomeIdx) {
                            col = darkenArgb(col, 0.48)
                        } else if (py > 0 && biomeIndices[(py - 1) * size + px] != biomeIdx) {
                            col = darkenArgb(col, 0.48)
                        }
                        col
                    }
                }

                // Chunk grid lines
                val onChunkEdgeX = floorMod(blockX, 16) == 0
                val onChunkEdgeZ = floorMod(blockZ, 16) == 0
                if (onChunkEdgeX || onChunkEdgeZ) {
                    val isOriginAxis = blockX == 0 || blockZ == 0
                    val gridColor = if (isOriginAxis) 0xFFEFE6C8.toInt() else 0xFF151824.toInt()
                    val gridAlpha = if (isOriginAxis) 0.40 else 0.24
                    argb = blendArgb(argb, gridColor, gridAlpha)
                }

                pixels[py * size + px] = argb
            }
        }

        // Stamps overlay
        for (stamp in hMap.stamps) {
            val sx = ((stamp.cx - minBlockX) / totalBlocks) * size
            val sz = ((stamp.cz - minBlockZ) / totalBlocks) * size
            val sr = (stamp.radius / totalBlocks) * size
            if (sx + sr < 0 || sx - sr >= size || sz + sr < 0 || sz - sr >= size) continue
            val ringArgb = if (stamp.mode == StampMode.ADD) 0xFFFFC15E.toInt() else 0xFF8BE9FD.toInt()
            val steps = (sr * 6.0).roundToInt().coerceIn(24, 180)
            for (i in 0 until steps step 2) {
                val angle = (2.0 * Math.PI * i) / steps
                val rx = (sx + cos(angle) * sr).roundToInt()
                val rz = (sz + sin(angle) * sr).roundToInt()
                if (rx in 1 until (size - 1) && rz in 1 until (size - 1)) {
                    pixels[rz * size + rx] = blendArgb(pixels[rz * size + rx], ringArgb, 0.72)
                }
            }
        }

        drawSpawnChunkOverlay(pixels, size, minBlockX, minBlockZ, totalBlocks, 0xFF62E6B8.toInt())
        drawRadiusRingBorders(pixels, size, safeRadius, builtRadius)
        return pixels
    }

    private fun drawRadiusRingBorders(
        pixels: IntArray,
        size: Int,
        targetRadius: Int,
        builtRadius: Int,
    ) {
        val chunksAcross = 2 * targetRadius + 1
        // Golden outer target perimeter
        drawRectOutline(pixels, size, 0, 0, size - 1, size - 1, 0xFFE8B84A.toInt())
        // Cyan built-chunk boundary inside when expanding (0 <= builtRadius < targetRadius)
        if (builtRadius in 0 until targetRadius) {
            val bStartChunk = targetRadius - builtRadius
            val bEndChunk = targetRadius + builtRadius + 1
            val x0 = ((bStartChunk.toDouble() / chunksAcross) * size).roundToInt().coerceIn(1, size - 2)
            val y0 = x0
            val x1 = (((bEndChunk.toDouble() / chunksAcross) * size).roundToInt() - 1).coerceIn(x0 + 1, size - 2)
            val y1 = x1
            drawRectOutline(pixels, size, x0, y0, x1, y1, 0xFF56E8FF.toInt())
        }
    }

    private fun drawRectOutline(pixels: IntArray, size: Int, x0: Int, y0: Int, x1: Int, y1: Int, argb: Int) {
        for (x in x0..x1) {
            pixels[y0 * size + x] = argb
            pixels[y1 * size + x] = argb
        }
        for (y in y0..y1) {
            pixels[y * size + x0] = argb
            pixels[y * size + x1] = argb
        }
    }

    /**
     * Cached dossier summary (`computeBiomeBreakdown` + 9×9 elevation range) keyed by
     * `(bp.cacheKey(), builtRadius, targetRadius)` so GUI rendering and hover tooltips never
     * resample fBm on every frame.
     */
    fun getOrComputeDossierStats(
        bp: RealmBlueprint,
        builtRadius: Int,
        targetRadius: Int,
    ): KeystoneDossierStats {
        val safeTarget = targetRadius.coerceIn(0, 8)
        val key = "stats:${bp.cacheKey()}:$builtRadius:$safeTarget"
        statsCache[key]?.let { return it }

        val breakdown = computeBiomeBreakdown(bp, builtRadius, safeTarget)
        val hMap = bp.heightMap
        var lo = 0
        var hi = 0
        if (!bp.isVoid && hMap != null) {
            var minVal = Int.MAX_VALUE
            var maxVal = Int.MIN_VALUE
            val minB = -safeTarget * 16
            val spanB = (2 * safeTarget + 1) * 16
            for (gz in 0..8) {
                val wz = minB + (gz / 8.0) * spanB
                for (gx in 0..8) {
                    val wx = minB + (gx / 8.0) * spanB
                    val yv = hMap.sampleForChannel(wx, wz, NoiseChannel.HEIGHT).roundToInt()
                    if (yv < minVal) minVal = yv
                    if (yv > maxVal) maxVal = yv
                }
            }
            lo = minVal
            hi = maxVal
        }
        val built = KeystoneDossierStats(breakdown, lo, hi)
        statsCache[key] = built
        return built
    }

    fun getOrComputeBiomeBreakdown(
        bp: RealmBlueprint,
        builtRadius: Int,
        targetRadius: Int,
    ): List<Pair<SealedBiomeEntry, Float>> =
        getOrComputeDossierStats(bp, builtRadius, targetRadius).breakdown

    /**
     * Pure-JVM helper calculating each sealed biome's percentage share across the target
     * (or pending expansion) chunks using the exact same 2x2 sub-chunk climate sampling.
     */
    fun computeBiomeBreakdown(
        bp: RealmBlueprint,
        builtRadius: Int,
        targetRadius: Int,
    ): List<Pair<SealedBiomeEntry, Float>> {
        val biomes = bp.biomes
        if (biomes.isEmpty()) return emptyList()
        if (biomes.size == 1) {
            return listOf(biomes[0] to 100f)
        }
        val safeTarget = targetRadius.coerceIn(0, 8)
        val startRing = if (builtRadius in 0 until safeTarget) builtRadius + 1 else 0
        val hits = IntArray(biomes.size)
        val offsets = doubleArrayOf(4.0, 12.0)
        for (r in startRing..safeTarget) {
            for (cx in -r..r) {
                for (cz in -r..r) {
                    if (max(abs(cx), abs(cz)) != r) continue
                    val baseX = (cx shl 4).toDouble()
                    val baseZ = (cz shl 4).toDouble()
                    for (ox in offsets) {
                        for (oz in offsets) {
                            val idx = bp.sampleBiomeIndexAt(baseX + ox, baseZ + oz)
                            if (idx in hits.indices) hits[idx]++
                        }
                    }
                }
            }
        }
        val total = hits.sum().coerceAtLeast(1)
        return biomes.indices
            .map { idx -> idx to (hits[idx].toFloat() * 100f / total.toFloat()) }
            .sortedWith(compareByDescending<Pair<Int, Float>> { it.second }.thenBy { it.first })
            .map { (idx, pct) -> biomes[idx] to pct }
    }

    private fun drawVoidChunkMapPixels(
        pixels: IntArray,
        size: Int,
        chunksAcross: Int,
        minBlockX: Int,
        minBlockZ: Int,
        totalBlocks: Int,
        bp: RealmBlueprint,
        firstBiomeColors: BiomeSpiritSpec.DisplayColors?,
    ) {
        val baseSky = if (firstBiomeColors != null) {
            darkenArgb((0xFF shl 24) or firstBiomeColors.skyRgb, 0.34)
        } else {
            when (bp.effectiveSkyPreset()) {
                RealmSkyPreset.CYCLE, RealmSkyPreset.DAY -> 0xFF1F385C.toInt()
                RealmSkyPreset.TWILIGHT -> 0xFF151930.toInt()
                RealmSkyPreset.NIGHT -> 0xFF0A0D1A.toInt()
                RealmSkyPreset.END -> 0xFF1A102B.toInt()
                RealmSkyPreset.NETHER -> 0xFF2B1014.toInt()
            }
        }
        val starTint = if (firstBiomeColors != null) {
            brightenArgb((0xFF shl 24) or firstBiomeColors.fogRgb, 0.35)
        } else {
            0xFFD8B4FE.toInt()
        }

        for (py in 0 until size) {
            val wz = minBlockZ + py * (totalBlocks.toDouble() / size.toDouble())
            val blockZ = floor(wz).toInt()
            val ny = (py.toDouble() / size) - 0.5
            for (px in 0 until size) {
                val wx = minBlockX + px * (totalBlocks.toDouble() / size.toDouble())
                val blockX = floor(wx).toInt()
                val nx = (px.toDouble() / size) - 0.5
                val radial = (1.0 - (nx * nx + ny * ny) * 1.4).coerceIn(0.65, 1.15)
                var argb = scaleArgb(baseSky, radial)

                val h = hashBlock(blockX, blockZ) and 0xFF
                if (h < 3) {
                    argb = blendArgb(argb, starTint, if (h == 0) 0.9 else 0.55)
                }

                val onChunkEdgeX = floorMod(blockX, 16) == 0
                val onChunkEdgeZ = floorMod(blockZ, 16) == 0
                if (onChunkEdgeX || onChunkEdgeZ) {
                    val isOriginAxis = blockX == 0 || blockZ == 0
                    val gridCol = if (isOriginAxis) 0xFFB894FF.toInt() else 0xFF4B3D78.toInt()
                    argb = blendArgb(argb, gridCol, if (isOriginAxis) 0.55 else 0.34)
                }
                pixels[py * size + px] = argb
            }
        }

        // Miniature 3x3 spawn landing pad preview right around (0, 0)
        val originPx = (((0.0 - minBlockX) / totalBlocks) * size).roundToInt()
        val originPy = (((0.0 - minBlockZ) / totalBlocks) * size).roundToInt()
        val padColor = firstBiomeColors?.let { (0xFF shl 24) or it.surfaceRgb } ?: 0xFFA78BFA.toInt()
        for (dy in -2..2) {
            for (dx in -2..2) {
                val x = originPx + dx
                val y = originPy + dy
                if (x in 1 until (size - 1) && y in 1 until (size - 1)) {
                    pixels[y * size + x] = if (abs(dx) == 2 || abs(dy) == 2) darkenArgb(padColor, 0.72) else padColor
                }
            }
        }

        drawSpawnChunkOverlay(pixels, size, minBlockX, minBlockZ, totalBlocks, 0xFF90F0D0.toInt())
    }

    private fun drawSpawnChunkOverlay(
        pixels: IntArray,
        size: Int,
        minBlockX: Int,
        minBlockZ: Int,
        totalBlocks: Int,
        accentArgb: Int,
    ) {
        val c0x = (((0.0 - minBlockX) / totalBlocks) * size).roundToInt().coerceIn(0, size - 1)
        val c0z = (((0.0 - minBlockZ) / totalBlocks) * size).roundToInt().coerceIn(0, size - 1)
        val c1x = (((16.0 - minBlockX) / totalBlocks) * size).roundToInt().coerceIn(0, size - 1)
        val c1z = (((16.0 - minBlockZ) / totalBlocks) * size).roundToInt().coerceIn(0, size - 1)

        // Subtle highlighted perimeter around initial spawn chunk (0, 0)
        for (x in c0x..c1x) {
            if (x in 0 until size) {
                if (c0z in 0 until size) pixels[c0z * size + x] = blendArgb(pixels[c0z * size + x], accentArgb, 0.52)
                if (c1z in 0 until size) pixels[c1z * size + x] = blendArgb(pixels[c1z * size + x], accentArgb, 0.52)
            }
        }
        for (y in c0z..c1z) {
            if (y in 0 until size) {
                if (c0x in 0 until size) pixels[y * size + c0x] = blendArgb(pixels[y * size + c0x], accentArgb, 0.52)
                if (c1x in 0 until size) pixels[y * size + c1x] = blendArgb(pixels[y * size + c1x], accentArgb, 0.52)
            }
        }

        // Crisp vanilla-map style spawn pointer diamond at world (0, 0)
        val outline = 0xFF141824.toInt()
        val pinFill = 0xFFFFFFFF.toInt()
        val pinCore = 0xFF62E6B8.toInt()
        for (dy in -2..2) {
            for (dx in -2..2) {
                val dist = abs(dx) + abs(dy)
                val x = c0x + dx
                val y = c0z + dy
                if (x !in 0 until size || y !in 0 until size) continue
                when (dist) {
                    0 -> pixels[y * size + x] = pinCore
                    1 -> pixels[y * size + x] = pinFill
                    2 -> pixels[y * size + x] = outline
                }
            }
        }
    }

    private fun applyVegetationSpeckle(
        surfaceArgb: Int,
        spirit: BiomeSpiritSpec,
        colors: BiomeSpiritSpec.DisplayColors,
        bx: Int,
        bz: Int,
    ): Int {
        val veg = spirit.effectiveVegetationPreset()
        if (veg == BiomeVegetationPreset.NONE) return surfaceArgb
        // Cluster hash in 3x3 / 2x2 canopy patches so trees read naturally on a 1px/block map
        val cx = bx shr 1
        val cz = bz shr 1
        val patchHash = hashBlock(cx, cz) and 0xFF
        val fineHash = hashBlock(bx, bz) and 0xFF
        val foliageArgb = (0xFF shl 24) or colors.foliageRgb
        return when (veg) {
            BiomeVegetationPreset.CHERRY_GROVE ->
                if (patchHash < 34) blendArgb(surfaceArgb, 0xFFF5A9CE.toInt(), 0.78) else surfaceArgb
            BiomeVegetationPreset.MUSHROOM_ISLAND ->
                when {
                    patchHash < 18 -> 0xFFC93B3B.toInt()
                    patchHash in 18..29 -> 0xFF8C6649.toInt()
                    else -> surfaceArgb
                }
            BiomeVegetationPreset.AMETHYST_CRYSTALS ->
                if (fineHash < 20) 0xFFC084FC.toInt() else surfaceArgb
            BiomeVegetationPreset.CRIMSON_FUNGUS ->
                if (patchHash < 32) 0xFFB02236.toInt() else if (fineHash < 6) 0xFFFFC966.toInt() else surfaceArgb
            BiomeVegetationPreset.WARPED_FUNGUS ->
                if (patchHash < 32) 0xFF149C88.toInt() else if (fineHash < 6) 0xFFFFC966.toInt() else surfaceArgb
            BiomeVegetationPreset.DESERT_CACTUS ->
                if (fineHash < 10) 0xFF3E8C44.toInt() else surfaceArgb
            BiomeVegetationPreset.FLOWER_MEADOW ->
                when {
                    fineHash < 6 -> 0xFFFF7AA2.toInt()
                    fineHash in 6..11 -> 0xFFF7D154.toInt()
                    fineHash in 12..16 -> 0xFF70B5FF.toInt()
                    else -> surfaceArgb
                }
            BiomeVegetationPreset.BAMBOO ->
                if (fineHash < 38) blendArgb(surfaceArgb, 0xFF66B838.toInt(), 0.70) else surfaceArgb
            BiomeVegetationPreset.SPRUCE_TAIGA ->
                if (patchHash < 42) darkenArgb(foliageArgb, 0.72) else surfaceArgb
            BiomeVegetationPreset.JUNGLE ->
                if (patchHash < 56) darkenArgb(foliageArgb, 0.85) else surfaceArgb
            BiomeVegetationPreset.SWAMP_REEDS ->
                if (patchHash < 32) darkenArgb(foliageArgb, 0.78) else surfaceArgb
            BiomeVegetationPreset.BIRCH_FOREST ->
                if (patchHash < 34) brightenArgb(foliageArgb, 0.12) else surfaceArgb
            BiomeVegetationPreset.OAK_FOREST, BiomeVegetationPreset.INHERIT ->
                if (patchHash < 34) darkenArgb(foliageArgb, 0.86) else surfaceArgb
            BiomeVegetationPreset.NONE -> surfaceArgb
        }
    }

    private fun classifyVoidTerrainMapColor(
        h: Double,
        seaLevel: Int,
        isDry: Boolean,
    ): Int {
        val refLevel = if (isDry) 63 else seaLevel
        return when {
            h > refLevel + 52.0 -> 0xFFC8C4DC.toInt()
            h > refLevel + 32.0 -> 0xFF9892B0.toInt()
            h > refLevel + 10.0 -> 0xFF7B7494.toInt()
            h > refLevel - 6.0 -> 0xFF66607C.toInt()
            else -> 0xFF3A354E.toInt()
        }
    }

    private fun hashBlock(x: Int, z: Int): Int {
        var h = x * 374761393 xor z * 668265263
        h = (h xor (h ushr 13)) * 1274126177
        return h xor (h ushr 16)
    }

    private fun floorMod(v: Int, m: Int): Int {
        val r = v % m
        return if (r < 0) r + m else r
    }

    private fun sampleChannelColor(
        channel: NoiseChannel?,
        isHeightLike: Boolean,
        t: Double,
    ): Int {
        if (channel == NoiseChannel.HEIGHT || (channel == null && isHeightLike)) {
            return rampArgb(
                t,
                intArrayOf(
                    0xFF102A54.toInt(),
                    0xFF2878B8.toInt(),
                    0xFF4CA64C.toInt(),
                    0xFFC9B458.toInt(),
                    0xFF9E6B47.toInt(),
                    0xFFF4F6FA.toInt(),
                ),
            )
        }
        return when (channel) {
            NoiseChannel.TEMPERATURE -> rampArgb(
                t,
                intArrayOf(
                    0xFF2B59C3.toInt(),
                    0xFF6DD5FA.toInt(),
                    0xFFF5F7FA.toInt(),
                    0xFFF7B733.toInt(),
                    0xFFDC2F2F.toInt(),
                ),
            )
            NoiseChannel.HUMIDITY -> rampArgb(
                t,
                intArrayOf(
                    0xFFD4A373.toInt(),
                    0xFFE9C46A.toInt(),
                    0xFF6AB04C.toInt(),
                    0xFF1ABC9C.toInt(),
                ),
            )
            else -> rampArgb(
                t,
                intArrayOf(
                    0xFF23254A.toInt(),
                    0xFF3E64FF.toInt(),
                    0xFF5EDFFF.toInt(),
                    0xFFF8E16C.toInt(),
                ),
            )
        }
    }

    private fun rampArgb(t: Double, stops: IntArray): Int {
        val clamped = t.coerceIn(0.0, 1.0)
        val scaled = clamped * (stops.size - 1)
        val idx = floor(scaled).toInt().coerceIn(0, stops.size - 2)
        val frac = scaled - idx
        return lerpArgb(stops[idx], stops[idx + 1], frac)
    }

    private fun lerpArgb(a: Int, b: Int, t: Double): Int {
        val ft = t.coerceIn(0.0, 1.0)
        val ar = (a ushr 16) and 0xFF
        val ag = (a ushr 8) and 0xFF
        val ab = a and 0xFF
        val br = (b ushr 16) and 0xFF
        val bg = (b ushr 8) and 0xFF
        val bb = b and 0xFF
        val r = (ar + (br - ar) * ft).roundToInt().coerceIn(0, 255)
        val g = (ag + (bg - ag) * ft).roundToInt().coerceIn(0, 255)
        val bl = (ab + (bb - ab) * ft).roundToInt().coerceIn(0, 255)
        return (0xFF shl 24) or (r shl 16) or (g shl 8) or bl
    }

    private fun blendArgb(a: Int, b: Int, factor: Double): Int = lerpArgb(a, b, factor)

    private fun darkenArgb(a: Int, factor: Double): Int = scaleArgb(a, factor)

    private fun brightenArgb(a: Int, towardWhite: Double): Int {
        val ar = (a ushr 16) and 0xFF
        val ag = (a ushr 8) and 0xFF
        val ab = a and 0xFF
        val r = (ar + (255 - ar) * towardWhite).roundToInt().coerceIn(0, 255)
        val g = (ag + (255 - ag) * towardWhite).roundToInt().coerceIn(0, 255)
        val b = (ab + (255 - ab) * towardWhite).roundToInt().coerceIn(0, 255)
        return (0xFF shl 24) or (r shl 16) or (g shl 8) or b
    }

    private fun scaleArgb(a: Int, factor: Double): Int {
        val r = (((a ushr 16) and 0xFF) * factor).roundToInt().coerceIn(0, 255)
        val g = (((a ushr 8) and 0xFF) * factor).roundToInt().coerceIn(0, 255)
        val b = ((a and 0xFF) * factor).roundToInt().coerceIn(0, 255)
        return (0xFF shl 24) or (r shl 16) or (g shl 8) or b
    }

    private fun argbToAbgr(argb: Int): Int {
        val a = (argb ushr 24) and 0xFF
        val r = (argb ushr 16) and 0xFF
        val g = (argb ushr 8) and 0xFF
        val b = argb and 0xFF
        return (a shl 24) or (b shl 16) or (g shl 8) or r
    }

    private fun registerTexture(image: NativeImage): CachedTexture {
        val width = image.width
        val height = image.height
        val dyn = DynamicTexture(image)
        dyn.setFilter(false, false)
        val id = Minecraft.getInstance().textureManager.register("miehex_noise_preview", dyn)
        return CachedTexture(id, dyn, width, height)
    }
}

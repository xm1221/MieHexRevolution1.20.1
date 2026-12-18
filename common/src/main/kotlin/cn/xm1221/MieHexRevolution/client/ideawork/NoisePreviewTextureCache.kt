package cn.xm1221.MieHexRevolution.client.ideawork

import cn.xm1221.MieHexRevolution.ideawork.noise.NoiseChannel
import cn.xm1221.MieHexRevolution.ideawork.noise.NoiseMap
import cn.xm1221.MieHexRevolution.ideawork.noise.RealmBlueprint
import cn.xm1221.MieHexRevolution.ideawork.noise.RealmSkyPreset
import cn.xm1221.MieHexRevolution.ideawork.noise.StampMode
import cn.xm1221.MieHexRevolution.item.BiomeSpiritSpec
import com.mojang.blaze3d.platform.NativeImage
import net.minecraft.client.Minecraft
import net.minecraft.client.renderer.texture.DynamicTexture
import net.minecraft.resources.ResourceLocation
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Client-side LRU cache of [DynamicTexture] thumbnails for [NoiseMap] and [RealmBlueprint]
 * tooltips and Inline glyphs. Noise sampling runs only on cache miss.
 */
object NoisePreviewTextureCache {
    data class CachedTexture(
        val textureId: ResourceLocation,
        val texture: DynamicTexture,
        val width: Int,
        val height: Int,
    )

    private const val MAX_ENTRIES = 48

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
        val key = "bp:${bp.cacheKey()}"
        cache[key]?.let { return it }
        val built = buildBlueprintTexture(bp)
        cache[key] = built
        return built
    }

    /**
     * Pure-JVM ARGB pixel renderer for a 48x48 [NoiseMap] preview with adaptive contrast stretching
     * across observed min/max, contour bands, Stamp circles, and bottom gradient legend bar.
     */
    fun renderNoiseMapPixels(map: NoiseMap, size: Int = 48): IntArray {
        val pixels = IntArray(size * size) { 0xFF141824.toInt() }
        val (centerX, centerZ) = map.previewCenter()
        val maxStampR = map.stamps.maxOfOrNull { it.radius } ?: 0.0
        val span = max(map.wavelength * 4.0, maxStampR * 3.0).coerceIn(128.0, 2048.0)
        val halfSpan = span * 0.5
        val plotSize = size - 4 // 1px border + 3px bottom legend bar

        val isHeightLike = map.channelHint == NoiseChannel.HEIGHT ||
            (map.channelHint == null && map.maxVal > 4.0)
        val clampMin = map.channelHint?.minPhysical ?: if (isHeightLike) -64.0 else -2.0
        val clampMax = map.channelHint?.maxPhysical ?: if (isHeightLike) 319.0 else 2.0

        val values = DoubleArray(plotSize * plotSize)
        var vMinObserved = Double.POSITIVE_INFINITY
        var vMaxObserved = Double.NEGATIVE_INFINITY
        for (py in 0 until plotSize) {
            val wz = centerZ - halfSpan + (py + 0.5) / plotSize * span
            for (px in 0 until plotSize) {
                val wx = centerX - halfSpan + (px + 0.5) / plotSize * span
                val v = map.sample(wx, wz, clampMin, clampMax)
                values[py * plotSize + px] = v
                if (v < vMinObserved) vMinObserved = v
                if (v > vMaxObserved) vMaxObserved = v
            }
        }

        val obsSpan = vMaxObserved - vMinObserved
        val baseSpan = map.maxVal - map.minVal
        val hasSeaLine = isHeightLike && 63.0 in vMinObserved..vMaxObserved
        val contourStep = if (obsSpan > 1e-6) obsSpan / 8.0 else 0.0

        for (py in 0 until plotSize) {
            for (px in 0 until plotSize) {
                val v = values[py * plotSize + px]
                val t = when {
                    obsSpan > 1e-6 -> ((v - vMinObserved) / obsSpan).coerceIn(0.0, 1.0)
                    baseSpan > 1e-6 -> ((v - map.minVal) / baseSpan).coerceIn(0.0, 1.0)
                    else -> 0.5
                }
                var argb = sampleChannelColor(map.channelHint, isHeightLike, t)

                if (hasSeaLine && abs(v - 63.0) < max(0.75, obsSpan * 0.015)) {
                    argb = blendArgb(argb, 0xFF7BE8FF.toInt(), 0.65)
                } else if (contourStep > 1e-6) {
                    val mod = (((v - vMinObserved) % contourStep) + contourStep) % contourStep
                    if (mod < contourStep * 0.08) {
                        argb = darkenArgb(argb, 0.80)
                    }
                }
                pixels[(py + 1) * size + (px + 1)] = argb
            }
        }

        // Overlay NoiseStamp circles and centers
        for (stamp in map.stamps) {
            val sx = ((stamp.cx - (centerX - halfSpan)) / span) * plotSize + 1.0
            val sz = ((stamp.cz - (centerZ - halfSpan)) / span) * plotSize + 1.0
            val sr = (stamp.radius / span) * plotSize
            val ringArgb = if (stamp.mode == StampMode.ADD) 0xFFFFB74D.toInt() else 0xFFFFFFFF.toInt()
            val centerArgb = if (stamp.mode == StampMode.ADD) 0xFFFF5252.toInt() else 0xFF55FFFF.toInt()

            val steps = (sr * 8.0).roundToInt().coerceIn(24, 160)
            for (i in 0 until steps) {
                val angle = (2.0 * Math.PI * i) / steps
                val px = (sx + cos(angle) * sr).roundToInt()
                val py = (sz + sin(angle) * sr).roundToInt()
                if (px in 1..plotSize && py in 1..plotSize) {
                    pixels[py * size + px] = ringArgb
                }
            }
            val cxPx = sx.roundToInt()
            val czPx = sz.roundToInt()
            if (cxPx in 1..plotSize && czPx in 1..plotSize) {
                pixels[czPx * size + cxPx] = centerArgb
            }
        }

        // Bottom 2px value ramp legend bar
        for (px in 1..plotSize) {
            val t = (px - 1).toDouble() / max(1, plotSize - 1)
            val argb = sampleChannelColor(map.channelHint, isHeightLike, t)
            pixels[(size - 3) * size + px] = argb
            pixels[(size - 2) * size + px] = argb
        }

        return pixels
    }

    private fun buildBlueprintTexture(bp: RealmBlueprint): CachedTexture {
        val size = 64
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
     * Pure-JVM ARGB pixel renderer for a 64x64 isometric [RealmBlueprint] thumbnail, supporting
     * sealed custom/existing biome colors for sky, water, and terrain columns.
     */
    fun renderBlueprintPixels(
        bp: RealmBlueprint,
        size: Int = 64,
        colorResolver: (BiomeSpiritSpec) -> BiomeSpiritSpec.DisplayColors = { it.resolveDisplayColors() },
    ): IntArray {
        val pixels = IntArray(size * size)
        val firstBiomeColors = bp.biomes.firstOrNull()?.let { colorResolver(it.spirit) }
        val skyBgArgb = if (firstBiomeColors != null) {
            darkenArgb((0xFF shl 24) or firstBiomeColors.skyRgb, 0.52)
        } else {
            when (bp.skyPreset) {
                RealmSkyPreset.DAY -> 0xFF2A4A70.toInt()
                RealmSkyPreset.TWILIGHT, null -> 0xFF1A1E36.toInt()
                RealmSkyPreset.NIGHT -> 0xFF0A0D18.toInt()
                RealmSkyPreset.END -> 0xFF1D122C.toInt()
                RealmSkyPreset.NETHER -> 0xFF2E1212.toInt()
            }
        }
        pixels.fill(skyBgArgb)

        val hMap = bp.heightMap
        if (bp.isVoid || hMap == null) {
            drawVoidPreviewPixels(pixels, size)
            drawBorderPixels(pixels, size, 0xFF6B4FBB.toInt())
            return pixels
        }

        val resolvedEntries = bp.biomes.map { it to colorResolver(it.spirit) }
        val grid = 28
        val (centerX, centerZ) = bp.previewCenter()
        val span = (hMap.wavelength * 2.5).coerceIn(112.0, 1024.0)
        val halfSpan = span * 0.5
        val tMap = bp.channels[NoiseChannel.TEMPERATURE]
        val mMap = bp.channels[NoiseChannel.HUMIDITY]
        val cMap = bp.channels[NoiseChannel.CONTINENTS]
        val isDry = bp.seaLevel <= -64

        val minH = if (isDry) hMap.minVal else min(hMap.minVal, bp.seaLevel.toDouble() - 12.0)
        val maxH = if (isDry) max(hMap.maxVal, hMap.minVal + 8.0) else max(hMap.maxVal, bp.seaLevel.toDouble() + 24.0)
        val hSpan = (maxH - minH).takeIf { it > 1e-4 } ?: 1.0
        val seaPx = if (isDry) 0 else (((bp.seaLevel - minH) / hSpan) * 20.0).roundToInt().coerceIn(2, 22)

        for (gz in 0 until grid) {
            val wz = centerZ - halfSpan + (gz + 0.5) / grid * span
            for (gx in 0 until grid) {
                val wx = centerX - halfSpan + (gx + 0.5) / grid * span
                val h = hMap.sampleForChannel(wx, wz, NoiseChannel.HEIGHT)
                val temp = tMap?.sampleForChannel(wx, wz, NoiseChannel.TEMPERATURE) ?: 0.0
                val hum = mMap?.sampleForChannel(wx, wz, NoiseChannel.HUMIDITY) ?: 0.0
                val cont = cMap?.sampleForChannel(wx, wz, NoiseChannel.CONTINENTS) ?: 0.0

                val hNorm = ((h - minH) / hSpan).coerceIn(0.0, 1.0)
                val colH = (hNorm * 22.0).roundToInt().coerceIn(2, 24)
                val isUnderwater = !isDry && h < bp.seaLevel.toDouble()

                val matchedBiome = pickSealedBiomeColors(resolvedEntries, temp, hum, cont)
                val baseTopColor = if (matchedBiome != null) {
                    (0xFF shl 24) or matchedBiome.surfaceRgb
                } else {
                    classifyBiomePreviewColor(h, bp.seaLevel, isDry, temp, hum)
                }
                val sideColor = darkenArgb(baseTopColor, 0.72)

                val isoX = size / 2 + (gx - gz)
                val isoBaseY = 22 + (gx + gz) / 2 + 12

                val drawH = if (isDry) colH else max(colH, seaPx)
                val topY = (isoBaseY - drawH).coerceIn(2, size - 4)
                val bottomY = isoBaseY.coerceIn(topY + 1, size - 2)

                val waterTopArgb = matchedBiome?.let { (0xFF shl 24) or it.waterRgb } ?: 0xFF2874C8.toInt()
                val waterSideArgb = darkenArgb(waterTopArgb, 0.70)
                val topArgb = if (isUnderwater) {
                    blendArgb(baseTopColor, waterTopArgb, 0.72)
                } else {
                    baseTopColor
                }
                val sideArgb = if (isUnderwater) waterSideArgb else sideColor

                for (py in (topY + 1) until bottomY) {
                    if (isoX in 1 until (size - 1)) {
                        pixels[py * size + isoX] = sideArgb
                    }
                    if ((isoX - 1) in 1 until (size - 1)) {
                        pixels[py * size + (isoX - 1)] = sideArgb
                    }
                }
                if (isoX in 1 until (size - 1)) {
                    pixels[topY * size + isoX] = topArgb
                }
                if ((isoX - 1) in 1 until (size - 1)) {
                    pixels[topY * size + (isoX - 1)] = topArgb
                }
            }
        }

        drawBorderPixels(pixels, size, 0xFF4C3C78.toInt())
        return pixels
    }

    private fun pickSealedBiomeColors(
        entries: List<Pair<cn.xm1221.MieHexRevolution.ideawork.noise.SealedBiomeEntry, BiomeSpiritSpec.DisplayColors>>,
        temp: Double,
        hum: Double,
        cont: Double,
    ): BiomeSpiritSpec.DisplayColors? {
        if (entries.isEmpty()) return null
        if (entries.size == 1) return entries[0].second
        var best = entries[0].second
        var bestDist = Double.POSITIVE_INFINITY
        for ((entry, colors) in entries) {
            val anchor = entry.climateAnchor
            val dist = if (anchor == null) {
                0.0
            } else {
                val dt = anchor.first - temp
                val dm = anchor.second - hum
                val dc = anchor.third - cont
                dt * dt + dm * dm + dc * dc
            }
            if (dist < bestDist) {
                bestDist = dist
                best = colors
            }
        }
        return best
    }

    private fun drawVoidPreviewPixels(pixels: IntArray, size: Int) {
        val mid = size / 2
        for (y in 2 until size - 2) {
            for (x in 2 until size - 2) {
                val h = ((x * 73856093) xor (y * 19349663)) and 0xFF
                if (h < 4) {
                    pixels[y * size + x] = 0xFFB388FF.toInt()
                }
            }
        }
        val diamondR = 14
        for (dy in -diamondR..diamondR) {
            for (dx in -diamondR..diamondR) {
                val dist = abs(dx) + abs(dy)
                if (dist == diamondR || dist == diamondR - 1) {
                    pixels[(mid + dy) * size + (mid + dx)] = 0xFF62E6B8.toInt()
                } else if (dist < 4) {
                    pixels[(mid + dy) * size + (mid + dx)] = 0xFFE0B3FF.toInt()
                }
            }
        }
    }

    private fun drawBorderPixels(pixels: IntArray, size: Int, borderArgb: Int) {
        for (i in 0 until size) {
            pixels[i] = borderArgb
            pixels[(size - 1) * size + i] = borderArgb
            pixels[i * size] = borderArgb
            pixels[i * size + (size - 1)] = borderArgb
        }
    }

    private fun classifyBiomePreviewColor(
        h: Double,
        seaLevel: Int,
        isDry: Boolean,
        temp: Double,
        hum: Double,
    ): Int {
        if (!isDry) {
            if (h < seaLevel - 8.0) return 0xFF1D4E89.toInt()
            if (h < seaLevel.toDouble()) return 0xFF2B6CB0.toInt()
        }
        val refLevel = if (isDry) 63 else seaLevel
        if (h > refLevel + 52.0) return if (temp < 0.1) 0xFFF1F5F9.toInt() else 0xFF94A3B8.toInt()
        if (temp < -0.45) return 0xFFE2E8F0.toInt()
        if (temp > 0.45 && hum < -0.15) return 0xFFE9C46A.toInt()
        if (temp > 0.25 && hum > 0.2) return 0xFF2A9D8F.toInt()
        if (hum > 0.1) return 0xFF4CAF50.toInt()
        return 0xFF8AB17D.toInt()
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

    private fun darkenArgb(a: Int, factor: Double): Int {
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

package cn.xm1221.MieHexRevolution.client.ideawork

import cn.xm1221.MieHexRevolution.Miehex_revolution
import com.mojang.blaze3d.platform.NativeImage
import net.minecraft.client.Minecraft
import net.minecraft.client.renderer.texture.DynamicTexture
import net.minecraft.resources.ResourceLocation
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.sin

/**
 * Procedural cosmic nebula & dimensional lensing texture generator for the Idea Realm Spatial Rift
 * (replaces vanilla `RenderType.endPortal()` with bespoke realm-tinted nebula depths, stars, and
 * counter-rotating energy filaments).
 */
object RealmRiftTextureCache {
    private const val TEX_SIZE = 128
    private const val MAX_ENTRIES = 24

    data class RiftTextures(
        val nebulaCoreId: ResourceLocation,
        val nebulaCoreTex: DynamicTexture,
        val swirlVeilId: ResourceLocation,
        val swirlVeilTex: DynamicTexture,
    )

    private val cache = object : LinkedHashMap<String, RiftTextures>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, RiftTextures>?): Boolean {
            if (size <= MAX_ENTRIES || eldest == null) return false
            releaseEntry(eldest.value)
            return true
        }
    }

    fun clear() {
        for (entry in cache.values) {
            releaseEntry(entry)
        }
        cache.clear()
    }

    private fun releaseEntry(entry: RiftTextures) {
        val tm = Minecraft.getInstance().textureManager
        runCatching { tm.release(entry.nebulaCoreId) }
        runCatching { entry.nebulaCoreTex.close() }
        runCatching { tm.release(entry.swirlVeilId) }
        runCatching { entry.swirlVeilTex.close() }
    }

    fun getOrCreate(primaryRgb: Int, secondaryRgb: Int, isReturnGate: Boolean): RiftTextures {
        val p = primaryRgb and 0xFFFFFF
        val s = secondaryRgb and 0xFFFFFF
        val key = "${Integer.toHexString(p)}:${Integer.toHexString(s)}:$isReturnGate"
        cache[key]?.let { return it }

        val coreImg = buildNebulaCoreImage(p, s, isReturnGate)
        val veilImg = buildSwirlVeilImage(p, s, isReturnGate)
        val tm = Minecraft.getInstance().textureManager
        val coreTex = DynamicTexture(coreImg)
        val veilTex = DynamicTexture(veilImg)
        val tag = "${Miehex_revolution.MODID}_rift_${key.hashCode().toUInt().toString(16)}"
        val coreId = tm.register("${tag}_core", coreTex)
        val veilId = tm.register("${tag}_veil", veilTex)
        val entry = RiftTextures(coreId, coreTex, veilId, veilTex)
        cache[key] = entry
        return entry
    }

    private fun buildNebulaCoreImage(primaryRgb: Int, secondaryRgb: Int, isReturnGate: Boolean): NativeImage {
        val img = NativeImage(TEX_SIZE, TEX_SIZE, false)
        val (pr, pg, pb) = unpackRgb(primaryRgb)
        val (sr, sg, sb) = unpackRgb(secondaryRgb)
        val deepR = if (isReturnGate) 0.02f else 0.03f
        val deepG = if (isReturnGate) 0.06f else 0.02f
        val deepB = if (isReturnGate) 0.12f else 0.08f
        val seed = (primaryRgb.toLong() * 31L) xor (secondaryRgb.toLong() * 131L) xor if (isReturnGate) 0x55AA11L else 0xA3C519L

        for (py in 0 until TEX_SIZE) {
            val v = py.toDouble() / TEX_SIZE.toDouble()
            for (px in 0 until TEX_SIZE) {
                val u = px.toDouble() / TEX_SIZE.toDouble()

                // Tileable domain-warped nebula clouds (periodic in [0, 1))
                val warpX = periodicFbm(u * 2.0, v * 2.0, 2.0, seed + 17L) * 0.18
                val warpY = periodicFbm(u * 2.0 + 3.1, v * 2.0 - 1.7, 2.0, seed + 53L) * 0.18
                val n1 = periodicFbm((u + warpX) * 3.0, (v + warpY) * 3.0, 3.0, seed)
                val n2 = periodicFbm((u - warpY) * 5.0, (v + warpX) * 5.0, 5.0, seed + 97L)
                val filament = (1.0 - kotlin.math.abs(n1 * 2.0 - 1.0)).pow(2.2).toFloat()
                val cloud = (n1 * 0.65 + n2 * 0.35).toFloat().coerceIn(0f, 1f)

                var r = deepR + pr * (cloud * 0.42f + filament * 0.38f) + sr * (filament * 0.24f)
                var g = deepG + pg * (cloud * 0.42f + filament * 0.38f) + sg * (filament * 0.24f)
                var b = deepB + pb * (cloud * 0.48f + filament * 0.40f) + sb * (filament * 0.28f)

                // Subtle arcane golden/white constellation dust & sharp stars
                val cellHash = hash2i(px, py, seed)
                val starVal = (cellHash and 0xFFFF) / 65535.0
                if (starVal > 0.992) {
                    val bright = ((starVal - 0.992) / 0.008).pow(0.6).toFloat()
                    val tint = if ((cellHash ushr 16) and 1 == 0) 0.85f else 1.0f
                    r = (r + bright * (0.65f + pr * 0.35f) * tint).coerceIn(0f, 1f)
                    g = (g + bright * (0.72f + pg * 0.28f) * tint).coerceIn(0f, 1f)
                    b = (b + bright * (0.85f + pb * 0.15f)).coerceIn(0f, 1f)
                } else if (starVal > 0.976 && filament > 0.35f) {
                    val dust = ((starVal - 0.976) / 0.016).toFloat() * 0.35f
                    r = (r + dust * (0.5f + sr * 0.5f)).coerceIn(0f, 1f)
                    g = (g + dust * (0.5f + sg * 0.5f)).coerceIn(0f, 1f)
                    b = (b + dust * (0.6f + sb * 0.4f)).coerceIn(0f, 1f)
                }

                img.setPixelRGBA(px, py, packAbgr(r, g, b, 1.0f))
            }
        }
        return img
    }

    private fun buildSwirlVeilImage(primaryRgb: Int, secondaryRgb: Int, isReturnGate: Boolean): NativeImage {
        val img = NativeImage(TEX_SIZE, TEX_SIZE, false)
        val (pr, pg, pb) = unpackRgb(primaryRgb)
        val (sr, sg, sb) = unpackRgb(secondaryRgb)
        val seed = (primaryRgb.toLong() * 59L) xor (secondaryRgb.toLong() * 197L)

        for (py in 0 until TEX_SIZE) {
            val ny = (py.toDouble() / TEX_SIZE.toDouble()) * 2.0 - 1.0
            for (px in 0 until TEX_SIZE) {
                val nx = (px.toDouble() / TEX_SIZE.toDouble()) * 2.0 - 1.0
                val dist = hypot(nx, ny).coerceIn(0.0, 1.414)
                val angle = atan2(ny, nx)

                // Gravitational spiral distortion streams + concentric lensing rings
                val spiralPhase = angle * 3.0 + dist * 9.5
                val arms = (0.5 + 0.5 * sin(spiralPhase)).pow(2.4)
                val ripple = (0.5 + 0.5 * cos(dist * 16.0 - angle * 2.0)).pow(3.0)
                val noise = periodicFbm(px / 48.0, py / 48.0, 3.0, seed)
                val radialWindow = (sin(dist.coerceIn(0.0, 1.0) * PI)).pow(0.75)

                val intensity = ((arms * 0.55 + ripple * 0.30 + noise * 0.25) * radialWindow).toFloat().coerceIn(0f, 1f)
                val edgeBoost = ((dist - 0.55) / 0.45).coerceIn(0.0, 1.0).toFloat()
                val mixT = (0.35f + 0.65f * edgeBoost).coerceIn(0f, 1f)

                var r = pr * (1f - mixT) + sr * mixT
                var g = pg * (1f - mixT) + sg * mixT
                var b = pb * (1f - mixT) + sb * mixT
                if (isReturnGate) {
                    r = (r * 0.7f + 0.25f).coerceIn(0f, 1f)
                    g = (g * 0.85f + 0.15f).coerceIn(0f, 1f)
                    b = (b * 0.9f + 0.10f).coerceIn(0f, 1f)
                }

                // Bright white-tinted filaments along spiral crests
                val crest = (arms * ripple * radialWindow).toFloat().coerceIn(0f, 1f)
                r = (r + crest * 0.55f).coerceIn(0f, 1f)
                g = (g + crest * 0.55f).coerceIn(0f, 1f)
                b = (b + crest * 0.60f).coerceIn(0f, 1f)

                val alpha = (intensity * 0.82f).coerceIn(0f, 0.92f)
                img.setPixelRGBA(px, py, packAbgr(r, g, b, alpha))
            }
        }
        return img
    }

    private fun periodicFbm(x: Double, y: Double, period: Double, seed: Long): Double {
        var sum = 0.0
        var amp = 0.55
        var freq = 1.0
        var maxAmp = 0.0
        for (oct in 0 until 3) {
            val p = (period * freq).toInt().coerceAtLeast(1)
            sum += periodicValueNoise(x * freq, y * freq, p, seed + oct * 313L) * amp
            maxAmp += amp
            amp *= 0.5
            freq *= 2.0
        }
        return (sum / maxAmp).coerceIn(0.0, 1.0)
    }

    private fun periodicValueNoise(x: Double, y: Double, period: Int, seed: Long): Double {
        val xi = floor(x).toInt()
        val yi = floor(y).toInt()
        val fx = x - xi
        val fy = y - yi
        val ux = fx * fx * (3.0 - 2.0 * fx)
        val uy = fy * fy * (3.0 - 2.0 * fy)

        val x0 = Math.floorMod(xi, period)
        val x1 = Math.floorMod(xi + 1, period)
        val y0 = Math.floorMod(yi, period)
        val y1 = Math.floorMod(yi + 1, period)

        val v00 = hashFloat(x0, y0, seed)
        val v10 = hashFloat(x1, y0, seed)
        val v01 = hashFloat(x0, y1, seed)
        val v11 = hashFloat(x1, y1, seed)

        val a = v00 + (v10 - v00) * ux
        val b = v01 + (v11 - v01) * ux
        return a + (b - a) * uy
    }

    private fun hash2i(x: Int, y: Int, seed: Long): Int {
        var h = seed xor (x.toLong() * 0x9E3779B97F4A7C15UL.toLong()) xor (y.toLong() * 0xBF58476D1CE4E5B9UL.toLong())
        h = (h xor (h ushr 30)) * 0xBF58476D1CE4E5B9UL.toLong()
        h = (h xor (h ushr 27)) * 0x94D049BB133111EBUL.toLong()
        return (h xor (h ushr 31)).toInt()
    }

    private fun hashFloat(x: Int, y: Int, seed: Long): Double =
        (hash2i(x, y, seed) and 0xFFFF).toDouble() / 65535.0

    private fun unpackRgb(rgb: Int): Triple<Float, Float, Float> = Triple(
        ((rgb ushr 16) and 0xFF) / 255f,
        ((rgb ushr 8) and 0xFF) / 255f,
        (rgb and 0xFF) / 255f,
    )

    private fun packAbgr(r: Float, g: Float, b: Float, a: Float): Int {
        val ri = (r.coerceIn(0f, 1f) * 255f).toInt()
        val gi = (g.coerceIn(0f, 1f) * 255f).toInt()
        val bi = (b.coerceIn(0f, 1f) * 255f).toInt()
        val ai = (a.coerceIn(0f, 1f) * 255f).toInt()
        return (ai shl 24) or (bi shl 16) or (gi shl 8) or ri
    }
}

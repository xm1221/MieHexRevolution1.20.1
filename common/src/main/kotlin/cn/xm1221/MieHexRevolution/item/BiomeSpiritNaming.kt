package cn.xm1221.MieHexRevolution.item

import cn.xm1221.ideawork.api.biome.BiomeVegetationPreset
import net.minecraft.network.chat.Component
import net.minecraft.network.chat.Style
import net.minecraft.util.Mth
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Generates deterministic, poetic, gradient-colored item names for custom [BiomeSpiritItem]s,
 * following the same multi-slot compositional naming style as [cn.xm1221.MieHexRevolution.pigment.PigmentNaming].
 */
object BiomeSpiritNaming {

    private data class Hsv(val h: Float, val s: Float, val v: Float)
    private data class ScoredKey(val key: String, val score: Float)

    private const val KEY_PREFIX = "biome_spirit_name.miehex_revolution."

    fun buildName(
        spec: BiomeSpiritSpec,
        resolvedColors: BiomeSpiritSpec.DisplayColors = spec.resolveDisplayColors(),
        includeSuffix: Boolean = true,
    ): Component {
        if (spec.mode == BiomeSpiritMode.BLANK) {
            return Component.translatable("item.miehex_revolution.biome_spirit.blank")
        }

        val skyHsv = rgbToHsv(resolvedColors.skyRgb)
        val waterHsv = rgbToHsv(resolvedColors.waterRgb)
        val grassHsv = rgbToHsv(resolvedColors.grassRgb)
        val surfaceHsv = rgbToHsv(resolvedColors.surfaceRgb)
        val (temp, downfall, precip) = spec.effectiveClimate()

        val slot1 = chooseClimatePrefix(temp, downfall, precip, skyHsv)
        val slot2 = chooseTraitKey(spec, skyHsv, waterHsv, grassHsv, surfaceHsv)
        val slot3 = chooseCoreKey(spec)

        val keys = ArrayList<String>(4)
        if (slot1 != null) keys.add(slot1)
        if (slot2 != null && slot2 != slot1) keys.add(slot2)
        keys.add(slot3)
        if (includeSuffix) {
            keys.add("suffix")
        }

        val palette = intArrayOf(
            resolvedColors.skyRgb,
            resolvedColors.waterRgb,
            resolvedColors.grassRgb,
            resolvedColors.surfaceRgb,
        )

        val result = Component.empty()
        val lastIdx = (keys.size - 1).coerceAtLeast(1)
        for (i in keys.indices) {
            if (i > 0) {
                result.append(Component.translatable("${KEY_PREFIX}sep"))
            }
            val t = i.toFloat() / lastIdx.toFloat()
            val rgb = readableRgb(sampleColor(palette, t))
            result.append(
                Component.translatable(KEY_PREFIX + keys[i])
                    .withStyle(Style.EMPTY.withColor(rgb)),
            )
        }
        return result
    }

    private fun chooseClimatePrefix(
        temp: Float,
        downfall: Float,
        precip: Boolean,
        sky: Hsv,
    ): String? {
        val candidates = ArrayList<ScoredKey>(6)
        if (temp <= -0.5f) {
            candidates.add(ScoredKey("prefix.glacial", 0.96f))
        } else if (temp < 0.15f && precip) {
            candidates.add(ScoredKey("prefix.frosted", 0.91f))
        }
        if (temp >= 1.6f && !precip) {
            candidates.add(ScoredKey("prefix.scorching", 0.95f))
        } else if (!precip && temp >= 1.0f) {
            candidates.add(ScoredKey("prefix.arid", 0.87f))
        }
        if (precip && downfall >= 0.85f && temp >= 0.15f) {
            candidates.add(ScoredKey("prefix.monsoon", 0.86f))
        }
        if (sky.v < 0.34f) {
            candidates.add(ScoredKey("prefix.misty", 0.89f - sky.v * 0.2f))
        } else if (sky.s < 0.18f) {
            candidates.add(ScoredKey("prefix.pale", 0.80f - sky.s))
        } else if (sky.s > 0.62f && sky.v > 0.78f) {
            candidates.add(ScoredKey("prefix.radiant", 0.78f + (sky.s + sky.v) * 0.05f))
        }
        return candidates.maxByOrNull { it.score }?.key ?: "prefix.mild"
    }

    private fun chooseTraitKey(
        spec: BiomeSpiritSpec,
        sky: Hsv,
        water: Hsv,
        grass: Hsv,
        surface: Hsv,
    ): String? {
        val candidates = ArrayList<ScoredKey>(6)
        if (spec.mobSpawns.size >= 3) {
            candidates.add(ScoredKey("trait.teeming", 0.94f))
        }
        val avgV = (sky.v + water.v + grass.v + surface.v) * 0.25f
        if (avgV < 0.30f) {
            candidates.add(ScoredKey("trait.abyssal", 0.92f))
        }
        val hueDiff = circularHueDistance(sky.h, surface.h)
        if (sky.s >= 0.35f && surface.s >= 0.35f && hueDiff >= 120f) {
            candidates.add(ScoredKey("trait.vivid", 0.85f))
        }

        // Dominant chromatic color accent (prefer most saturated among sky, water, grass, surface)
        val bestChroma = listOf(sky, surface, grass, water)
            .filter { it.s >= 0.22f && it.v >= 0.18f }
            .maxByOrNull { it.s * it.v }
        if (bestChroma != null) {
            val h = bestChroma.h
            val colorTrait = when {
                h < 20f || h >= 335f -> "trait.crimson"
                h < 56f -> "trait.amber"
                h < 158f -> "trait.emerald"
                h < 248f -> "trait.azure"
                else -> "trait.violet"
            }
            candidates.add(ScoredKey(colorTrait, 0.76f + bestChroma.s * 0.12f))
        }

        return candidates.maxByOrNull { it.score }?.key
    }

    private fun chooseCoreKey(spec: BiomeSpiritSpec): String {
        if (spec.isOceanBiome()) return "core.sea"
        val topPath = spec.effectiveTopBlockId().path
        val veg = spec.effectiveVegetationPreset()
        return when (veg) {
            BiomeVegetationPreset.CHERRY_GROVE -> "core.blossom"
            BiomeVegetationPreset.OAK_FOREST, BiomeVegetationPreset.BIRCH_FOREST -> "core.woods"
            BiomeVegetationPreset.SPRUCE_TAIGA -> "core.taiga"
            BiomeVegetationPreset.JUNGLE -> "core.jungle"
            BiomeVegetationPreset.FLOWER_MEADOW -> "core.meadow"
            BiomeVegetationPreset.MUSHROOM_ISLAND -> "core.mycelium"
            BiomeVegetationPreset.AMETHYST_CRYSTALS -> "core.crystal"
            BiomeVegetationPreset.BAMBOO -> "core.bamboo"
            BiomeVegetationPreset.SWAMP_REEDS -> "core.marsh"
            BiomeVegetationPreset.DESERT_CACTUS -> "core.dunes"
            BiomeVegetationPreset.CRIMSON_FUNGUS, BiomeVegetationPreset.WARPED_FUNGUS -> "core.nether_grove"
            BiomeVegetationPreset.NONE, BiomeVegetationPreset.INHERIT -> when {
                topPath.contains("snow") || topPath.contains("ice") -> "core.glacier"
                topPath.contains("sand") || topPath.contains("terracotta") -> "core.wastes"
                topPath.contains("sculk") || topPath.contains("obsidian") || topPath.contains("deepslate") -> "core.abyss"
                topPath.contains("end_stone") -> "core.aether"
                topPath.contains("netherrack") || topPath.contains("blackstone") || topPath.contains("magma") -> "core.cinder"
                else -> "core.wilds"
            }
        }
    }

    private fun circularHueDistance(a: Float, b: Float): Float {
        val d = abs(a - b) % 360f
        return if (d > 180f) 360f - d else d
    }

    private fun rgbToHsv(rgb: Int): Hsv {
        val r = ((rgb ushr 16) and 0xFF) / 255f
        val g = ((rgb ushr 8) and 0xFF) / 255f
        val b = (rgb and 0xFF) / 255f
        val maxC = max(r, max(g, b))
        val minC = min(r, min(g, b))
        val delta = maxC - minC

        val h = when {
            delta <= 1e-5f -> 0f
            maxC == r -> 60f * (((g - b) / delta).mod(6f))
            maxC == g -> 60f * (((b - r) / delta) + 2f)
            else -> 60f * (((r - g) / delta) + 4f)
        }.let { if (it < 0f) it + 360f else it }

        val s = if (maxC <= 1e-5f) 0f else delta / maxC
        return Hsv(h, s, maxC)
    }

    private fun sampleColor(colors: IntArray, t: Float): Int {
        if (colors.size == 1) return colors[0]
        val clamped = t.coerceIn(0f, 1f)
        val scaled = clamped * (colors.size - 1)
        val idx = scaled.toInt().coerceIn(0, colors.size - 2)
        val frac = scaled - idx
        val c0 = colors[idx]
        val c1 = colors[idx + 1]
        val r = Mth.lerp(frac, ((c0 ushr 16) and 0xFF).toFloat(), ((c1 ushr 16) and 0xFF).toFloat()).roundToInt()
        val g = Mth.lerp(frac, ((c0 ushr 8) and 0xFF).toFloat(), ((c1 ushr 8) and 0xFF).toFloat()).roundToInt()
        val b = Mth.lerp(frac, (c0 and 0xFF).toFloat(), (c1 and 0xFF).toFloat()).roundToInt()
        return (r.coerceIn(0, 255) shl 16) or (g.coerceIn(0, 255) shl 8) or b.coerceIn(0, 255)
    }

    private fun readableRgb(rgb: Int): Int {
        var r = (rgb ushr 16) and 0xFF
        var g = (rgb ushr 8) and 0xFF
        var b = rgb and 0xFF
        val lum = (0.2126 * r + 0.7152 * g + 0.0722 * b) / 255.0
        if (lum < 0.28) {
            val lift = ((0.28 - lum) / 0.28).coerceIn(0.0, 1.0)
            r = (r + (108 - r) * lift).roundToInt().coerceIn(0, 255)
            g = (g + (108 - g) * lift).roundToInt().coerceIn(0, 255)
            b = (b + (108 - b) * lift).roundToInt().coerceIn(0, 255)
        }
        return (r shl 16) or (g shl 8) or b
    }
}

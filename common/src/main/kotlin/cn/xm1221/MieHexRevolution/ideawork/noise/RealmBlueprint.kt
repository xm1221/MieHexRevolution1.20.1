package cn.xm1221.MieHexRevolution.ideawork.noise

import cn.xm1221.MieHexRevolution.Miehex_revolution
import cn.xm1221.MieHexRevolution.ideawork.RealmPalette
import cn.xm1221.MieHexRevolution.item.BiomeSpiritSpec
import com.mojang.serialization.Codec
import com.mojang.serialization.DataResult
import net.minecraft.nbt.CompoundTag
import net.minecraft.nbt.ListTag
import net.minecraft.nbt.Tag
import net.minecraft.resources.ResourceLocation
import java.util.EnumMap
import java.util.Locale
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tanh

/**
 * Explicit atmosphere / sky & lighting preset selectable on a [RealmBlueprint].
 */
enum class RealmSkyPreset(
    val index: Int,
    val key: String,
    val dimensionTypeId: ResourceLocation,
) {
    CYCLE(0, "cycle", RealmPalette.DIM_TYPE_CYCLE),
    DAY(1, "day", RealmPalette.DIM_TYPE_DAY),
    TWILIGHT(2, "twilight", RealmPalette.DIM_TYPE_TWILIGHT),
    NIGHT(3, "night", RealmPalette.DIM_TYPE_NIGHT),
    END(4, "end", RealmPalette.DIM_TYPE_END),
    NETHER(5, "nether", RealmPalette.DIM_TYPE_NETHER),
    ;

    val isFixedTime: Boolean get() = this != CYCLE

    companion object {
        fun fromIndex(index: Int): RealmSkyPreset? = entries.firstOrNull { it.index == index }

        fun fromKey(key: String): RealmSkyPreset? = entries.firstOrNull { it.key == key }
    }
}

/**
 * Spatial scale for finite-realm biome patches (persisted in blueprint so outer-ring expansion
 * never shifts existing inner biome borders).
 */
enum class RealmBiomeScale(
    val index: Int,
    val key: String,
    val defaultWavelength: Double,
    val channelWavelengthScale: Double,
) {
    COMPACT(0, "compact", 24.0, 0.45),
    NORMAL(1, "normal", 44.0, 0.85),
    LARGE(2, "large", 120.0, 2.20),
    ;

    companion object {
        fun fromIndex(index: Int): RealmBiomeScale? = entries.firstOrNull { it.index == index }

        fun fromKey(key: String): RealmBiomeScale? = entries.firstOrNull { it.key == key }
    }
}

/**
 * Biome spirit sealed into a [RealmBlueprint], optionally anchored at a 3D climate point
 * `(temperature, humidity, continentalness)` in `[-1.0, 1.0]`.
 * When [climateAnchor] is `null`, the biome serves as a single-biome fallback (`FixedBiomeSource`).
 */
data class SealedBiomeEntry(
    val spirit: BiomeSpiritSpec,
    val climateAnchor: Triple<Double, Double, Double>? = null,
) {
    fun cacheKey(): String = buildString(96) {
        append(spirit.cacheKey())
        append('@')
        if (climateAnchor == null) {
            append("fixed")
        } else {
            append(
                String.format(
                    Locale.ROOT,
                    "%.3f,%.3f,%.3f",
                    climateAnchor.first,
                    climateAnchor.second,
                    climateAnchor.third,
                ),
            )
        }
    }

    fun toTag(): CompoundTag = CompoundTag().apply {
        put(KEY_SPIRIT, spirit.toTag())
        climateAnchor?.let { (t, m, c) ->
            putDouble(KEY_T, t)
            putDouble(KEY_M, m)
            putDouble(KEY_C, c)
        }
    }

    companion object {
        private const val KEY_SPIRIT = "spirit"
        private const val KEY_T = "t"
        private const val KEY_M = "m"
        private const val KEY_C = "c"

        fun fromTag(tag: CompoundTag): SealedBiomeEntry? {
            if (!tag.contains(KEY_SPIRIT, Tag.TAG_COMPOUND.toInt())) return null
            val spirit = BiomeSpiritSpec.fromTag(tag.getCompound(KEY_SPIRIT))
            val anchor = if (tag.contains(KEY_T) && tag.contains(KEY_M) && tag.contains(KEY_C)) {
                Triple(
                    tag.getDouble(KEY_T).coerceIn(-1.0, 1.0),
                    tag.getDouble(KEY_M).coerceIn(-1.0, 1.0),
                    tag.getDouble(KEY_C).coerceIn(-1.0, 1.0),
                )
            } else {
                null
            }
            return SealedBiomeEntry(spirit = spirit, climateAnchor = anchor)
        }
    }
}

/**
 * 6-channel immutable world blueprint holding optional [NoiseMap]s for terrain height and
 * vanilla climate router channels, plus void fallback, explicit sea level, sky preset, and sealed biomes.
 */
data class RealmBlueprint(
    val channels: Map<NoiseChannel, NoiseMap> = emptyMap(),
    val voidMode: Boolean = false,
    val seaLevel: Int = DEFAULT_SEA_LEVEL,
    val enableCaves: Boolean = false,
    val skyPreset: RealmSkyPreset? = null,
    val biomes: List<SealedBiomeEntry> = emptyList(),
    val customSkyRgb: Int? = null,
    val customSkyColors: List<Int> = emptyList(),
    val biomeScale: RealmBiomeScale = RealmBiomeScale.NORMAL,
    val dayCycleTicks: Long = DEFAULT_DAY_CYCLE_TICKS,
) {
    val heightMap: NoiseMap? get() = channels[NoiseChannel.HEIGHT]

    val isVoid: Boolean get() = voidMode || heightMap == null

    val isSingleBiome: Boolean get() = biomes.size == 1 && biomes[0].climateAnchor == null

    val hasAnyClimateChannel: Boolean
        get() = channels.containsKey(NoiseChannel.TEMPERATURE) ||
            channels.containsKey(NoiseChannel.HUMIDITY) ||
            channels.containsKey(NoiseChannel.CONTINENTS)

    private val resolvedAnchors: List<Triple<Double, Double, Double>> by lazy {
        computeBalancedAnchors()
    }

    fun climateWavelengthScaleFor(@Suppress("UNUSED_PARAMETER") map: NoiseMap): Double =
        biomeScale.channelWavelengthScale

    fun sampleClimateChannel(channel: NoiseChannel, wx: Double, wz: Double): Double {
        val map = channels[channel]
        return if (map != null) {
            map.sampleClimateChannel(wx, wz, channel, climateWavelengthScaleFor(map))
        } else {
            defaultClimateNoise(channel, wx, wz, heightMap?.seed ?: 0L, biomeScale)
        }
    }

    fun withChannel(channel: NoiseChannel, map: NoiseMap?): RealmBlueprint {
        val next = EnumMap<NoiseChannel, NoiseMap>(NoiseChannel::class.java)
        next.putAll(channels)
        val nextVoid = if (map == null) {
            next.remove(channel)
            voidMode
        } else {
            next[channel] = map.boundToChannel(channel)
            if (channel == NoiseChannel.HEIGHT) false else voidMode
        }
        return copy(channels = next.toMap(), voidMode = nextVoid)
    }

    fun withSeaLevel(level: Int): RealmBlueprint = copy(seaLevel = level.coerceIn(-64, 319))

    fun withSkyPreset(preset: RealmSkyPreset?): RealmBlueprint = when (preset) {
        null -> copy(skyPreset = null)
        RealmSkyPreset.CYCLE -> copy(
            skyPreset = RealmSkyPreset.CYCLE,
            dayCycleTicks = if (dayCycleTicks <= 0L) DEFAULT_DAY_CYCLE_TICKS else dayCycleTicks,
        )
        else -> copy(
            skyPreset = preset,
            dayCycleTicks = 0L,
        )
    }

    fun withBiomeScale(scale: RealmBiomeScale): RealmBlueprint = copy(biomeScale = scale)

    fun withDayCycleTicks(ticks: Long): RealmBlueprint {
        val normalized = if (ticks <= 0L) 0L else ticks.coerceIn(MIN_DAY_CYCLE_TICKS, MAX_DAY_CYCLE_TICKS)
        val nextSky = when {
            normalized > 0L && skyPreset != null && skyPreset != RealmSkyPreset.CYCLE ->
                if (skyPreset == RealmSkyPreset.END || skyPreset == RealmSkyPreset.NETHER) skyPreset else RealmSkyPreset.CYCLE
            normalized == 0L && skyPreset == RealmSkyPreset.CYCLE -> RealmSkyPreset.DAY
            else -> skyPreset
        }
        return copy(skyPreset = nextSky, dayCycleTicks = normalized)
    }

    /** Resolves the effective unified sky mode (respecting legacy null `skyPreset` saves). */
    fun effectiveSkyPreset(): RealmSkyPreset = when {
        skyPreset != null -> skyPreset
        dayCycleTicks > 0L -> RealmSkyPreset.CYCLE
        isVoid -> RealmSkyPreset.TWILIGHT
        else -> RealmSkyPreset.DAY
    }

    /** True iff this realm runs an active day-night cycle (`CYCLE` mode with positive period). */
    fun hasActiveDayCycle(): Boolean =
        effectiveSkyPreset() == RealmSkyPreset.CYCLE && dayCycleTicks > 0L

    /** Resolves the Minecraft DimensionType ID for this blueprint (unified cycling vs fixed sky). */
    fun effectiveDimensionTypeId(): ResourceLocation = when (val effective = effectiveSkyPreset()) {
        RealmSkyPreset.CYCLE -> if (dayCycleTicks > 0L) RealmPalette.DIM_TYPE_CYCLE else RealmPalette.DIM_TYPE_DAY
        else -> effective.dimensionTypeId
    }

    /** Initial dayTime when a cycling realm is first created. */
    fun initialDayTime(): Long = when (effectiveSkyPreset()) {
        RealmSkyPreset.TWILIGHT -> 12800L
        RealmSkyPreset.NIGHT -> 18000L
        else -> 6000L
    }

    fun withCustomSkyRgb(rgb: Int?): RealmBlueprint = copy(
        customSkyRgb = rgb?.let { it and 0xFFFFFF },
        customSkyColors = if (rgb != null) listOf(rgb and 0xFFFFFF) else emptyList(),
    )

    fun withCustomSkyColors(colors: List<Int>): RealmBlueprint {
        val cleaned = colors.map { it and 0xFFFFFF }.distinct().take(8)
        return copy(
            customSkyRgb = cleaned.firstOrNull(),
            customSkyColors = cleaned,
        )
    }

    fun effectiveSkyColors(): List<Int> = when {
        customSkyColors.isNotEmpty() -> customSkyColors
        customSkyRgb != null -> listOf(customSkyRgb and 0xFFFFFF)
        else -> emptyList()
    }

    fun hasBiome(spirit: BiomeSpiritSpec): Boolean = indexOfBiome(spirit) >= 0

    fun indexOfBiome(spirit: BiomeSpiritSpec): Int {
        val targetKey = spirit.identityKey()
        return biomes.indexOfFirst { it.spirit.identityKey() == targetKey }
    }

    fun withSingleBiome(spirit: BiomeSpiritSpec): RealmBlueprint =
        copy(biomes = listOf(SealedBiomeEntry(spirit = spirit, climateAnchor = null)))

    fun withClimateBiome(
        spirit: BiomeSpiritSpec,
        temperature: Double,
        humidity: Double,
        continents: Double,
    ): RealmBlueprint {
        val anchor = Triple(
            temperature.coerceIn(-1.0, 1.0),
            humidity.coerceIn(-1.0, 1.0),
            continents.coerceIn(-1.0, 1.0),
        )
        // Promote any existing single-biome entry to its derived climate anchor instead of discarding it.
        val base = biomes.mapIndexed { idx, entry ->
            if (entry.climateAnchor != null) entry
            else entry.copy(climateAnchor = derivedClimateAnchorFor(idx))
        }
        val targetKey = spirit.identityKey()
        val existingIdx = base.indexOfFirst { it.spirit.identityKey() == targetKey }
        val updated = if (existingIdx >= 0) {
            base.toMutableList().apply {
                this[existingIdx] = this[existingIdx].copy(climateAnchor = anchor)
            }.toList()
        } else {
            (base + SealedBiomeEntry(spirit = spirit, climateAnchor = anchor)).take(MAX_BIOMES)
        }
        return copy(biomes = updated)
    }

    fun withAutoAddedBiome(spirit: BiomeSpiritSpec): RealmBlueprint {
        if (hasBiome(spirit) || biomes.size >= MAX_BIOMES) return this
        return copy(biomes = biomes + SealedBiomeEntry(spirit = spirit, climateAnchor = null))
    }

    fun sampleBiomeIndexAt(wx: Double, wz: Double): Int {
        if (biomes.isEmpty()) return -1
        if (biomes.size == 1) return 0
        val t = sampleClimateChannel(NoiseChannel.TEMPERATURE, wx, wz)
        val m = sampleClimateChannel(NoiseChannel.HUMIDITY, wx, wz)
        val c = sampleClimateChannel(NoiseChannel.CONTINENTS, wx, wz)
        return pickBiomeIndex(t, m, c)
    }

    fun pickBiomeIndex(t: Double, m: Double, c: Double): Int {
        if (biomes.isEmpty()) return -1
        if (biomes.size == 1) return 0
        val anchors = resolvedAnchors
        var bestDist = Double.MAX_VALUE
        var bestIdx = 0
        for (i in anchors.indices) {
            val anchor = anchors[i]
            val dt = t - anchor.first
            val dm = m - anchor.second
            val dc = c - anchor.third
            val d2 = dt * dt + dm * dm + dc * dc
            if (d2 < bestDist) {
                bestDist = d2
                bestIdx = i
            }
        }
        return bestIdx
    }

    fun derivedClimateAnchorFor(index: Int): Triple<Double, Double, Double> =
        resolvedAnchors.getOrElse(index) { Triple(0.0, 0.0, 0.0) }

    private fun computeBalancedAnchors(): List<Triple<Double, Double, Double>> {
        if (biomes.isEmpty()) return emptyList()
        val result = Array<Triple<Double, Double, Double>?>(biomes.size) { i -> biomes[i].climateAnchor }
        val autoIndices = biomes.indices.filter { result[it] == null }
        when (autoIndices.size) {
            0 -> {}
            1 -> {
                val idx = autoIndices[0]
                result[idx] = naturalClimateAnchor(biomes[idx].spirit, idx)
            }
            else -> {
                // Sort auto biomes by physical climate (cold/wet -> temperate -> hot/dry) so adjacent
                // patches remain naturalistic while placing every anchor on an equal-radius sphere
                // (so no origin-centered biome can swallow extreme-climate biomes).
                val ordered = autoIndices.sortedWith(
                    compareBy<Int> { biomes[it].spirit.effectiveClimate().first }
                        .thenByDescending { biomes[it].spirit.effectiveClimate().second }
                        .thenBy { if (biomes[it].spirit.isOceanBiome()) 0 else 1 }
                        .thenBy { biomes[it].spirit.identityKey() },
                )
                val spherePoints = equalSolidAngleSpherePoints(ordered.size, AUTO_ANCHOR_RADIUS)
                for (rank in ordered.indices) {
                    result[ordered[rank]] = spherePoints[rank]
                }
            }
        }
        return result.map { it ?: Triple(0.0, 0.0, 0.0) }
    }

    private fun naturalClimateAnchor(spirit: BiomeSpiritSpec, index: Int): Triple<Double, Double, Double> {
        val (temp, downfall, _) = spirit.effectiveClimate()
        val t = (temp - 0.5).coerceIn(-1.0, 1.0)
        val m = (downfall * 2.0 - 1.0).coerceIn(-1.0, 1.0)
        val c = if (spirit.isOceanBiome()) -0.6 else (-0.2 + (index % 5) * 0.2).coerceIn(-1.0, 1.0)
        return Triple(t, m, c)
    }

    fun clearBiomes(): RealmBlueprint = copy(biomes = emptyList())

    fun mountedCount(): Int = channels.size

    fun totalStamps(): Int = channels.values.sumOf { it.stamps.size }

    fun slotSummary(): String =
        if (isVoid) {
            "VOID (" + NoiseChannel.entries.joinToString(" ") {
                "${it.shortCode}${if (channels.containsKey(it)) "✓" else "·"}"
            } + ")"
        } else {
            NoiseChannel.entries.joinToString(" ") {
                "${it.shortCode}${if (channels.containsKey(it)) "✓" else "·"}"
            }
        }

    fun previewCenter(): Pair<Double, Double> {
        heightMap?.stamps?.firstOrNull()?.let { return it.cx to it.cz }
        for (channel in NoiseChannel.entries) {
            channels[channel]?.stamps?.firstOrNull()?.let { return it.cx to it.cz }
        }
        return 0.0 to 0.0
    }

    fun cacheKey(): String {
        val sb = StringBuilder(96)
        val skyKeyPart = effectiveSkyColors().takeIf { it.isNotEmpty() }
            ?.joinToString(",") { Integer.toHexString(it and 0xFFFFFF) }
            ?: "none"
        sb.append(if (voidMode) "void" else "world")
            .append(':').append(seaLevel)
            .append(':').append(enableCaves)
            .append(':').append(skyPreset?.key ?: "auto")
            .append(':').append(biomeScale.key)
            .append(':').append(dayCycleTicks)
            .append(':').append(skyKeyPart)
        for (channel in NoiseChannel.entries) {
            val map = channels[channel]
            sb.append('#').append(channel.key).append('=')
                .append(map?.cacheKey() ?: "-")
        }
        if (biomes.isNotEmpty()) {
            sb.append("#biomes=").append(biomes.joinToString(";") { it.cacheKey() })
        }
        return sb.toString()
    }

    fun toTag(): CompoundTag = CompoundTag().apply {
        putBoolean(KEY_VOID, voidMode)
        putInt(KEY_SEA, seaLevel)
        putBoolean(KEY_CAVES, enableCaves)
        skyPreset?.let { putString(KEY_SKY, it.key) }
        if (biomeScale != RealmBiomeScale.NORMAL) {
            putString(KEY_BIOME_SCALE, biomeScale.key)
        }
        if (dayCycleTicks != DEFAULT_DAY_CYCLE_TICKS) {
            putLong(KEY_DAY_CYCLE, dayCycleTicks)
        }
        customSkyRgb?.let { putInt(KEY_CUSTOM_SKY, it and 0xFFFFFF) }
        val allSky = effectiveSkyColors()
        if (allSky.size > 1) {
            putIntArray(KEY_CUSTOM_SKY_COLORS, allSky.toIntArray())
        }
        val chTag = CompoundTag()
        for ((channel, map) in channels) {
            chTag.put(channel.key, map.toTag())
        }
        put(KEY_CHANNELS, chTag)
        if (biomes.isNotEmpty()) {
            put(KEY_BIOMES, ListTag().apply { biomes.forEach { add(it.toTag()) } })
        }
    }

    companion object {
        const val DEFAULT_SEA_LEVEL = 63
        const val DEFAULT_DAY_CYCLE_TICKS = 24000L
        const val MIN_DAY_CYCLE_TICKS = 200L
        const val MAX_DAY_CYCLE_TICKS = 240000L
        const val MAX_BIOMES = 16

        private const val KEY_VOID = "void"
        private const val KEY_SEA = "sea"
        private const val KEY_CAVES = "caves"
        private const val KEY_SKY = "sky"
        private const val KEY_BIOME_SCALE = "biomeScale"
        private const val KEY_DAY_CYCLE = "dayCycle"
        private const val KEY_CUSTOM_SKY = "customSkyRgb"
        private const val KEY_CUSTOM_SKY_COLORS = "customSkyColors"
        private const val KEY_CHANNELS = "channels"
        private const val KEY_BIOMES = "biomes"
        private const val AUTO_ANCHOR_RADIUS = 0.72
        private const val GOLDEN_ANGLE = 2.399963229728653

        val CODEC: Codec<RealmBlueprint> = CompoundTag.CODEC.comapFlatMap(
            { tag ->
                val bp = fromTag(tag)
                if (bp != null) DataResult.success(bp) else DataResult.error { "Invalid RealmBlueprint NBT" }
            },
            { bp -> bp.toTag() },
        )

        private fun equalSolidAngleSpherePoints(count: Int, radius: Double): List<Triple<Double, Double, Double>> {
            if (count <= 0) return emptyList()
            if (count == 2) {
                // Antipodal pair with non-zero projection on all 3 climate axes (T, M, C)
                val t = 0.70 * radius
                val m = 0.56 * radius
                val c = 0.44 * radius
                return listOf(
                    Triple(-t, m, -c),
                    Triple(t, -m, c),
                )
            }
            if (count == 3) {
                // Equilateral triangle tilted on the sphere so all 3 biomes get equal 1/3 solid angle
                val out = ArrayList<Triple<Double, Double, Double>>(3)
                for (k in 0 until 3) {
                    val angle = k * (2.0 * Math.PI / 3.0) + Math.PI * 0.75
                    val u = cos(angle)
                    val v = sin(angle)
                    val t = (u * 0.85 - v * 0.30) * radius
                    val m = (v * 0.85 + u * 0.25) * radius
                    val c = (u * 0.40 + v * 0.42) * radius
                    val norm = sqrt(t * t + m * m + c * c).coerceAtLeast(1e-6)
                    out.add(Triple(t / norm * radius, m / norm * radius, c / norm * radius))
                }
                return out.sortedBy { it.first }
            }
            val out = ArrayList<Triple<Double, Double, Double>>(count)
            for (k in 0 until count) {
                // Ordered cold (-T) to hot (+T) along Fibonacci spiral on equal-radius sphere
                val y = -1.0 + 2.0 * (k + 0.5) / count.toDouble()
                val r = sqrt(max(0.0, 1.0 - y * y))
                val theta = k * GOLDEN_ANGLE
                val t = y * radius
                val m = cos(theta) * r * radius
                val c = sin(theta) * r * radius
                out.add(Triple(t, m, c))
            }
            return out
        }

        fun defaultClimateNoise(
            channel: NoiseChannel,
            wx: Double,
            wz: Double,
            seed: Long = 0L,
            scale: RealmBiomeScale = RealmBiomeScale.NORMAL,
        ): Double {
            val salt = when (channel) {
                NoiseChannel.TEMPERATURE -> 0x51A3B7C9L
                NoiseChannel.HUMIDITY -> 0x9C2FD417L
                NoiseChannel.CONTINENTS -> 0x37E1A853L
                NoiseChannel.EROSION -> 0x7B19E23BL
                NoiseChannel.WEIRDNESS -> 0x2F4DC6A1L
                NoiseChannel.HEIGHT -> 0x1337BEEFL
            }
            val baseSeed = seed xor (salt * 0x9E3779B97F4A7C15UL.toLong())
            val wl = scale.defaultWavelength.coerceAtLeast(16.0)
            val freq = 1.0 / wl
            // Gentle domain warping yields natural meandering biome borders at finite-realm scale
            val warpAmp = wl * 0.22
            val warpFreq = freq * 1.35
            val dx = Simplex2D.noise2D(baseSeed xor 0x6A09E667F3BCC908L, wx * warpFreq, wz * warpFreq) * warpAmp
            val dz = Simplex2D.noise2D(baseSeed xor -0x4498517A7B3558C5L, wx * warpFreq + 19.3, wz * warpFreq - 11.7) * warpAmp
            val sx = (wx + dx) * freq
            val sz = (wz + dz) * freq
            val n1 = Simplex2D.noise2D(baseSeed, sx, sz)
            val n2 = Simplex2D.noise2D(baseSeed + 0x9E3779B97F4A7C15UL.toLong(), sx * 2.07 + 7.1, sz * 2.07 - 4.3) * 0.42
            val raw = (n1 + n2) / 1.42
            return tanh(raw * 3.1).coerceIn(-1.0, 1.0)
        }

        fun fromTag(tag: CompoundTag): RealmBlueprint? {
            val voidMode = tag.getBoolean(KEY_VOID)
            val seaLevel = if (tag.contains(KEY_SEA)) tag.getInt(KEY_SEA).coerceIn(-64, 319) else DEFAULT_SEA_LEVEL
            val enableCaves = tag.getBoolean(KEY_CAVES)
            val skyPreset = if (tag.contains(KEY_SKY)) RealmSkyPreset.fromKey(tag.getString(KEY_SKY)) else null
            val biomeScale = if (tag.contains(KEY_BIOME_SCALE)) {
                RealmBiomeScale.fromKey(tag.getString(KEY_BIOME_SCALE)) ?: RealmBiomeScale.NORMAL
            } else {
                RealmBiomeScale.NORMAL
            }
            val dayCycleTicks = if (tag.contains(KEY_DAY_CYCLE)) {
                val raw = tag.getLong(KEY_DAY_CYCLE)
                if (raw <= 0L) 0L else raw.coerceIn(MIN_DAY_CYCLE_TICKS, MAX_DAY_CYCLE_TICKS)
            } else {
                DEFAULT_DAY_CYCLE_TICKS
            }
            val customSkyRgb = if (tag.contains(KEY_CUSTOM_SKY)) tag.getInt(KEY_CUSTOM_SKY) and 0xFFFFFF else null
            val customSkyColors = if (tag.contains(KEY_CUSTOM_SKY_COLORS, Tag.TAG_INT_ARRAY.toInt())) {
                tag.getIntArray(KEY_CUSTOM_SKY_COLORS).map { it and 0xFFFFFF }.distinct().take(8)
            } else if (customSkyRgb != null) {
                listOf(customSkyRgb)
            } else {
                emptyList()
            }
            val channels = EnumMap<NoiseChannel, NoiseMap>(NoiseChannel::class.java)
            if (tag.contains(KEY_CHANNELS, Tag.TAG_COMPOUND.toInt())) {
                val chTag = tag.getCompound(KEY_CHANNELS)
                for (channel in NoiseChannel.entries) {
                    if (chTag.contains(channel.key, Tag.TAG_COMPOUND.toInt())) {
                        val parsed = NoiseMap.fromTag(chTag.getCompound(channel.key))
                        if (parsed == null) {
                            Miehex_revolution.LOGGER.warn(
                                "Skipping malformed NoiseMap channel '{}' while loading RealmBlueprint",
                                channel.key,
                            )
                            continue
                        }
                        channels[channel] = parsed.boundToChannel(channel)
                    }
                }
            }
            val biomes = if (tag.contains(KEY_BIOMES, Tag.TAG_LIST.toInt())) {
                val list = tag.getList(KEY_BIOMES, Tag.TAG_COMPOUND.toInt())
                (0 until list.size).mapNotNull { SealedBiomeEntry.fromTag(list.getCompound(it)) }
                    .take(MAX_BIOMES)
            } else {
                emptyList()
            }
            return RealmBlueprint(
                channels = channels.toMap(),
                voidMode = voidMode,
                seaLevel = seaLevel,
                enableCaves = enableCaves,
                skyPreset = skyPreset,
                biomes = biomes,
                customSkyRgb = customSkyRgb ?: customSkyColors.firstOrNull(),
                customSkyColors = customSkyColors,
                biomeScale = biomeScale,
                dayCycleTicks = dayCycleTicks,
            )
        }
    }
}

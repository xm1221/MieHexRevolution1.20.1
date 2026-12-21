package cn.xm1221.MieHexRevolution.ideawork.noise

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

/**
 * Explicit atmosphere / sky & lighting preset selectable on a [RealmBlueprint].
 */
enum class RealmSkyPreset(
    val index: Int,
    val key: String,
    val dimensionTypeId: ResourceLocation,
) {
    DAY(0, "day", RealmPalette.DIM_TYPE_DAY),
    TWILIGHT(1, "twilight", RealmPalette.DIM_TYPE_TWILIGHT),
    NIGHT(2, "night", RealmPalette.DIM_TYPE_NIGHT),
    END(3, "end", RealmPalette.DIM_TYPE_END),
    NETHER(4, "nether", RealmPalette.DIM_TYPE_NETHER),
    ;

    companion object {
        fun fromIndex(index: Int): RealmSkyPreset? = entries.firstOrNull { it.index == index }

        fun fromKey(key: String): RealmSkyPreset? = entries.firstOrNull { it.key == key }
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
) {
    val heightMap: NoiseMap? get() = channels[NoiseChannel.HEIGHT]

    val isVoid: Boolean get() = voidMode || heightMap == null

    val isSingleBiome: Boolean get() = biomes.size == 1 && biomes[0].climateAnchor == null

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

    fun withSkyPreset(preset: RealmSkyPreset?): RealmBlueprint = copy(skyPreset = preset)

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
            else entry.copy(climateAnchor = derivedClimateAnchor(entry.spirit, idx))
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
        if (hasBiome(spirit)) return this
        if (biomes.isEmpty()) return withSingleBiome(spirit)
        val anchor = derivedClimateAnchor(spirit, biomes.size)
        return withClimateBiome(spirit, anchor.first, anchor.second, anchor.third)
    }

    fun sampleBiomeIndexAt(wx: Double, wz: Double): Int {
        if (biomes.isEmpty()) return -1
        if (biomes.size == 1 || biomes[0].climateAnchor == null) return 0
        val t = channels[NoiseChannel.TEMPERATURE]?.sampleForChannel(wx, wz, NoiseChannel.TEMPERATURE) ?: 0.0
        val m = channels[NoiseChannel.HUMIDITY]?.sampleForChannel(wx, wz, NoiseChannel.HUMIDITY) ?: 0.0
        val c = channels[NoiseChannel.CONTINENTS]?.sampleForChannel(wx, wz, NoiseChannel.CONTINENTS) ?: 0.0
        return pickBiomeIndex(t, m, c)
    }

    fun pickBiomeIndex(t: Double, m: Double, c: Double): Int {
        if (biomes.isEmpty()) return -1
        if (biomes.size == 1 || biomes[0].climateAnchor == null) return 0
        var bestDist = Double.MAX_VALUE
        var bestIdx = 0
        for (i in biomes.indices) {
            val anchor = biomes[i].climateAnchor ?: continue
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

    private fun derivedClimateAnchor(spirit: BiomeSpiritSpec, index: Int): Triple<Double, Double, Double> {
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
        sb.append(if (voidMode) "void" else "world")
            .append(':').append(seaLevel)
            .append(':').append(enableCaves)
            .append(':').append(skyPreset?.key ?: "auto")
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
        const val MAX_BIOMES = 16

        private const val KEY_VOID = "void"
        private const val KEY_SEA = "sea"
        private const val KEY_CAVES = "caves"
        private const val KEY_SKY = "sky"
        private const val KEY_CHANNELS = "channels"
        private const val KEY_BIOMES = "biomes"

        val CODEC: Codec<RealmBlueprint> = CompoundTag.CODEC.comapFlatMap(
            { tag ->
                val bp = fromTag(tag)
                if (bp != null) DataResult.success(bp) else DataResult.error { "Invalid RealmBlueprint NBT" }
            },
            { bp -> bp.toTag() },
        )

        fun fromTag(tag: CompoundTag): RealmBlueprint? {
            val voidMode = tag.getBoolean(KEY_VOID)
            val seaLevel = if (tag.contains(KEY_SEA)) tag.getInt(KEY_SEA).coerceIn(-64, 319) else DEFAULT_SEA_LEVEL
            val enableCaves = tag.getBoolean(KEY_CAVES)
            val skyPreset = if (tag.contains(KEY_SKY)) RealmSkyPreset.fromKey(tag.getString(KEY_SKY)) else null
            val channels = EnumMap<NoiseChannel, NoiseMap>(NoiseChannel::class.java)
            if (tag.contains(KEY_CHANNELS, Tag.TAG_COMPOUND.toInt())) {
                val chTag = tag.getCompound(KEY_CHANNELS)
                for (channel in NoiseChannel.entries) {
                    if (chTag.contains(channel.key, Tag.TAG_COMPOUND.toInt())) {
                        val parsed = NoiseMap.fromTag(chTag.getCompound(channel.key)) ?: return null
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
            )
        }
    }
}

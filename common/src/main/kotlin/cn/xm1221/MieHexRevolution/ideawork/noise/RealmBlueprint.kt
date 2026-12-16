package cn.xm1221.MieHexRevolution.ideawork.noise

import cn.xm1221.MieHexRevolution.ideawork.RealmPalette
import com.mojang.serialization.Codec
import com.mojang.serialization.DataResult
import net.minecraft.nbt.CompoundTag
import net.minecraft.nbt.Tag
import net.minecraft.resources.ResourceLocation
import java.util.EnumMap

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
 * 6-channel immutable world blueprint holding optional [NoiseMap]s for terrain height and
 * vanilla climate router channels, plus void fallback, explicit sea level, sky preset, and reserved worldgen toggles.
 */
data class RealmBlueprint(
    val channels: Map<NoiseChannel, NoiseMap> = emptyMap(),
    val voidMode: Boolean = false,
    val seaLevel: Int = DEFAULT_SEA_LEVEL,
    val enableCaves: Boolean = false,
    val skyPreset: RealmSkyPreset? = null,
) {
    val heightMap: NoiseMap? get() = channels[NoiseChannel.HEIGHT]

    val isVoid: Boolean get() = voidMode || heightMap == null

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
    }

    companion object {
        const val DEFAULT_SEA_LEVEL = 63

        private const val KEY_VOID = "void"
        private const val KEY_SEA = "sea"
        private const val KEY_CAVES = "caves"
        private const val KEY_SKY = "sky"
        private const val KEY_CHANNELS = "channels"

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
            return RealmBlueprint(
                channels = channels.toMap(),
                voidMode = voidMode,
                seaLevel = seaLevel,
                enableCaves = enableCaves,
                skyPreset = skyPreset,
            )
        }
    }
}

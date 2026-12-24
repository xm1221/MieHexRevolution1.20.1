package cn.xm1221.MieHexRevolution.ideawork.noise

import com.mojang.serialization.Codec
import com.mojang.serialization.DataResult
import net.minecraft.nbt.CompoundTag
import net.minecraft.nbt.ListTag
import net.minecraft.nbt.Tag
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt
import kotlin.math.tanh

/**
 * Thrown when a [NoiseMap] exceeds [NoiseMap.MAX_STAMPS] or invalid bounds are provided.
 */
class NoiseMapLimitException(message: String) : RuntimeException(message)

/**
 * Semantic 2D noise channel slots in [RealmBlueprint].
 */
enum class NoiseChannel(
    val slot: Int,
    val key: String,
    val shortCode: String,
    val defaultWavelength: Double,
    val defaultOctaves: Int,
    val minPhysical: Double,
    val maxPhysical: Double,
) {
    HEIGHT(0, "height", "H", 72.0, 4, -64.0, 319.0),
    TEMPERATURE(1, "temperature", "T", 56.0, 3, -2.0, 2.0),
    HUMIDITY(2, "humidity", "M", 56.0, 3, -2.0, 2.0),
    CONTINENTS(3, "continents", "C", 72.0, 3, -2.0, 2.0),
    EROSION(4, "erosion", "E", 96.0, 3, -2.0, 2.0),
    WEIRDNESS(5, "weirdness", "W", 72.0, 3, -2.0, 2.0),
    ;

    companion object {
        fun fromSlot(slot: Int): NoiseChannel? = entries.firstOrNull { it.slot == slot }

        fun fromKey(key: String): NoiseChannel? = entries.firstOrNull { it.key == key }
    }
}

enum class StampMode(val key: String) {
    SET("set"),
    ADD("add"),
    ;

    companion object {
        fun fromKey(key: String): StampMode = if (key == ADD.key) ADD else SET
    }
}

/**
 * Immutable smoothstep local shaping stamp applied after base 2D fBm evaluation.
 */
data class NoiseStamp(
    val cx: Double,
    val cz: Double,
    val radius: Double,
    val value: Double,
    val mode: StampMode,
) {
    val minX: Double = cx - radius
    val maxX: Double = cx + radius
    val minZ: Double = cz - radius
    val maxZ: Double = cz + radius
    val radiusSq: Double = radius * radius

    fun toTag(): CompoundTag = CompoundTag().apply {
        putDouble(KEY_CX, cx)
        putDouble(KEY_CZ, cz)
        putDouble(KEY_R, radius)
        putDouble(KEY_V, value)
        putString(KEY_M, mode.key)
    }

    companion object {
        private const val KEY_CX = "cx"
        private const val KEY_CZ = "cz"
        private const val KEY_R = "r"
        private const val KEY_V = "v"
        private const val KEY_M = "m"

        fun fromTag(tag: CompoundTag): NoiseStamp? {
            val cx = sanitizeFinite(tag.getDouble(KEY_CX), 0.0)
            val cz = sanitizeFinite(tag.getDouble(KEY_CZ), 0.0)
            val radius = sanitizeFinite(tag.getDouble(KEY_R), 16.0)
                .coerceIn(NoiseMap.MIN_STAMP_RADIUS, NoiseMap.MAX_STAMP_RADIUS)
            val value = sanitizeFinite(tag.getDouble(KEY_V), 0.0)
                .coerceIn(NoiseMap.MIN_STAMP_VALUE, NoiseMap.MAX_STAMP_VALUE)
            val mode = StampMode.fromKey(tag.getString(KEY_M))
            return NoiseStamp(cx, cz, radius, value, mode)
        }
    }
}

/**
 * Compact bilinear-interpolated paint delta grid (`gridSize × gridSize`) layered on top of a
 * [NoiseMap]'s procedural fBm field. Each signed byte `b ∈ [-127, 127]` encodes a delta in
 * `[-MAX_DELTA, +MAX_DELTA]` (`[-2.0, +2.0]`) for O(1) worldgen & preview evaluation.
 */
class NoisePaintLayer(
    val gridSize: Int,
    val minBlock: Int,
    val spanBlocks: Int,
    val deltas: ByteArray,
) {
    private val cachedHash: Int = computeHash()

    fun isEmpty(): Boolean = deltas.all { it == 0.toByte() }

    fun sampleDelta(wx: Double, wz: Double): Double {
        if (gridSize < 2 || spanBlocks <= 0 || deltas.size != gridSize * gridSize) return 0.0
        val maxBlock = minBlock + spanBlocks.toDouble()
        val feather = 4.0
        val outX = when {
            wx < minBlock -> minBlock - wx
            wx > maxBlock -> wx - maxBlock
            else -> 0.0
        }
        val outZ = when {
            wz < minBlock -> minBlock - wz
            wz > maxBlock -> wz - maxBlock
            else -> 0.0
        }
        val outDist = max(outX, outZ)
        if (outDist >= feather) return 0.0
        val u = ((wx - minBlock) / spanBlocks.toDouble()).coerceIn(0.0, 1.0)
        val v = ((wz - minBlock) / spanBlocks.toDouble()).coerceIn(0.0, 1.0)
        val gx = u * (gridSize - 1)
        val gz = v * (gridSize - 1)
        val x0 = floor(gx).toInt().coerceIn(0, gridSize - 2)
        val z0 = floor(gz).toInt().coerceIn(0, gridSize - 2)
        val fx = gx - x0
        val fz = gz - z0
        val i00 = z0 * gridSize + x0
        val v00 = deltas[i00].toDouble()
        val v10 = deltas[i00 + 1].toDouble()
        val v01 = deltas[i00 + gridSize].toDouble()
        val v11 = deltas[i00 + gridSize + 1].toDouble()
        val top = v00 + (v10 - v00) * fx
        val bot = v01 + (v11 - v01) * fx
        val raw = (top + (bot - top) * fz) * (MAX_DELTA / 127.0)
        if (outDist <= 0.0) return raw
        val t = 1.0 - (outDist / feather)
        return raw * (t * t * (3.0 - 2.0 * t))
    }

    fun cacheKey(): String = "$gridSize:$minBlock:$spanBlocks:${cachedHash.toUInt().toString(16)}"

    fun toTag(): CompoundTag = CompoundTag().apply {
        putInt(KEY_G, gridSize)
        putInt(KEY_O, minBlock)
        putInt(KEY_S, spanBlocks)
        putByteArray(KEY_D, deltas.copyOf())
    }

    private fun computeHash(): Int {
        var h = gridSize
        h = 31 * h + minBlock
        h = 31 * h + spanBlocks
        h = 31 * h + deltas.contentHashCode()
        return h
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is NoisePaintLayer) return false
        return gridSize == other.gridSize &&
            minBlock == other.minBlock &&
            spanBlocks == other.spanBlocks &&
            deltas.contentEquals(other.deltas)
    }

    override fun hashCode(): Int = cachedHash

    companion object {
        const val DEFAULT_GRID_SIZE = 32
        const val MAX_DELTA = 2.0
        private const val KEY_G = "g"
        private const val KEY_O = "o"
        private const val KEY_S = "s"
        private const val KEY_D = "d"

        fun fromTag(tag: CompoundTag): NoisePaintLayer? {
            val g = tag.getInt(KEY_G)
            if (g !in 2..64) return null
            val o = tag.getInt(KEY_O)
            val s = tag.getInt(KEY_S)
            if (s < 16 || s > 4096) return null
            val bytes = tag.getByteArray(KEY_D)
            if (bytes.size != g * g) return null
            val layer = NoisePaintLayer(g, o, s, bytes.copyOf())
            return if (layer.isEmpty()) null else layer
        }
    }
}

/**
 * Compact secondary fBm term blended into a [NoiseMap] via `noise/blend`.
 */
data class NoiseBlendTerm(
    val seed: Long,
    val wavelength: Double,
    val octaves: Int,
    val weight: Double,
) {
    fun toTag(): CompoundTag = CompoundTag().apply {
        putLong(KEY_SEED, seed)
        putDouble(KEY_WL, wavelength)
        putInt(KEY_OCT, octaves)
        putDouble(KEY_W, weight)
    }

    companion object {
        private const val KEY_SEED = "s"
        private const val KEY_WL = "wl"
        private const val KEY_OCT = "o"
        private const val KEY_W = "w"

        fun fromTag(tag: CompoundTag): NoiseBlendTerm = NoiseBlendTerm(
            seed = tag.getLong(KEY_SEED),
            wavelength = sanitizeFinite(tag.getDouble(KEY_WL), 72.0).coerceIn(NoiseMap.MIN_WAVELENGTH, NoiseMap.MAX_WAVELENGTH),
            octaves = tag.getInt(KEY_OCT).coerceIn(NoiseMap.MIN_OCTAVES, NoiseMap.MAX_OCTAVES),
            weight = sanitizeFinite(tag.getDouble(KEY_W), 0.5).coerceIn(0.0, 1.0),
        )
    }
}

/**
 * Immutable 2D fBm Simplex noise map (canonically normalized in `[-1, 1]`, with legacy
 * custom `[minVal, maxVal]` compatibility) plus optional [NoisePaintLayer], [NoiseBlendTerm]s, and [NoiseStamp]s.
 */
data class NoiseMap(
    val seed: Long,
    val minVal: Double = -1.0,
    val maxVal: Double = 1.0,
    val wavelength: Double = 128.0,
    val octaves: Int = 4,
    val customWavelength: Boolean = false,
    val channelHint: NoiseChannel? = null,
    val stamps: List<NoiseStamp> = emptyList(),
    val paintLayer: NoisePaintLayer? = null,
    val blends: List<NoiseBlendTerm> = emptyList(),
) {
    /** True for canonical `[-1, 1]` (or small signed `[-2, 2]`) noise maps vs legacy block-Y maps. */
    val isNormalized: Boolean
        get() = minVal >= -2.0 && maxVal <= 2.0 && (maxVal - minVal) > 1e-6

    fun sample(
        x: Double,
        z: Double,
        clampMin: Double? = null,
        clampMax: Double? = null,
        wavelengthScale: Double = 1.0,
    ): Double {
        val safeWavelength = (wavelength * wavelengthScale).coerceIn(MIN_WAVELENGTH, MAX_WAVELENGTH)
        var freq = 1.0 / safeWavelength
        var amp = 1.0
        var sum = 0.0
        var maxAmp = 0.0
        val count = octaves.coerceIn(MIN_OCTAVES, MAX_OCTAVES)
        for (i in 0 until count) {
            val octaveSeed = seed + i.toLong() * 0x9E3779B97F4A7C15UL.toLong()
            sum += Simplex2D.noise2D(octaveSeed, x * freq, z * freq) * amp
            maxAmp += amp
            amp *= 0.5
            freq *= 2.0
        }
        val norm = if (maxAmp > 0.0) ((sum / maxAmp) * 1.65 * 0.5 + 0.5).coerceIn(0.0, 1.0) else 0.5
        var v = minVal + (maxVal - minVal) * norm

        for (term in blends) {
            val w = term.weight.coerceIn(0.0, 1.0)
            if (w <= 0.0) continue
            val bNorm = sampleRawFbmNorm(term.seed, term.wavelength * wavelengthScale, term.octaves, x, z)
            val bv = minVal + (maxVal - minVal) * bNorm
            v = v * (1.0 - w) + bv * w
        }

        for (stamp in stamps) {
            if (x < stamp.minX || x > stamp.maxX || z < stamp.minZ || z > stamp.maxZ) continue
            val dx = x - stamp.cx
            val dz = z - stamp.cz
            val distSq = dx * dx + dz * dz
            if (distSq >= stamp.radiusSq) continue
            val t = 1.0 - sqrt(distSq) / stamp.radius
            val w = t * t * (3.0 - 2.0 * t)
            v = when (stamp.mode) {
                StampMode.SET -> v + (stamp.value - v) * w
                StampMode.ADD -> v + stamp.value * w
            }
        }

        val paint = paintLayer
        if (paint != null) {
            val delta = paint.sampleDelta(x, z)
            if (delta != 0.0) {
                val scale = if (isNormalized) 1.0 else max(16.0, (maxVal - minVal) * 0.5)
                v += delta * scale
            }
        }

        if (clampMin != null && clampMax != null) {
            v = v.coerceIn(clampMin, clampMax)
        }
        return v
    }

    /**
     * Evaluates this noise map as a canonical `[-2, 2]` (base `[-1, 1]`) normalized value for the
     * in-GUI NoiseMap painting canvas, incorporating base fBm, legacy stamps, and [paintLayer].
     */
    fun sampleNormalized(
        x: Double,
        z: Double,
        channel: NoiseChannel,
        wavelengthScale: Double = 1.0,
    ): Double {
        if (channel != NoiseChannel.HEIGHT) {
            return sampleClimateChannel(x, z, channel, wavelengthScale)
        }
        if (isNormalized) {
            return sample(x, z, -2.0, 2.0, wavelengthScale)
        }
        val span = (maxVal - minVal).coerceAtLeast(1e-6)
        val raw = sample(x, z, channel.minPhysical, channel.maxPhysical, wavelengthScale)
        return (((raw - minVal) / span) * 2.0 - 1.0).coerceIn(-2.0, 2.0)
    }

    fun sampleForChannel(
        x: Double,
        z: Double,
        channel: NoiseChannel,
        wavelengthScale: Double = 1.0,
    ): Double {
        if (channel == NoiseChannel.HEIGHT && isNormalized) {
            val normVal = sample(x, z, -2.5, 2.5, wavelengthScale)
            return (HEIGHT_BASE_Y + normVal * HEIGHT_AMPLITUDE).coerceIn(channel.minPhysical, channel.maxPhysical)
        }
        return sample(x, z, channel.minPhysical, channel.maxPhysical, wavelengthScale)
    }

    /**
     * Climate-aware sampling for non-HEIGHT channels (Temperature / Humidity / Continents / etc.):
     * - Constant/stamped maps (`minVal == maxVal`) preserve exact values and stamps.
     * - Varying maps salt the seed by [channel] (so reusing one Focus across multiple climate slots
     *   never locks T == M == C), contrast-stretch fBm via `tanh` to eliminate center clustering,
     *   and auto-normalize unsigned/arbitrary ranges (e.g. `[0, 1]`, `[0, 100]`) into `[-1, 1]`.
     */
    fun sampleClimateChannel(
        x: Double,
        z: Double,
        channel: NoiseChannel,
        wavelengthScale: Double = 1.0,
    ): Double {
        val span = maxVal - minVal
        if (abs(span) < 1e-9) {
            return sampleForChannel(x, z, channel, wavelengthScale)
        }
        val channelSalt = when (channel) {
            NoiseChannel.TEMPERATURE -> 0x51A3B7C9L
            NoiseChannel.HUMIDITY -> 0x9C2FD417L
            NoiseChannel.CONTINENTS -> 0x37E1A853L
            NoiseChannel.EROSION -> 0x7B19E23BL
            NoiseChannel.WEIRDNESS -> 0x2F4DC6A1L
            NoiseChannel.HEIGHT -> 0x1337BEEFL
        }
        val effSeed = seed xor (channelSalt * 0x9E3779B97F4A7C15UL.toLong())
        val safeWavelength = (wavelength * wavelengthScale).coerceIn(MIN_WAVELENGTH, MAX_WAVELENGTH)
        var freq = 1.0 / safeWavelength
        var amp = 1.0
        var sum = 0.0
        var maxAmp = 0.0
        val count = octaves.coerceIn(MIN_OCTAVES, MAX_OCTAVES)
        for (i in 0 until count) {
            val octaveSeed = effSeed + i.toLong() * 0x9E3779B97F4A7C15UL.toLong()
            sum += Simplex2D.noise2D(octaveSeed, x * freq, z * freq) * amp
            maxAmp += amp
            amp *= 0.5
            freq *= 2.0
        }
        val stretched = if (maxAmp > 0.0) tanh((sum / maxAmp) * 2.8) else 0.0
        var blendedStretched = stretched
        for (term in blends) {
            val w = term.weight.coerceIn(0.0, 1.0)
            if (w <= 0.0) continue
            val termEffSeed = term.seed xor (channelSalt * 0x9E3779B97F4A7C15UL.toLong())
            val bVal = tanh(sampleRawFbmSigned(termEffSeed, term.wavelength * wavelengthScale, term.octaves, x, z) * 2.8)
            blendedStretched = blendedStretched * (1.0 - w) + bVal * w
        }
        val isExplicitSignedClimate = minVal >= -2.0 && maxVal <= 2.0 && minVal < 0.0 && maxVal > 0.0
        var v = if (isExplicitSignedClimate) {
            val mid = 0.5 * (minVal + maxVal)
            val half = 0.5 * span
            mid + half * blendedStretched
        } else {
            blendedStretched
        }
        for (stamp in stamps) {
            if (x < stamp.minX || x > stamp.maxX || z < stamp.minZ || z > stamp.maxZ) continue
            val dx = x - stamp.cx
            val dz = z - stamp.cz
            val distSq = dx * dx + dz * dz
            if (distSq >= stamp.radiusSq) continue
            val t = 1.0 - sqrt(distSq) / stamp.radius
            val w = t * t * (3.0 - 2.0 * t)
            v = when (stamp.mode) {
                StampMode.SET -> {
                    val target = if (isExplicitSignedClimate) {
                        stamp.value
                    } else {
                        ((stamp.value - minVal) / span * 2.0 - 1.0).coerceIn(-2.0, 2.0)
                    }
                    v + (target - v) * w
                }
                StampMode.ADD -> {
                    val delta = if (isExplicitSignedClimate) stamp.value else (stamp.value / span) * 2.0
                    v + delta * w
                }
            }
        }
        val paint = paintLayer
        if (paint != null) {
            v += paint.sampleDelta(x, z)
        }
        return v.coerceIn(channel.minPhysical, channel.maxPhysical)
    }

    fun withWavelength(newWavelength: Double): NoiseMap = copy(
        wavelength = sanitizeFinite(newWavelength, wavelength).coerceIn(MIN_WAVELENGTH, MAX_WAVELENGTH),
        customWavelength = true,
    )

    fun withPaintLayer(layer: NoisePaintLayer?): NoiseMap = copy(
        paintLayer = layer?.takeIf { !it.isEmpty() },
    )

    fun withBlend(other: NoiseMap, rawWeight: Double): NoiseMap {
        val w = sanitizeFinite(rawWeight, 0.5).coerceIn(0.0, 1.0)
        if (w <= 1e-6) return this
        if (w >= 1.0 - 1e-6) return other
        val term = NoiseBlendTerm(other.seed, other.wavelength, other.octaves, w)
        val combined = (blends + term).takeLast(MAX_BLENDS)
        return copy(blends = combined)
    }

    private fun sampleRawFbmSigned(s: Long, wl: Double, octs: Int, x: Double, z: Double): Double {
        val safeWavelength = wl.coerceIn(MIN_WAVELENGTH, MAX_WAVELENGTH)
        var freq = 1.0 / safeWavelength
        var amp = 1.0
        var sum = 0.0
        var maxAmp = 0.0
        val count = octs.coerceIn(MIN_OCTAVES, MAX_OCTAVES)
        for (i in 0 until count) {
            val octaveSeed = s + i.toLong() * 0x9E3779B97F4A7C15UL.toLong()
            sum += Simplex2D.noise2D(octaveSeed, x * freq, z * freq) * amp
            maxAmp += amp
            amp *= 0.5
            freq *= 2.0
        }
        return if (maxAmp > 0.0) (sum / maxAmp) else 0.0
    }

    private fun sampleRawFbmNorm(s: Long, wl: Double, octs: Int, x: Double, z: Double): Double =
        (sampleRawFbmSigned(s, wl, octs, x, z) * 1.65 * 0.5 + 0.5).coerceIn(0.0, 1.0)

    fun cycleWavelengthFor(channel: NoiseChannel): NoiseMap {
        val base = channel.defaultWavelength
        val compact = (base * 0.5).coerceAtLeast(MIN_WAVELENGTH)
        val broad = (base * 2.0).coerceAtMost(MAX_WAVELENGTH)
        val next = when {
            wavelength < base * 0.75 -> base
            wavelength < base * 1.45 -> broad
            else -> compact
        }
        return copy(wavelength = next, customWavelength = true, channelHint = channel)
    }

    fun withStamp(
        cx: Double,
        cz: Double,
        radius: Double,
        value: Double,
        isAdd: Boolean,
    ): NoiseMap {
        if (stamps.size >= MAX_STAMPS) {
            throw NoiseMapLimitException("NoiseMap stamp count exceeds $MAX_STAMPS")
        }
        val stamp = NoiseStamp(
            cx = sanitizeFinite(cx, 0.0),
            cz = sanitizeFinite(cz, 0.0),
            radius = sanitizeFinite(radius, 16.0).coerceIn(MIN_STAMP_RADIUS, MAX_STAMP_RADIUS),
            value = sanitizeFinite(value, 0.0).coerceIn(MIN_STAMP_VALUE, MAX_STAMP_VALUE),
            mode = if (isAdd) StampMode.ADD else StampMode.SET,
        )
        return copy(stamps = stamps + stamp)
    }

    fun boundToChannel(channel: NoiseChannel): NoiseMap = if (customWavelength) {
        copy(channelHint = channel)
    } else {
        copy(
            wavelength = channel.defaultWavelength,
            octaves = channel.defaultOctaves,
            channelHint = channel,
        )
    }

    fun previewCenter(): Pair<Double, Double> =
        stamps.firstOrNull()?.let { it.cx to it.cz } ?: (0.0 to 0.0)

    fun cacheKey(): String {
        val sb = StringBuilder(64)
        sb.append(seed).append(':')
            .append(minVal).append(':')
            .append(maxVal).append(':')
            .append(wavelength).append(':')
            .append(octaves).append(':')
            .append(customWavelength).append(':')
            .append(channelHint?.key ?: "none")
        for (s in stamps) {
            sb.append('|').append(s.cx).append(',').append(s.cz).append(',')
                .append(s.radius).append(',').append(s.value).append(',').append(s.mode.key)
        }
        paintLayer?.let { sb.append("#p=").append(it.cacheKey()) }
        for (b in blends) {
            sb.append("#b=").append(b.seed).append(',').append(b.wavelength).append(',').append(b.octaves).append(',').append(b.weight)
        }
        return sb.toString()
    }

    fun toTag(): CompoundTag = CompoundTag().apply {
        putLong(KEY_SEED, seed)
        putDouble(KEY_MIN, minVal)
        putDouble(KEY_MAX, maxVal)
        putDouble(KEY_WAVELENGTH, wavelength)
        putInt(KEY_OCTAVES, octaves)
        putBoolean(KEY_CUSTOM_WL, customWavelength)
        channelHint?.let { putString(KEY_CHANNEL, it.key) }
        if (stamps.isNotEmpty()) {
            val list = ListTag()
            for (s in stamps) {
                list.add(s.toTag())
            }
            put(KEY_STAMPS, list)
        }
        paintLayer?.takeIf { !it.isEmpty() }?.let { put(KEY_PAINT, it.toTag()) }
        if (blends.isNotEmpty()) {
            val list = ListTag()
            for (b in blends) {
                list.add(b.toTag())
            }
            put(KEY_BLENDS, list)
        }
    }

    companion object {
        const val HEIGHT_BASE_Y = 72.0
        const val HEIGHT_AMPLITUDE = 36.0
        const val MAX_STAMPS = 32
        const val MAX_BLENDS = 4
        const val MIN_WAVELENGTH = 4.0
        const val MAX_WAVELENGTH = 4096.0
        const val MIN_STAMP_RADIUS = 2.0
        const val MAX_STAMP_RADIUS = 1024.0
        const val MIN_STAMP_VALUE = -512.0
        const val MAX_STAMP_VALUE = 512.0
        const val MIN_OCTAVES = 1
        const val MAX_OCTAVES = 6

        private const val KEY_SEED = "seed"
        private const val KEY_MIN = "min"
        private const val KEY_MAX = "max"
        private const val KEY_WAVELENGTH = "wl"
        private const val KEY_OCTAVES = "oct"
        private const val KEY_CUSTOM_WL = "customWl"
        private const val KEY_CHANNEL = "ch"
        private const val KEY_STAMPS = "stamps"
        private const val KEY_PAINT = "paint"
        private const val KEY_BLENDS = "blends"

        val CODEC: Codec<NoiseMap> = CompoundTag.CODEC.comapFlatMap(
            { tag ->
                val map = fromTag(tag)
                if (map != null) DataResult.success(map) else DataResult.error { "Invalid NoiseMap NBT" }
            },
            { map -> map.toTag() },
        )

        /** Canonical normalized `[-1, 1]` NoiseMap constructor (used by 1-arg `noise/create` Purification). */
        fun create(seed: Long): NoiseMap = NoiseMap(
            seed = seed,
            minVal = -1.0,
            maxVal = 1.0,
        )

        fun create(seed: Long, rawMin: Double, rawMax: Double): NoiseMap {
            val a = sanitizeFinite(rawMin, -1.0).coerceIn(MIN_STAMP_VALUE, MAX_STAMP_VALUE)
            val b = sanitizeFinite(rawMax, 1.0).coerceIn(MIN_STAMP_VALUE, MAX_STAMP_VALUE)
            return NoiseMap(
                seed = seed,
                minVal = min(a, b),
                maxVal = max(a, b),
            )
        }

        fun fromTag(tag: CompoundTag): NoiseMap? {
            if (!tag.contains(KEY_MIN) || !tag.contains(KEY_MAX)) return null
            val seed = tag.getLong(KEY_SEED)
            val rawMin = sanitizeFinite(tag.getDouble(KEY_MIN), -1.0).coerceIn(MIN_STAMP_VALUE, MAX_STAMP_VALUE)
            val rawMax = sanitizeFinite(tag.getDouble(KEY_MAX), 1.0).coerceIn(MIN_STAMP_VALUE, MAX_STAMP_VALUE)
            val wavelength = if (tag.contains(KEY_WAVELENGTH)) {
                sanitizeFinite(tag.getDouble(KEY_WAVELENGTH), 128.0).coerceIn(MIN_WAVELENGTH, MAX_WAVELENGTH)
            } else {
                128.0
            }
            val octaves = if (tag.contains(KEY_OCTAVES)) {
                tag.getInt(KEY_OCTAVES).coerceIn(MIN_OCTAVES, MAX_OCTAVES)
            } else {
                4
            }
            val customWl = tag.getBoolean(KEY_CUSTOM_WL)
            val channel = if (tag.contains(KEY_CHANNEL)) {
                NoiseChannel.fromKey(tag.getString(KEY_CHANNEL))
            } else {
                null
            }
            val stamps = ArrayList<NoiseStamp>()
            if (tag.contains(KEY_STAMPS, Tag.TAG_LIST.toInt())) {
                val list = tag.getList(KEY_STAMPS, Tag.TAG_COMPOUND.toInt())
                val limit = min(list.size, MAX_STAMPS)
                for (i in 0 until limit) {
                    NoiseStamp.fromTag(list.getCompound(i))?.let(stamps::add)
                }
            }
            val paintLayer = if (tag.contains(KEY_PAINT, Tag.TAG_COMPOUND.toInt())) {
                NoisePaintLayer.fromTag(tag.getCompound(KEY_PAINT))
            } else {
                null
            }
            val blends = ArrayList<NoiseBlendTerm>()
            if (tag.contains(KEY_BLENDS, Tag.TAG_LIST.toInt())) {
                val list = tag.getList(KEY_BLENDS, Tag.TAG_COMPOUND.toInt())
                val limit = min(list.size, MAX_BLENDS)
                for (i in 0 until limit) {
                    blends.add(NoiseBlendTerm.fromTag(list.getCompound(i)))
                }
            }
            return NoiseMap(
                seed = seed,
                minVal = min(rawMin, rawMax),
                maxVal = max(rawMin, rawMax),
                wavelength = wavelength,
                octaves = octaves,
                customWavelength = customWl,
                channelHint = channel,
                stamps = stamps,
                paintLayer = paintLayer,
                blends = blends,
            )
        }
    }
}

private fun sanitizeFinite(v: Double, fallback: Double): Double =
    if (v.isFinite()) v else fallback

/**
 * Pure, stateless deterministic 2D Simplex noise implementation.
 */
internal object Simplex2D {
    private val F2 = 0.5 * (sqrt(3.0) - 1.0)
    private val G2 = (3.0 - sqrt(3.0)) / 6.0

    private val GRAD2 = arrayOf(
        intArrayOf(1, 1), intArrayOf(-1, 1), intArrayOf(1, -1), intArrayOf(-1, -1),
        intArrayOf(1, 0), intArrayOf(-1, 0), intArrayOf(1, 0), intArrayOf(-1, 0),
        intArrayOf(0, 1), intArrayOf(0, -1), intArrayOf(0, 1), intArrayOf(0, -1),
    )

    private fun hash2(seed: Long, i: Int, j: Int): Int {
        var h = seed xor (i.toLong() * 0x9E3779B97F4A7C15UL.toLong()) xor (j.toLong() * 0xBF58476D1CE4E5B9UL.toLong())
        h = (h xor (h ushr 30)) * 0xBF58476D1CE4E5B9UL.toLong()
        h = (h xor (h ushr 27)) * 0x94D049BB133111EBUL.toLong()
        h = h xor (h ushr 31)
        return ((h ushr 32).toInt() and 0x7FFFFFFF) % 12
    }

    fun noise2D(seed: Long, xin: Double, yin: Double): Double {
        val s = (xin + yin) * F2
        val i = floor(xin + s).toInt()
        val j = floor(yin + s).toInt()
        val t = (i + j) * G2
        val x0 = xin - (i - t)
        val y0 = yin - (j - t)
        val i1: Int
        val j1: Int
        if (x0 > y0) {
            i1 = 1
            j1 = 0
        } else {
            i1 = 0
            j1 = 1
        }
        val x1 = x0 - i1 + G2
        val y1 = y0 - j1 + G2
        val x2 = x0 - 1.0 + 2.0 * G2
        val y2 = y0 - 1.0 + 2.0 * G2

        fun contrib(ix: Int, iy: Int, x: Double, y: Double): Double {
            var t0 = 0.5 - x * x - y * y
            if (t0 < 0.0) return 0.0
            t0 *= t0
            val g = GRAD2[hash2(seed, ix, iy)]
            return t0 * t0 * (g[0] * x + g[1] * y)
        }

        val sum = contrib(i, j, x0, y0) + contrib(i + i1, j + j1, x1, y1) + contrib(i + 1, j + 1, x2, y2)
        return (70.0 * sum).coerceIn(-1.0, 1.0)
    }
}

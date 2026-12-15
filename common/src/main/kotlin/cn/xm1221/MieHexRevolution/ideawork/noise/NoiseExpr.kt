package cn.xm1221.MieHexRevolution.ideawork.noise

import net.minecraft.nbt.CompoundTag
import net.minecraft.nbt.Tag
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Thrown when a [NoiseExpr] exceeds [NoiseExpr.MAX_NODES] or [NoiseExpr.MAX_DEPTH].
 */
class NoiseTooComplexException(message: String) : RuntimeException(message)

/**
 * Immutable, thread-safe spatial scalar field / SDF expression tree for [NoiseIota].
 *
 * Safe for execution both in staged worldgen (`GenerationStage.compile`) and inside Minecraft's
 * multi-threaded `NoiseBasedChunkGenerator` (`DensityFunction.SimpleFunction`).
 */
sealed class NoiseExpr {
    abstract val nodeCount: Int
    abstract val depth: Int

    abstract fun eval(x: Double, y: Double, z: Double): Double
    abstract fun toTag(): CompoundTag
    abstract fun summary(): String

    data class Constant(val value: Double) : NoiseExpr() {
        override val nodeCount: Int get() = 1
        override val depth: Int get() = 1

        override fun eval(x: Double, y: Double, z: Double): Double = value

        override fun toTag(): CompoundTag = CompoundTag().apply {
            putString(KEY_TYPE, TYPE_CONST)
            putDouble(KEY_V, value)
        }

        override fun summary(): String = "%.2f".format(value)
    }

    data class YGradient(val yMin: Double, val yMax: Double) : NoiseExpr() {
        override val nodeCount: Int get() = 1
        override val depth: Int get() = 1

        override fun eval(x: Double, y: Double, z: Double): Double {
            val span = yMax - yMin
            if (abs(span) < 1e-6) return if (y <= yMin) 1.0 else -1.0
            val t = (y - yMin) / span
            return (1.0 - 2.0 * t).coerceIn(-1.0, 1.0)
        }

        override fun toTag(): CompoundTag = CompoundTag().apply {
            putString(KEY_TYPE, TYPE_YGRAD)
            putDouble(KEY_LO, yMin)
            putDouble(KEY_HI, yMax)
        }

        override fun summary(): String = "yGrad(%.0f..%.0f)".format(yMin, yMax)
    }

    data class Simplex2D(val seed: Long, val frequency: Double) : NoiseExpr() {
        override val nodeCount: Int get() = 1
        override val depth: Int get() = 1

        override fun eval(x: Double, y: Double, z: Double): Double =
            SimplexMath.noise2D(seed, x * frequency, z * frequency)

        override fun toTag(): CompoundTag = CompoundTag().apply {
            putString(KEY_TYPE, TYPE_SIMPLEX2D)
            putLong(KEY_SEED, seed)
            putDouble(KEY_FREQ, frequency)
        }

        override fun summary(): String = "s2d(f=%.3f)".format(frequency)
    }

    data class Simplex3D(val seed: Long, val frequency: Double) : NoiseExpr() {
        override val nodeCount: Int get() = 1
        override val depth: Int get() = 1

        override fun eval(x: Double, y: Double, z: Double): Double =
            SimplexMath.noise3D(seed, x * frequency, y * frequency, z * frequency)

        override fun toTag(): CompoundTag = CompoundTag().apply {
            putString(KEY_TYPE, TYPE_SIMPLEX3D)
            putLong(KEY_SEED, seed)
            putDouble(KEY_FREQ, frequency)
        }

        override fun summary(): String = "s3d(f=%.3f)".format(frequency)
    }

    data class SphereSdf(
        val cx: Double,
        val cy: Double,
        val cz: Double,
        val radius: Double,
    ) : NoiseExpr() {
        override val nodeCount: Int get() = 1
        override val depth: Int get() = 1

        override fun eval(x: Double, y: Double, z: Double): Double {
            val dx = x - cx
            val dy = y - cy
            val dz = z - cz
            return radius - sqrt(dx * dx + dy * dy + dz * dz)
        }

        override fun toTag(): CompoundTag = CompoundTag().apply {
            putString(KEY_TYPE, TYPE_SPHERE)
            putDouble(KEY_CX, cx)
            putDouble(KEY_CY, cy)
            putDouble(KEY_CZ, cz)
            putDouble(KEY_R, radius)
        }

        override fun summary(): String = "sphere(r=%.1f)".format(radius)
    }

    data class TorusSdf(
        val cx: Double,
        val cy: Double,
        val cz: Double,
        val majorR: Double,
        val minorR: Double,
    ) : NoiseExpr() {
        override val nodeCount: Int get() = 1
        override val depth: Int get() = 1

        override fun eval(x: Double, y: Double, z: Double): Double {
            val dx = x - cx
            val dy = y - cy
            val dz = z - cz
            val q = hypot(dx, dz) - majorR
            return minorR - hypot(q, dy)
        }

        override fun toTag(): CompoundTag = CompoundTag().apply {
            putString(KEY_TYPE, TYPE_TORUS)
            putDouble(KEY_CX, cx)
            putDouble(KEY_CY, cy)
            putDouble(KEY_CZ, cz)
            putDouble(KEY_R, majorR)
            putDouble(KEY_R2, minorR)
        }

        override fun summary(): String = "torus(%.1f,%.1f)".format(majorR, minorR)
    }

    data class Add(val a: NoiseExpr, val b: NoiseExpr) : NoiseExpr() {
        override val nodeCount: Int = 1 + a.nodeCount + b.nodeCount
        override val depth: Int = 1 + max(a.depth, b.depth)

        override fun eval(x: Double, y: Double, z: Double): Double =
            a.eval(x, y, z) + b.eval(x, y, z)

        override fun toTag(): CompoundTag = binaryTag(TYPE_ADD, a, b)
        override fun summary(): String = "(${a.summary()} + ${b.summary()})"
    }

    data class Mul(val a: NoiseExpr, val b: NoiseExpr) : NoiseExpr() {
        override val nodeCount: Int = 1 + a.nodeCount + b.nodeCount
        override val depth: Int = 1 + max(a.depth, b.depth)

        override fun eval(x: Double, y: Double, z: Double): Double =
            a.eval(x, y, z) * b.eval(x, y, z)

        override fun toTag(): CompoundTag = binaryTag(TYPE_MUL, a, b)
        override fun summary(): String = "(${a.summary()} * ${b.summary()})"
    }

    data class Scale(val inner: NoiseExpr, val factor: Double) : NoiseExpr() {
        override val nodeCount: Int = 1 + inner.nodeCount
        override val depth: Int = 1 + inner.depth

        override fun eval(x: Double, y: Double, z: Double): Double =
            inner.eval(x, y, z) * factor

        override fun toTag(): CompoundTag = CompoundTag().apply {
            putString(KEY_TYPE, TYPE_SCALE)
            put(KEY_A, inner.toTag())
            putDouble(KEY_V, factor)
        }

        override fun summary(): String = "(${inner.summary()} * %.2f)".format(factor)
    }

    data class Bias(val inner: NoiseExpr, val offset: Double) : NoiseExpr() {
        override val nodeCount: Int = 1 + inner.nodeCount
        override val depth: Int = 1 + inner.depth

        override fun eval(x: Double, y: Double, z: Double): Double =
            inner.eval(x, y, z) + offset

        override fun toTag(): CompoundTag = CompoundTag().apply {
            putString(KEY_TYPE, TYPE_BIAS)
            put(KEY_A, inner.toTag())
            putDouble(KEY_V, offset)
        }

        override fun summary(): String = "(${inner.summary()} + %.2f)".format(offset)
    }

    data class Min(val a: NoiseExpr, val b: NoiseExpr) : NoiseExpr() {
        override val nodeCount: Int = 1 + a.nodeCount + b.nodeCount
        override val depth: Int = 1 + max(a.depth, b.depth)

        override fun eval(x: Double, y: Double, z: Double): Double =
            min(a.eval(x, y, z), b.eval(x, y, z))

        override fun toTag(): CompoundTag = binaryTag(TYPE_MIN, a, b)
        override fun summary(): String = "min(${a.summary()}, ${b.summary()})"
    }

    data class Max(val a: NoiseExpr, val b: NoiseExpr) : NoiseExpr() {
        override val nodeCount: Int = 1 + a.nodeCount + b.nodeCount
        override val depth: Int = 1 + max(a.depth, b.depth)

        override fun eval(x: Double, y: Double, z: Double): Double =
            max(a.eval(x, y, z), b.eval(x, y, z))

        override fun toTag(): CompoundTag = binaryTag(TYPE_MAX, a, b)
        override fun summary(): String = "max(${a.summary()}, ${b.summary()})"
    }

    data class Clamp(val inner: NoiseExpr, val lo: Double, val hi: Double) : NoiseExpr() {
        override val nodeCount: Int = 1 + inner.nodeCount
        override val depth: Int = 1 + inner.depth

        override fun eval(x: Double, y: Double, z: Double): Double =
            inner.eval(x, y, z).coerceIn(lo, hi)

        override fun toTag(): CompoundTag = CompoundTag().apply {
            putString(KEY_TYPE, TYPE_CLAMP)
            put(KEY_A, inner.toTag())
            putDouble(KEY_LO, lo)
            putDouble(KEY_HI, hi)
        }

        override fun summary(): String = "clamp(${inner.summary()}, %.1f, %.1f)".format(lo, hi)
    }

    data class DomainWarp(
        val inner: NoiseExpr,
        val warp: NoiseExpr,
        val strength: Double,
    ) : NoiseExpr() {
        override val nodeCount: Int = 1 + inner.nodeCount + warp.nodeCount
        override val depth: Int = 1 + max(inner.depth, warp.depth)

        override fun eval(x: Double, y: Double, z: Double): Double {
            val wx = warp.eval(x, y, z) * strength
            val wy = warp.eval(x + 31.416, y + 17.32, z - 47.19) * strength * 0.5
            val wz = warp.eval(x - 19.73, y + 53.11, z + 29.83) * strength
            return inner.eval(x + wx, y + wy, z + wz)
        }

        override fun toTag(): CompoundTag = CompoundTag().apply {
            putString(KEY_TYPE, TYPE_WARP)
            put(KEY_A, inner.toTag())
            put(KEY_B, warp.toTag())
            putDouble(KEY_V, strength)
        }

        override fun summary(): String = "warp(${inner.summary()}, s=%.1f)".format(strength)
    }

    protected fun binaryTag(type: String, a: NoiseExpr, b: NoiseExpr): CompoundTag = CompoundTag().apply {
        putString(KEY_TYPE, type)
        put(KEY_A, a.toTag())
        put(KEY_B, b.toTag())
    }

    companion object {
        const val MAX_NODES = 64
        const val MAX_DEPTH = 32

        private const val KEY_TYPE = "t"
        private const val KEY_A = "a"
        private const val KEY_B = "b"
        private const val KEY_V = "v"
        private const val KEY_LO = "lo"
        private const val KEY_HI = "hi"
        private const val KEY_SEED = "s"
        private const val KEY_FREQ = "f"
        private const val KEY_CX = "cx"
        private const val KEY_CY = "cy"
        private const val KEY_CZ = "cz"
        private const val KEY_R = "r"
        private const val KEY_R2 = "r2"

        private const val TYPE_CONST = "const"
        private const val TYPE_YGRAD = "ygrad"
        private const val TYPE_SIMPLEX2D = "s2d"
        private const val TYPE_SIMPLEX3D = "s3d"
        private const val TYPE_SPHERE = "sphere"
        private const val TYPE_TORUS = "torus"
        private const val TYPE_ADD = "add"
        private const val TYPE_MUL = "mul"
        private const val TYPE_SCALE = "scale"
        private const val TYPE_BIAS = "bias"
        private const val TYPE_MIN = "min"
        private const val TYPE_MAX = "max"
        private const val TYPE_CLAMP = "clamp"
        private const val TYPE_WARP = "warp"

        fun validate(expr: NoiseExpr): NoiseExpr {
            if (expr.nodeCount > MAX_NODES) {
                throw NoiseTooComplexException("Noise expression node count ${expr.nodeCount} exceeds limit $MAX_NODES")
            }
            if (expr.depth > MAX_DEPTH) {
                throw NoiseTooComplexException("Noise expression depth ${expr.depth} exceeds limit $MAX_DEPTH")
            }
            return expr
        }

        fun constant(v: Double): NoiseExpr = Constant(sanitizeFinite(v, 0.0).coerceIn(-1024.0, 1024.0))

        fun yGradient(yMin: Double, yMax: Double): NoiseExpr =
            YGradient(sanitizeFinite(yMin, -64.0), sanitizeFinite(yMax, 64.0))

        fun simplex2D(seed: Long, frequency: Double): NoiseExpr =
            Simplex2D(seed, sanitizeFinite(frequency, 0.05).coerceIn(1e-4, 2.0))

        fun simplex3D(seed: Long, frequency: Double): NoiseExpr =
            Simplex3D(seed, sanitizeFinite(frequency, 0.05).coerceIn(1e-4, 2.0))

        fun sphere(cx: Double, cy: Double, cz: Double, radius: Double): NoiseExpr =
            SphereSdf(
                sanitizeFinite(cx, 0.0),
                sanitizeFinite(cy, 0.0),
                sanitizeFinite(cz, 0.0),
                sanitizeFinite(radius, 8.0).coerceIn(0.5, 512.0),
            )

        fun torus(cx: Double, cy: Double, cz: Double, majorR: Double, minorR: Double): NoiseExpr =
            TorusSdf(
                sanitizeFinite(cx, 0.0),
                sanitizeFinite(cy, 0.0),
                sanitizeFinite(cz, 0.0),
                sanitizeFinite(majorR, 12.0).coerceIn(0.5, 512.0),
                sanitizeFinite(minorR, 4.0).coerceIn(0.25, 256.0),
            )

        fun add(a: NoiseExpr, b: NoiseExpr): NoiseExpr = validate(Add(a, b))
        fun mul(a: NoiseExpr, b: NoiseExpr): NoiseExpr = validate(Mul(a, b))
        fun scale(inner: NoiseExpr, factor: Double): NoiseExpr =
            validate(Scale(inner, sanitizeFinite(factor, 1.0).coerceIn(-1024.0, 1024.0)))
        fun bias(inner: NoiseExpr, offset: Double): NoiseExpr =
            validate(Bias(inner, sanitizeFinite(offset, 0.0).coerceIn(-1024.0, 1024.0)))
        fun minOf(a: NoiseExpr, b: NoiseExpr): NoiseExpr = validate(Min(a, b))
        fun maxOf(a: NoiseExpr, b: NoiseExpr): NoiseExpr = validate(Max(a, b))
        fun clamp(inner: NoiseExpr, a: Double, b: Double): NoiseExpr {
            val fa = sanitizeFinite(a, -1.0).coerceIn(-1024.0, 1024.0)
            val fb = sanitizeFinite(b, 1.0).coerceIn(-1024.0, 1024.0)
            return validate(Clamp(inner, min(fa, fb), max(fa, fb)))
        }
        fun warp(inner: NoiseExpr, warpField: NoiseExpr, strength: Double): NoiseExpr =
            validate(DomainWarp(inner, warpField, sanitizeFinite(strength, 4.0).coerceIn(-128.0, 128.0)))

        fun fromTag(tag: CompoundTag): NoiseExpr? {
            val parsed = runCatching { parseTag(tag, 1) }.getOrNull() ?: return null
            if (parsed.nodeCount > MAX_NODES || parsed.depth > MAX_DEPTH) return null
            return parsed
        }

        private fun parseTag(tag: CompoundTag, depth: Int): NoiseExpr? {
            if (depth > MAX_DEPTH) return null
            return when (tag.getString(KEY_TYPE)) {
                TYPE_CONST -> constant(tag.getDouble(KEY_V))
                TYPE_YGRAD -> yGradient(tag.getDouble(KEY_LO), tag.getDouble(KEY_HI))
                TYPE_SIMPLEX2D -> simplex2D(tag.getLong(KEY_SEED), tag.getDouble(KEY_FREQ))
                TYPE_SIMPLEX3D -> simplex3D(tag.getLong(KEY_SEED), tag.getDouble(KEY_FREQ))
                TYPE_SPHERE -> sphere(
                    tag.getDouble(KEY_CX),
                    tag.getDouble(KEY_CY),
                    tag.getDouble(KEY_CZ),
                    tag.getDouble(KEY_R),
                )
                TYPE_TORUS -> torus(
                    tag.getDouble(KEY_CX),
                    tag.getDouble(KEY_CY),
                    tag.getDouble(KEY_CZ),
                    tag.getDouble(KEY_R),
                    tag.getDouble(KEY_R2),
                )
                TYPE_ADD -> {
                    val a = child(tag, KEY_A, depth) ?: return null
                    val b = child(tag, KEY_B, depth) ?: return null
                    Add(a, b)
                }
                TYPE_MUL -> {
                    val a = child(tag, KEY_A, depth) ?: return null
                    val b = child(tag, KEY_B, depth) ?: return null
                    Mul(a, b)
                }
                TYPE_SCALE -> {
                    val a = child(tag, KEY_A, depth) ?: return null
                    Scale(a, sanitizeFinite(tag.getDouble(KEY_V), 1.0).coerceIn(-1024.0, 1024.0))
                }
                TYPE_BIAS -> {
                    val a = child(tag, KEY_A, depth) ?: return null
                    Bias(a, sanitizeFinite(tag.getDouble(KEY_V), 0.0).coerceIn(-1024.0, 1024.0))
                }
                TYPE_MIN -> {
                    val a = child(tag, KEY_A, depth) ?: return null
                    val b = child(tag, KEY_B, depth) ?: return null
                    Min(a, b)
                }
                TYPE_MAX -> {
                    val a = child(tag, KEY_A, depth) ?: return null
                    val b = child(tag, KEY_B, depth) ?: return null
                    Max(a, b)
                }
                TYPE_CLAMP -> {
                    val a = child(tag, KEY_A, depth) ?: return null
                    val lo = sanitizeFinite(tag.getDouble(KEY_LO), -1.0).coerceIn(-1024.0, 1024.0)
                    val hi = sanitizeFinite(tag.getDouble(KEY_HI), 1.0).coerceIn(-1024.0, 1024.0)
                    Clamp(a, min(lo, hi), max(lo, hi))
                }
                TYPE_WARP -> {
                    val a = child(tag, KEY_A, depth) ?: return null
                    val b = child(tag, KEY_B, depth) ?: return null
                    DomainWarp(a, b, sanitizeFinite(tag.getDouble(KEY_V), 4.0).coerceIn(-128.0, 128.0))
                }
                else -> null
            }
        }

        private fun child(parent: CompoundTag, key: String, depth: Int): NoiseExpr? {
            if (!parent.contains(key, Tag.TAG_COMPOUND.toInt())) return null
            return parseTag(parent.getCompound(key), depth + 1)
        }

        private fun sanitizeFinite(v: Double, fallback: Double): Double =
            if (v.isFinite()) v else fallback
    }
}

/**
 * Pure, stateless deterministic 2D & 3D Simplex noise functions.
 */
internal object SimplexMath {
    private val F2 = 0.5 * (sqrt(3.0) - 1.0)
    private val G2 = (3.0 - sqrt(3.0)) / 6.0
    private const val F3 = 1.0 / 3.0
    private const val G3 = 1.0 / 6.0

    private val GRAD3 = arrayOf(
        intArrayOf(1, 1, 0), intArrayOf(-1, 1, 0), intArrayOf(1, -1, 0), intArrayOf(-1, -1, 0),
        intArrayOf(1, 0, 1), intArrayOf(-1, 0, 1), intArrayOf(1, 0, -1), intArrayOf(-1, 0, -1),
        intArrayOf(0, 1, 1), intArrayOf(0, -1, 1), intArrayOf(0, 1, -1), intArrayOf(0, -1, -1),
    )

    private fun hash2(seed: Long, i: Int, j: Int): Int {
        var h = seed xor (i.toLong() * 0x9E3779B97F4A7C15UL.toLong()) xor (j.toLong() * 0xBF58476D1CE4E5B9UL.toLong())
        h = (h xor (h ushr 30)) * 0xBF58476D1CE4E5B9UL.toLong()
        h = (h xor (h ushr 27)) * 0x94D049BB133111EBUL.toLong()
        h = h xor (h ushr 31)
        return ((h ushr 32).toInt() and 0x7FFFFFFF) % 12
    }

    private fun hash3(seed: Long, i: Int, j: Int, k: Int): Int {
        var h = seed xor
            (i.toLong() * 0x9E3779B97F4A7C15UL.toLong()) xor
            (j.toLong() * 0xBF58476D1CE4E5B9UL.toLong()) xor
            (k.toLong() * 0x94D049BB133111EBUL.toLong())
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
            i1 = 1; j1 = 0
        } else {
            i1 = 0; j1 = 1
        }
        val x1 = x0 - i1 + G2
        val y1 = y0 - j1 + G2
        val x2 = x0 - 1.0 + 2.0 * G2
        val y2 = y0 - 1.0 + 2.0 * G2

        fun contrib(ix: Int, iy: Int, x: Double, y: Double): Double {
            var t0 = 0.5 - x * x - y * y
            if (t0 < 0.0) return 0.0
            t0 *= t0
            val g = GRAD3[hash2(seed, ix, iy)]
            return t0 * t0 * (g[0] * x + g[1] * y)
        }

        val sum = contrib(i, j, x0, y0) + contrib(i + i1, j + j1, x1, y1) + contrib(i + 1, j + 1, x2, y2)
        return (70.0 * sum).coerceIn(-1.0, 1.0)
    }

    fun noise3D(seed: Long, xin: Double, yin: Double, zin: Double): Double {
        val s = (xin + yin + zin) * F3
        val i = floor(xin + s).toInt()
        val j = floor(yin + s).toInt()
        val k = floor(zin + s).toInt()
        val t = (i + j + k) * G3
        val x0 = xin - (i - t)
        val y0 = yin - (j - t)
        val z0 = zin - (k - t)

        val i1: Int; val j1: Int; val k1: Int
        val i2: Int; val j2: Int; val k2: Int
        if (x0 >= y0) {
            if (y0 >= z0) { i1 = 1; j1 = 0; k1 = 0; i2 = 1; j2 = 1; k2 = 0 }
            else if (x0 >= z0) { i1 = 1; j1 = 0; k1 = 0; i2 = 1; j2 = 0; k2 = 1 }
            else { i1 = 0; j1 = 0; k1 = 1; i2 = 1; j2 = 0; k2 = 1 }
        } else {
            if (y0 < z0) { i1 = 0; j1 = 0; k1 = 1; i2 = 0; j2 = 1; k2 = 1 }
            else if (x0 < z0) { i1 = 0; j1 = 1; k1 = 0; i2 = 0; j2 = 1; k2 = 1 }
            else { i1 = 0; j1 = 1; k1 = 0; i2 = 1; j2 = 1; k2 = 0 }
        }

        val x1 = x0 - i1 + G3
        val y1 = y0 - j1 + G3
        val z1 = z0 - k1 + G3
        val x2 = x0 - i2 + 2.0 * G3
        val y2 = y0 - j2 + 2.0 * G3
        val z2 = z0 - k2 + 2.0 * G3
        val x3 = x0 - 1.0 + 3.0 * G3
        val y3 = y0 - 1.0 + 3.0 * G3
        val z3 = z0 - 1.0 + 3.0 * G3

        fun contrib(ix: Int, iy: Int, iz: Int, x: Double, y: Double, z: Double): Double {
            var t0 = 0.6 - x * x - y * y - z * z
            if (t0 < 0.0) return 0.0
            t0 *= t0
            val g = GRAD3[hash3(seed, ix, iy, iz)]
            return t0 * t0 * (g[0] * x + g[1] * y + g[2] * z)
        }

        val sum = contrib(i, j, k, x0, y0, z0) +
            contrib(i + i1, j + j1, k + k1, x1, y1, z1) +
            contrib(i + i2, j + j2, k + k2, x2, y2, z2) +
            contrib(i + 1, j + 1, k + 1, x3, y3, z3)
        return (32.0 * sum).coerceIn(-1.0, 1.0)
    }
}

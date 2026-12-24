package cn.xm1221.MieHexRevolution.ideawork.noise

import com.mojang.serialization.MapCodec
import net.minecraft.util.KeyDispatchDataCodec
import net.minecraft.world.level.ChunkPos
import net.minecraft.world.level.levelgen.DensityFunction
import net.minecraft.world.level.levelgen.DensityFunctions
import net.minecraft.world.level.levelgen.NoiseChunk

/**
 * Pure 2D [DensityFunction.SimpleFunction] evaluating a [NoiseMap] column for [channel].
 */
class NoiseMap2DDensityFunction(
    val map: NoiseMap,
    val channel: NoiseChannel,
    val wavelengthScale: Double = 1.0,
) : DensityFunction.SimpleFunction {

    override fun compute(ctx: DensityFunction.FunctionContext): Double =
        if (channel == NoiseChannel.HEIGHT) {
            map.sampleForChannel(ctx.blockX().toDouble(), ctx.blockZ().toDouble(), channel, wavelengthScale)
        } else {
            map.sampleClimateChannel(ctx.blockX().toDouble(), ctx.blockZ().toDouble(), channel, wavelengthScale)
        }

    override fun minValue(): Double = channel.minPhysical

    override fun maxValue(): Double = channel.maxPhysical

    override fun codec(): KeyDispatchDataCodec<out DensityFunction> =
        KeyDispatchDataCodec.of(MapCodec.unit(this))
}

/**
 * Exact 1×1-block 2D column cache for [NoiseChunk] generation.
 *
 * Unlike `DensityFunctions.flatCache` (which snaps `(x, z)` to 4×4 biome quarts and produces
 * 4×4 square vertical pillars when evaluated directly in `finalDensity`), this evaluates every
 * `(blockX, blockZ)` column at exact 1-block precision while caching all 256 columns of the
 * active chunk so each column is sampled once across all Y levels.
 *
 * Outside a single-threaded [NoiseChunk] context (e.g. concurrent `getBaseHeight` calls on
 * `SinglePointContext`), this delegates directly to the stateless [inner] function.
 */
class BlockColumnCache2DDensityFunction(
    private val inner: DensityFunction,
) : DensityFunction {
    private val keys = LongArray(256) { ChunkPos.INVALID_CHUNK_POS }
    private val values = DoubleArray(256)

    override fun compute(ctx: DensityFunction.FunctionContext): Double {
        if (ctx !is NoiseChunk) {
            return inner.compute(ctx)
        }
        val bx = ctx.blockX()
        val bz = ctx.blockZ()
        val slot = ((bx and 15) shl 4) or (bz and 15)
        val key = ChunkPos.asLong(bx, bz)
        if (keys[slot] == key) return values[slot]
        val v = inner.compute(ctx)
        keys[slot] = key
        values[slot] = v
        return v
    }

    override fun fillArray(doubles: DoubleArray, provider: DensityFunction.ContextProvider) {
        provider.fillAllDirectly(doubles, this)
    }

    override fun mapAll(visitor: DensityFunction.Visitor): DensityFunction =
        visitor.apply(BlockColumnCache2DDensityFunction(inner.mapAll(visitor)))

    override fun minValue(): Double = inner.minValue()

    override fun maxValue(): Double = inner.maxValue()

    override fun codec(): KeyDispatchDataCodec<out DensityFunction> =
        KeyDispatchDataCodec.of(MapCodec.unit(this))
}

/**
 * Computes `(heightFn(x, z) - y) * invScale` clamped to `[minClamp, maxClamp]`.
 *
 * Delegates [mapAll] to [heightFn] so per-chunk caches stay isolated inside each `NoiseChunk`.
 */
class HeightDeltaDensityFunction(
    private val heightFn: DensityFunction,
    private val invScale: Double,
    private val minClamp: Double,
    private val maxClamp: Double,
) : DensityFunction {

    override fun compute(ctx: DensityFunction.FunctionContext): Double =
        ((heightFn.compute(ctx) - ctx.blockY().toDouble()) * invScale).coerceIn(minClamp, maxClamp)

    override fun fillArray(doubles: DoubleArray, provider: DensityFunction.ContextProvider) {
        provider.fillAllDirectly(doubles, this)
    }

    override fun mapAll(visitor: DensityFunction.Visitor): DensityFunction =
        visitor.apply(HeightDeltaDensityFunction(heightFn.mapAll(visitor), invScale, minClamp, maxClamp))

    override fun minValue(): Double = minClamp

    override fun maxValue(): Double = maxClamp

    override fun codec(): KeyDispatchDataCodec<out DensityFunction> =
        KeyDispatchDataCodec.of(MapCodec.unit(this))
}

/**
 * Deterministic fallback 2D climate density function used when multiple biomes are sealed
 * into a [RealmBlueprint] without an explicit T/M/C [NoiseMap].
 */
class DefaultClimateDensityFunction(
    val channel: NoiseChannel,
    val seed: Long,
    val biomeScale: RealmBiomeScale = RealmBiomeScale.NORMAL,
) : DensityFunction.SimpleFunction {

    override fun compute(ctx: DensityFunction.FunctionContext): Double =
        RealmBlueprint.defaultClimateNoise(channel, ctx.blockX().toDouble(), ctx.blockZ().toDouble(), seed, biomeScale)

    override fun minValue(): Double = -1.0

    override fun maxValue(): Double = 1.0

    override fun codec(): KeyDispatchDataCodec<out DensityFunction> =
        KeyDispatchDataCodec.of(MapCodec.unit(this))
}

object NoiseMapDensityFunctions {
    /**
     * Exact per-block 2D height function with a 256-slot chunk-column cache.
     * Never uses 4×4 `flatCache` so hills, slopes, and painted peaks stay 1-block smooth.
     */
    fun height2D(map: NoiseMap, wavelengthScale: Double = 1.0): DensityFunction =
        BlockColumnCache2DDensityFunction(NoiseMap2DDensityFunction(map, NoiseChannel.HEIGHT, wavelengthScale))

    /**
     * 2D cached density function for a [NoiseChannel]:
     * - [NoiseChannel.HEIGHT] uses exact per-block [BlockColumnCache2DDensityFunction].
     * - Biome climate channels (`T / M / C / E / W`) use vanilla `DensityFunctions.flatCache`
     *   (matching `NoiseRouterData`, since MC stores biomes at 4×4×4 quarts and smooths borders via `BiomeManager`).
     */
    fun cached2D(map: NoiseMap, channel: NoiseChannel, wavelengthScale: Double = 1.0): DensityFunction =
        if (channel == NoiseChannel.HEIGHT) {
            height2D(map, wavelengthScale)
        } else {
            DensityFunctions.flatCache(NoiseMap2DDensityFunction(map, channel, wavelengthScale))
        }

    fun defaultClimate2D(
        channel: NoiseChannel,
        seed: Long,
        biomeScale: RealmBiomeScale = RealmBiomeScale.NORMAL,
    ): DensityFunction =
        DensityFunctions.flatCache(DefaultClimateDensityFunction(channel, seed, biomeScale))

    fun terrainDensity(cachedHeight: DensityFunction): DensityFunction =
        HeightDeltaDensityFunction(cachedHeight, 1.0 / 16.0, -64.0, 64.0)

    fun derivedDepth(cachedHeight: DensityFunction): DensityFunction =
        HeightDeltaDensityFunction(cachedHeight, 1.0 / 128.0, -2.0, 2.0)
}

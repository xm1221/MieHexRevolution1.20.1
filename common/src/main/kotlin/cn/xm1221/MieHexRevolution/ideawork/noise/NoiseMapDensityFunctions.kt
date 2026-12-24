package cn.xm1221.MieHexRevolution.ideawork.noise

import com.mojang.serialization.MapCodec
import net.minecraft.util.KeyDispatchDataCodec
import net.minecraft.world.level.levelgen.DensityFunction
import net.minecraft.world.level.levelgen.DensityFunctions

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
 * Computes `(heightFn(x, z) - y) * invScale` clamped to `[minClamp, maxClamp]`.
 *
 * Delegates [mapAll] to [heightFn] so wrapped `DensityFunctions.flatCache` instances stay
 * properly initialized inside `NoiseChunk`.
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
    fun cached2D(map: NoiseMap, channel: NoiseChannel, wavelengthScale: Double = 1.0): DensityFunction =
        DensityFunctions.flatCache(NoiseMap2DDensityFunction(map, channel, wavelengthScale))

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

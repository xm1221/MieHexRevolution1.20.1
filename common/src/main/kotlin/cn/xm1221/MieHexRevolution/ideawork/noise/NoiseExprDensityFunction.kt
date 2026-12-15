package cn.xm1221.MieHexRevolution.ideawork.noise

import com.mojang.serialization.MapCodec
import net.minecraft.util.KeyDispatchDataCodec
import net.minecraft.world.level.levelgen.DensityFunction

/**
 * Pure stateless [DensityFunction.SimpleFunction] adapter evaluating a [NoiseExpr] tree
 * safely inside Minecraft's async worldgen worker threads.
 */
class NoiseExprDensityFunction(
    val expr: NoiseExpr,
) : DensityFunction.SimpleFunction {

    override fun compute(ctx: DensityFunction.FunctionContext): Double =
        expr.eval(ctx.blockX().toDouble(), ctx.blockY().toDouble(), ctx.blockZ().toDouble())

    override fun minValue(): Double = -64.0

    override fun maxValue(): Double = 64.0

    override fun codec(): KeyDispatchDataCodec<out DensityFunction> =
        KeyDispatchDataCodec.of(MapCodec.unit(this))
}

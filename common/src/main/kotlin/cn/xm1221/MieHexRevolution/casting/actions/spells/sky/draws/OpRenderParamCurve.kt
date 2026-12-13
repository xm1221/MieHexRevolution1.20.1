package cn.xm1221.MieHexRevolution.casting.actions.spells.sky.draws

import at.petrak.hexcasting.api.casting.castables.Action
import at.petrak.hexcasting.api.casting.eval.CastingEnvironment
import at.petrak.hexcasting.api.casting.eval.OperationResult
import at.petrak.hexcasting.api.casting.eval.vm.CastingImage
import at.petrak.hexcasting.api.casting.eval.vm.FrameEvaluate
import at.petrak.hexcasting.api.casting.eval.vm.SpellContinuation
import at.petrak.hexcasting.api.casting.getDouble
import at.petrak.hexcasting.api.casting.getList
import at.petrak.hexcasting.api.casting.iota.DoubleIota
import at.petrak.hexcasting.api.casting.mishaps.MishapInvalidIota
import at.petrak.hexcasting.api.casting.mishaps.MishapNotEnoughArgs
import at.petrak.hexcasting.api.utils.TreeList
import at.petrak.hexcasting.common.lib.hex.HexEvalSounds
import cn.xm1221.MieHexRevolution.api.casting.mishap.MishapRenderLimit
import cn.xm1221.MieHexRevolution.casting.frame.FrameParamCurve
import cn.xm1221.MieLib.config.MielibServerConfig
import cn.xm1221.MieLib.render.MieRenderException
import net.minecraft.Util

/**
 * 参数方程曲线：`[fn: List<Pattern>, tStart: Double, tEnd: Double, steps: Int, style: List, durationSec: Double] -> id`
 */
class OpRenderParamCurve : Action {
    private val argc = 6

    override fun operate(
        env: CastingEnvironment,
        image: CastingImage,
        continuation: SpellContinuation,
    ): OperationResult {
        val stack = image.stack.toMutableList()
        if (argc > stack.size) throw MishapNotEnoughArgs(argc, stack.size)
        val args = stack.takeLast(argc)
        repeat(argc) { stack.removeLast() }

        val code = args.getList(0, argc)
        val tStart = args.getDouble(1, argc)
        val tEnd = args.getDouble(2, argc)
        if (!tStart.isFinite()) throw MishapInvalidIota.of(args[1], argc - 2, "double")
        if (!tEnd.isFinite()) throw MishapInvalidIota.of(args[2], argc - 3, "double")

        val stepsLong = AbstractDraw.parseWholePositiveId(args[3], argc - 4, "int.positive")
        val maxPoints = MielibServerConfig.config.renderMaxPointsPerShape.coerceAtLeast(2)
        if (stepsLong < 2L) throw MishapInvalidIota.of(args[3], argc - 4, "int.positive")
        if (stepsLong > maxPoints.toLong()) {
            throw MishapRenderLimit(
                MieRenderException.Reason.INVALID_SHAPE,
                "Too many samples: $stepsLong/$maxPoints",
            )
        }
        val steps = stepsLong.toInt()

        val style = AbstractDraw.parseStyle(args, 4, argc, env)
        val (durationTicks, effSec) = AbstractDraw.parseDuration(args, 5, argc)
        if (durationTicks < 0L) {
            AbstractDraw.precheckPermanentLimit(env, env.castingEntity?.uuid ?: Util.NIL_UUID)
        }

        val baseStack = TreeList.from(stack)
        val frame = FrameParamCurve(
            code = code,
            tStart = tStart,
            tEnd = tEnd,
            steps = steps,
            nextIdx = 1,
            style = style,
            durationTicks = durationTicks,
            effSec = effSec,
            baseStack = baseStack,
            accPoints = emptyList(),
        )
        val newCont = continuation
            .pushFrame(frame)
            .pushFrame(FrameEvaluate(code, true))

        return OperationResult(
            image.withUsedOp().copy(stack = baseStack.appended(DoubleIota(tStart))),
            sideEffects = emptyList(),
            newContinuation = newCont,
            sound = HexEvalSounds.THOTH.get(),
        )
    }
}

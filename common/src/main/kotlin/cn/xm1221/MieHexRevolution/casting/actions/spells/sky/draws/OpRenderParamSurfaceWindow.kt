package cn.xm1221.MieHexRevolution.casting.actions.spells.sky.draws

import at.petrak.hexcasting.api.casting.castables.Action
import at.petrak.hexcasting.api.casting.eval.CastingEnvironment
import at.petrak.hexcasting.api.casting.eval.OperationResult
import at.petrak.hexcasting.api.casting.eval.vm.CastingImage
import at.petrak.hexcasting.api.casting.eval.vm.FrameEvaluate
import at.petrak.hexcasting.api.casting.eval.vm.SpellContinuation
import at.petrak.hexcasting.api.casting.getList
import at.petrak.hexcasting.api.casting.iota.DoubleIota
import at.petrak.hexcasting.api.casting.mishaps.MishapNotEnoughArgs
import at.petrak.hexcasting.common.lib.hex.HexEvalSounds
import cn.xm1221.MieHexRevolution.api.casting.mishap.MishapRenderLimit
import cn.xm1221.MieHexRevolution.casting.frame.FrameParamSurface
import cn.xm1221.MieLib.config.MielibServerConfig
import cn.xm1221.MieLib.render.MieRenderException
import net.minecraft.Util

/**
 * 参数曲面观察窗：
 * `[fn: List<Pattern>, uSpec: [u0, u1, uSteps], vSpec: [v0, v1, vSteps], targetSpec: List, style: List, durationSec: Double] -> RenderIota`
 */
class OpRenderParamSurfaceWindow : Action {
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
        val (uStart, uEnd, uSteps) = OpRenderParamSurface.parseRangeSpec(args, 1, argc)
        val (vStart, vEnd, vSteps) = OpRenderParamSurface.parseRangeSpec(args, 2, argc)

        val maxPoints = MielibServerConfig.config.renderMaxPointsPerShape.coerceAtLeast(4)
        val total = uSteps.toLong() * vSteps.toLong()
        if (total > maxPoints.toLong()) {
            throw MishapRenderLimit(
                MieRenderException.Reason.INVALID_SHAPE,
                "Too many surface samples: $total/$maxPoints",
            )
        }

        val windowTarget = AbstractDraw.parseWindowTarget(args, 3, argc, env)
        val style = AbstractDraw.parseStyle(args, 4, argc, env)
        val (durationTicks, effSec) = AbstractDraw.parseDuration(args, 5, argc)
        if (durationTicks < 0L) {
            AbstractDraw.precheckPermanentLimit(env, env.castingEntity?.uuid ?: Util.NIL_UUID)
        }

        val baseStack = stack.toList()
        val frame = FrameParamSurface(
            code = code,
            uStart = uStart,
            uEnd = uEnd,
            uSteps = uSteps,
            vStart = vStart,
            vEnd = vEnd,
            vSteps = vSteps,
            nextLinearIdx = 1,
            style = style,
            durationTicks = durationTicks,
            effSec = effSec,
            baseStack = baseStack,
            accPoints = emptyList(),
            windowTarget = windowTarget,
        )
        val newCont = continuation
            .pushFrame(frame)
            .pushFrame(FrameEvaluate(code, true))

        return OperationResult(
            image.copy(stack = baseStack + DoubleIota(uStart) + DoubleIota(vStart)),
            sideEffects = emptyList(),
            newContinuation = newCont,
            sound = HexEvalSounds.THOTH,
        )
    }
}

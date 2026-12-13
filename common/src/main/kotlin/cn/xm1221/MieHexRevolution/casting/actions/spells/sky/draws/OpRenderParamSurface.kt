package cn.xm1221.MieHexRevolution.casting.actions.spells.sky.draws

import at.petrak.hexcasting.api.casting.castables.Action
import at.petrak.hexcasting.api.casting.eval.CastingEnvironment
import at.petrak.hexcasting.api.casting.eval.OperationResult
import at.petrak.hexcasting.api.casting.eval.vm.CastingImage
import at.petrak.hexcasting.api.casting.eval.vm.FrameEvaluate
import at.petrak.hexcasting.api.casting.eval.vm.SpellContinuation
import at.petrak.hexcasting.api.casting.getList
import at.petrak.hexcasting.api.casting.iota.DoubleIota
import at.petrak.hexcasting.api.casting.iota.Iota
import at.petrak.hexcasting.api.casting.mishaps.MishapInvalidIota
import at.petrak.hexcasting.api.casting.mishaps.MishapNotEnoughArgs
import at.petrak.hexcasting.api.utils.TreeList
import at.petrak.hexcasting.common.lib.hex.HexEvalSounds
import cn.xm1221.MieHexRevolution.api.casting.mishap.MishapRenderLimit
import cn.xm1221.MieHexRevolution.casting.frame.FrameParamSurface
import cn.xm1221.MieLib.config.MielibServerConfig
import cn.xm1221.MieLib.render.MieRenderException
import net.minecraft.Util

/**
 * 参数方程曲面：`[fn: List<Pattern>, uSpec: [u0, u1, uSteps], vSpec: [v0, v1, vSteps], style: List, durationSec: Double] -> id`
 */
class OpRenderParamSurface : Action {
    private val argc = 5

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
        val (uStart, uEnd, uSteps) = parseRangeSpec(args, 1, argc)
        val (vStart, vEnd, vSteps) = parseRangeSpec(args, 2, argc)

        val maxPoints = MielibServerConfig.config.renderMaxPointsPerShape.coerceAtLeast(4)
        val total = uSteps.toLong() * vSteps.toLong()
        if (total > maxPoints.toLong()) {
            throw MishapRenderLimit(
                MieRenderException.Reason.INVALID_SHAPE,
                "Too many surface samples: $total/$maxPoints",
            )
        }

        val style = AbstractDraw.parseStyle(args, 3, argc, env)
        val (durationTicks, effSec) = AbstractDraw.parseDuration(args, 4, argc)
        if (durationTicks < 0L) {
            AbstractDraw.precheckPermanentLimit(env, env.castingEntity?.uuid ?: Util.NIL_UUID)
        }

        val baseStack = TreeList.from(stack)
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
        )
        val newCont = continuation
            .pushFrame(frame)
            .pushFrame(FrameEvaluate(code, true))

        return OperationResult(
            image.withUsedOp().copy(stack = baseStack.appended(DoubleIota(uStart)).appended(DoubleIota(vStart))),
            sideEffects = emptyList(),
            newContinuation = newCont,
            sound = HexEvalSounds.THOTH.get(),
        )
    }

    companion object {
        fun parseRangeSpec(args: List<Iota>, idx: Int, argc: Int): Triple<Double, Double, Int> {
            val list = args.getList(idx, argc).toList()
            val revIdx = argc - 1 - idx
            if (list.size != 3) {
                throw MishapInvalidIota.of(args[idx], revIdx, "render_range_spec")
            }
            val a = list[0]
            val b = list[1]
            val c = list[2]
            if (a !is DoubleIota || b !is DoubleIota || !a.double.isFinite() || !b.double.isFinite()) {
                throw MishapInvalidIota.of(args[idx], revIdx, "render_range_spec")
            }
            val stepsLong = AbstractDraw.parseWholePositiveId(c, revIdx, "render_range_spec")
            if (stepsLong < 2L || stepsLong > 1024L) {
                throw MishapInvalidIota.of(args[idx], revIdx, "render_range_spec")
            }
            return Triple(a.double, b.double, stepsLong.toInt())
        }
    }
}

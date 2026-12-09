package cn.xm1221.MieHexRevolution.casting.actions.useful.hexextra

import at.petrak.hexcasting.api.casting.SpellList
import at.petrak.hexcasting.api.casting.castables.Action
import at.petrak.hexcasting.api.casting.eval.CastingEnvironment
import at.petrak.hexcasting.api.casting.eval.OperationResult
import at.petrak.hexcasting.api.casting.eval.vm.CastingImage
import at.petrak.hexcasting.api.casting.eval.vm.FrameEvaluate
import at.petrak.hexcasting.api.casting.eval.vm.FrameFinishEval
import at.petrak.hexcasting.api.casting.eval.vm.SpellContinuation
import at.petrak.hexcasting.api.casting.evaluatable
import at.petrak.hexcasting.api.casting.getPositiveInt
import at.petrak.hexcasting.api.casting.iota.Iota
import at.petrak.hexcasting.api.casting.mishaps.MishapEvalTooMuch
import at.petrak.hexcasting.api.casting.mishaps.MishapNotEnoughArgs
import at.petrak.hexcasting.common.lib.hex.HexEvalSounds

class OpLLKLoop : Action {
    override fun operate(env: CastingEnvironment, image: CastingImage, continuation: SpellContinuation): OperationResult {
        val stack = image.stack.toMutableList()
        if (stack.size < 2) {
            throw MishapNotEnoughArgs(2, stack.size)
        }
        val args = stack.takeLast(2)
        repeat(2) { stack.removeLast() }
        val repeat = args.getPositiveInt(0, 2)
        val iota = args[1]
        val maxRepeat = minOf(env.maxOpCount().coerceAtLeast(1), MAX_REPEAT)
        if (repeat > maxRepeat) {
            throw MishapEvalTooMuch()
        }
        return exec(env, image, continuation, stack, iota, repeat)
    }

    fun exec(
        env: CastingEnvironment,
        image: CastingImage,
        continuation: SpellContinuation,
        newStack: MutableList<Iota>,
        iota: Iota,
        repeat: Int,
    ): OperationResult {
        // also, never make a break boundary when evaluating just one pattern
        val instrs = evaluatable(iota, 0)
        var newCont =
            if (instrs.left().isPresent || (continuation is SpellContinuation.NotDone && continuation.frame is FrameFinishEval)) {
                continuation
            } else {
                continuation.pushFrame(FrameFinishEval) // install a break-boundary after eval
            }

        val instrsList = instrs.map({ SpellList.LList(0, listOf(it)) }, { it })

        val frame = FrameEvaluate(instrsList, true)
        repeat(repeat) { newCont = newCont.pushFrame(frame) }
        val image2 = image.withUsedOp().copy(stack = newStack)
        return OperationResult(image2, listOf(), newCont, HexEvalSounds.HERMES)
    }

    companion object {
        private const val MAX_REPEAT = 10000
    }
}
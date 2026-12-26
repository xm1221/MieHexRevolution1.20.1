package cn.xm1221.MieHexRevolution.casting.actions.useful.list

import at.petrak.hexcasting.api.HexAPI
import at.petrak.hexcasting.api.casting.castables.Action
import at.petrak.hexcasting.api.casting.eval.CastingEnvironment
import at.petrak.hexcasting.api.casting.eval.OperationResult
import at.petrak.hexcasting.api.casting.eval.vm.CastingImage
import at.petrak.hexcasting.api.casting.eval.vm.FrameEvaluate
import at.petrak.hexcasting.api.casting.eval.vm.FrameFinishEval
import at.petrak.hexcasting.api.casting.eval.vm.SpellContinuation
import at.petrak.hexcasting.api.casting.getList
import at.petrak.hexcasting.api.casting.iota.Iota
import at.petrak.hexcasting.api.casting.iota.IotaType
import at.petrak.hexcasting.api.casting.iota.NullIota
import at.petrak.hexcasting.api.casting.mishaps.MishapNotEnoughArgs
import at.petrak.hexcasting.common.lib.hex.HexEvalSounds
import cn.xm1221.MieHexRevolution.casting.frame.PushFrame
import net.minecraft.nbt.Tag

class OpEvalRaven : Action {
    val argc: Int
        get() = 1

    override fun operate(
        env: CastingEnvironment,
        image: CastingImage,
        continuation: SpellContinuation,
    ): OperationResult {
        val stack = image.stack.toMutableList()
        if (this.argc > stack.size) {
            throw MishapNotEnoughArgs(this.argc, stack.size)
        }
        val args = stack.takeLast(this.argc)
        repeat(this.argc) { stack.removeLast() }
        val code = args.getList(0, argc)

        val ravenmind: Iota = if (image.userData.contains(HexAPI.RAVENMIND_USERDATA, Tag.TAG_COMPOUND.toInt())) {
            IotaType.deserialize(image.userData.getCompound(HexAPI.RAVENMIND_USERDATA), env.world)
        } else {
            NullIota()
        }

        val isolatedStack = listOf(ravenmind)
        val pushFrame = PushFrame(stack.toList())
        val frameEvaluate = FrameEvaluate(code, true)
        val newCont = continuation
            .pushFrame(pushFrame)
            .pushFrame(FrameFinishEval)
            .pushFrame(frameEvaluate)

        return OperationResult(
            image.withUsedOp().copy(stack = isolatedStack),
            sideEffects = listOf(),
            newContinuation = newCont,
            sound = HexEvalSounds.HERMES,
        )
    }
}

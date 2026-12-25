package cn.xm1221.MieHexRevolution.networking.msg

import net.minecraft.core.BlockPos
import net.minecraft.network.FriendlyByteBuf

/**
 * C2S control action dispatched from the unified World Keystone Sanctum GUI.
 */
data class MsgKeystoneActionC2S(
    val pos: BlockPos,
    val action: Action,
    val intArg: Int = 0,
) : Miehex_revolutionMessageC2S {

    enum class Action {
        SET_RADIUS,
        SET_SEA_LEVEL,
        SET_SKY_PRESET,
        SET_BIOME_SCALE,
        SET_DAY_CYCLE,
        IMPRINT_DAY_CYCLE,
        DEPOSIT_FROM_INVENTORY,
        IMPRINT_NOISE_CHANNEL,
        CLEAR_NOISE_CHANNEL,
        CYCLE_NOISE_WAVELENGTH,
        IMPRINT_SKY_COLOR,
        CLEAR_SKY_COLOR,
        GENERATE_NOISE_CHANNEL,
        TOGGLE_GATE_ACCESS,
    }

    companion object : Miehex_revolutionMessageCompanion<MsgKeystoneActionC2S> {
        override val type = MsgKeystoneActionC2S::class.java

        override fun decode(buf: FriendlyByteBuf) = MsgKeystoneActionC2S(
            pos = buf.readBlockPos(),
            action = buf.readEnum(Action::class.java),
            intArg = buf.readVarInt(),
        )

        override fun MsgKeystoneActionC2S.encode(buf: FriendlyByteBuf) {
            buf.writeBlockPos(pos)
            buf.writeEnum(action)
            buf.writeVarInt(intArg)
        }
    }
}

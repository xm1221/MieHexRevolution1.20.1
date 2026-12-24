package cn.xm1221.MieHexRevolution.networking.msg

import net.minecraft.network.FriendlyByteBuf

/**
 * S2C cue triggering the first-person vertical spatial rift curtain transition and smooth FOV
 * decompression breath when a player steps through a Realm Keystone or return gate.
 */
data class MsgRealmTransitionS2C(
    val primaryRgb: Int,
    val secondaryRgb: Int,
    val entering: Boolean,
) : Miehex_revolutionMessageS2C {

    companion object : Miehex_revolutionMessageCompanion<MsgRealmTransitionS2C> {
        override val type = MsgRealmTransitionS2C::class.java

        override fun decode(buf: FriendlyByteBuf) = MsgRealmTransitionS2C(
            primaryRgb = buf.readInt() and 0xFFFFFF,
            secondaryRgb = buf.readInt() and 0xFFFFFF,
            entering = buf.readBoolean(),
        )

        override fun MsgRealmTransitionS2C.encode(buf: FriendlyByteBuf) {
            buf.writeInt(primaryRgb and 0xFFFFFF)
            buf.writeInt(secondaryRgb and 0xFFFFFF)
            buf.writeBoolean(entering)
        }
    }
}

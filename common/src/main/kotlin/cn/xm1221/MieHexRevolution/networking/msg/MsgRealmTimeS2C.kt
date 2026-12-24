package cn.xm1221.MieHexRevolution.networking.msg

import net.minecraft.network.FriendlyByteBuf
import net.minecraft.resources.ResourceLocation

/**
 * S2C sync of an Idea Realm's custom day-night cycle period and current dayTime so client sun,
 * moon, sky brightness, and vanilla Clock needles advance smoothly at the exact configured rate.
 */
data class MsgRealmTimeS2C(
    val dimension: ResourceLocation,
    val dayCycleTicks: Long,
    val dayTime: Double,
) : Miehex_revolutionMessageS2C {
    companion object : Miehex_revolutionMessageCompanion<MsgRealmTimeS2C> {
        override val type = MsgRealmTimeS2C::class.java

        override fun decode(buf: FriendlyByteBuf) = MsgRealmTimeS2C(
            dimension = buf.readResourceLocation(),
            dayCycleTicks = buf.readVarLong(),
            dayTime = buf.readDouble(),
        )

        override fun MsgRealmTimeS2C.encode(buf: FriendlyByteBuf) {
            buf.writeResourceLocation(dimension)
            buf.writeVarLong(dayCycleTicks)
            buf.writeDouble(dayTime)
        }
    }
}

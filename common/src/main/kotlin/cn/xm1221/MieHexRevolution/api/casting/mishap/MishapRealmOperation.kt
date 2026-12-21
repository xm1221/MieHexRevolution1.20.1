package cn.xm1221.MieHexRevolution.api.casting.mishap

import at.petrak.hexcasting.api.casting.eval.CastingEnvironment
import at.petrak.hexcasting.api.casting.iota.Iota
import at.petrak.hexcasting.api.casting.mishaps.Mishap
import at.petrak.hexcasting.api.pigment.FrozenPigment
import net.minecraft.network.chat.Component
import net.minecraft.world.item.DyeColor

/**
 * Mishap raised by IdeaWork realm/genesis/noise spells on quota, ACL, or validation failure.
 */
class MishapRealmOperation(
    val reason: Reason,
    val detail: String = "",
) : Mishap() {
    enum class Reason {
        LIMIT_EXCEEDED,
        NOT_FOUND,
        ACCESS_DENIED,
        NOT_OWNER,
        OPERATION_FAILED,
        NOISE_TOO_COMPLEX,
        INFINITE_DISABLED,
        BIOME_LIMIT_EXCEEDED,
        DUPLICATE_BIOME,
        NOT_KEYSTONE,
        KEYSTONE_NOT_READY,
        KEYSTONE_LOCKED,
        INVALID_RADIUS,
    }

    override fun accentColor(env: CastingEnvironment, errorCtx: Context): FrozenPigment =
        dyeColor(DyeColor.CYAN)

    override fun execute(env: CastingEnvironment, errorCtx: Context, stack: MutableList<Iota>) {
        env.mishapEnvironment.blind(40)
    }

    override fun errorMessage(env: CastingEnvironment, errorCtx: Context): Component =
        Component.translatable("hexcasting.mishap.miehex_revolution.realm.${reason.name.lowercase()}", detail)
}

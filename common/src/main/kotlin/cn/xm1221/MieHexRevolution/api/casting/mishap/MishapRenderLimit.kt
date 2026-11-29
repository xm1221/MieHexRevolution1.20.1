package cn.xm1221.MieHexRevolution.api.casting.mishap

import at.petrak.hexcasting.api.casting.eval.CastingEnvironment
import at.petrak.hexcasting.api.casting.iota.Iota
import at.petrak.hexcasting.api.casting.mishaps.Mishap
import at.petrak.hexcasting.api.pigment.FrozenPigment
import cn.xm1221.MieLib.render.MieRenderException
import net.minecraft.network.chat.Component
import net.minecraft.world.item.DyeColor

/**
 * 当自定义渲染法术超出服务端限额或目标全息景无效时触发的施法事故。
 */
class MishapRenderLimit(
    val reason: MieRenderException.Reason,
    val detail: String = "",
) : Mishap() {
    override fun accentColor(env: CastingEnvironment, errorCtx: Context): FrozenPigment =
        dyeColor(DyeColor.MAGENTA)

    override fun execute(env: CastingEnvironment, errorCtx: Context, stack: MutableList<Iota>) {
        env.mishapEnvironment.blind(40)
    }

    override fun errorMessage(env: CastingEnvironment, errorCtx: Context): Component =
        Component.translatable("hexcasting.mishap.miehex_revolution.render.${reason.name.lowercase()}", detail)

    companion object {
        fun from(e: MieRenderException): MishapRenderLimit =
            MishapRenderLimit(e.reason, e.message ?: "")
    }
}

package cn.xm1221.MieHexRevolution.api.casting.iota

import at.petrak.hexcasting.api.casting.iota.Iota
import at.petrak.hexcasting.api.casting.iota.IotaType
import cn.xm1221.MieHexRevolution.ideawork.noise.NoiseExpr
import net.minecraft.ChatFormatting
import net.minecraft.nbt.CompoundTag
import net.minecraft.nbt.Tag
import net.minecraft.network.chat.Component
import net.minecraft.network.chat.HoverEvent
import net.minecraft.network.chat.Style
import net.minecraft.network.chat.TextColor
import net.minecraft.server.level.ServerLevel

/**
 * First-class spatial scalar field / SDF expression Iota.
 */
class NoiseIota(val expr: NoiseExpr) : Iota(Type, expr) {

    override fun isTruthy(): Boolean = true

    override fun toleratesOther(that: Iota?): Boolean =
        that is NoiseIota && this.expr == that.expr

    override fun serialize(): CompoundTag = CompoundTag().apply {
        put(KEY_EXPR, expr.toTag())
        putInt(KEY_NODES, expr.nodeCount)
        putString(KEY_SUMMARY, expr.summary().take(96))
    }

    object Type : IotaType<NoiseIota>() {
        override fun deserialize(tag: Tag?, world: ServerLevel?): NoiseIota? {
            if (tag !is CompoundTag) return null
            if (!tag.contains(KEY_EXPR, Tag.TAG_COMPOUND.toInt())) return null
            val expr = NoiseExpr.fromTag(tag.getCompound(KEY_EXPR)) ?: return null
            return NoiseIota(expr)
        }

        override fun display(tag: Tag?): Component {
            val ctag = tag as? CompoundTag
                ?: return Component.literal("≈ Noise").withStyle(ChatFormatting.AQUA)
            val nodes = if (ctag.contains(KEY_NODES)) ctag.getInt(KEY_NODES).coerceAtLeast(1) else 1
            val summary = ctag.getString(KEY_SUMMARY).ifEmpty { "field" }

            val tooltip = Component.literal("")
                .append(Component.literal("Noise Field ($nodes/${NoiseExpr.MAX_NODES} nodes)").withStyle(ChatFormatting.WHITE))
                .append("\n")
                .append(Component.literal(summary).withStyle(ChatFormatting.GRAY))

            val style = Style.EMPTY
                .withColor(TextColor.fromRgb(COLOR_RGB))
                .withHoverEvent(HoverEvent(HoverEvent.Action.SHOW_TEXT, tooltip))
            return Component.literal("≈ Noise[$nodes]").withStyle(style)
        }

        override fun color(): Int = (0xFF shl 24) or COLOR_RGB
    }

    companion object {
        const val COLOR_RGB = 0x62E6B8

        private const val KEY_EXPR = "expr"
        private const val KEY_NODES = "nodes"
        private const val KEY_SUMMARY = "summary"
    }
}

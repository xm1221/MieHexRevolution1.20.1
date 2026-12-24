package cn.xm1221.MieHexRevolution.api.casting.iota

import at.petrak.hexcasting.api.casting.iota.Iota
import at.petrak.hexcasting.api.casting.iota.IotaType
import cn.xm1221.MieHexRevolution.ideawork.noise.NoiseMap
import cn.xm1221.MieHexRevolution.interop.inline.InlineNoiseInterop
import dev.architectury.platform.Platform
import net.minecraft.ChatFormatting
import net.minecraft.nbt.CompoundTag
import net.minecraft.nbt.Tag
import net.minecraft.network.chat.Component
import net.minecraft.network.chat.HoverEvent
import net.minecraft.network.chat.Style
import net.minecraft.network.chat.TextColor
import net.minecraft.server.level.ServerLevel

/**
 * First-class 2D fBm Simplex + smoothstep stamp noise map Iota.
 */
class NoiseMapIota(val map: NoiseMap) : Iota(Type, map) {

    override fun isTruthy(): Boolean = true

    override fun toleratesOther(that: Iota?): Boolean =
        that is NoiseMapIota && this.map == that.map

    override fun serialize(): CompoundTag = map.toTag()

    object Type : IotaType<NoiseMapIota>() {
        override fun deserialize(tag: Tag?, world: ServerLevel?): NoiseMapIota? {
            if (tag !is CompoundTag) return null
            val map = NoiseMap.fromTag(tag) ?: return null
            return NoiseMapIota(map)
        }

        override fun display(tag: Tag?): Component {
            val ctag = tag as? CompoundTag
                ?: return Component.literal("≈ NoiseMap").withStyle(ChatFormatting.AQUA)
            val map = NoiseMap.fromTag(ctag)
                ?: return Component.literal("≈ NoiseMap").withStyle(ChatFormatting.AQUA)

            if (runCatching { Platform.isModLoaded("inline") }.getOrDefault(false)) {
                return InlineNoiseInterop.formatNoiseMapDisplay(map)
            }

            val chName = map.channelHint?.key ?: "unbound"
            val hasEdits = map.stamps.isNotEmpty() || map.paintLayer != null
            val editMark = if (hasEdits) " ✦" else ""
            val tooltip = Component.literal("")
                .append(
                    Component.literal("NoiseMap #$chName (${map.seed})")
                        .withStyle(ChatFormatting.WHITE),
                )
                .append("\n")
                .append(
                    Component.literal("λ=%.0f oct=%d".format(map.wavelength, map.octaves))
                        .withStyle(ChatFormatting.GRAY),
                )

            val style = Style.EMPTY
                .withColor(TextColor.fromRgb(COLOR_RGB))
                .withHoverEvent(HoverEvent(HoverEvent.Action.SHOW_TEXT, tooltip))
            val label = if (map.isNormalized) {
                "≈ #${map.seed}$editMark"
            } else {
                "≈ [%.0f..%.0f] λ%.0f$editMark".format(map.minVal, map.maxVal, map.wavelength)
            }
            return Component.literal(label)
                .withStyle(style)
        }

        override fun color(): Int = (0xFF shl 24) or COLOR_RGB
    }

    companion object {
        const val COLOR_RGB = 0x62E6B8
    }
}

package cn.xm1221.MieHexRevolution.api.casting.iota

import at.petrak.hexcasting.api.casting.iota.Iota
import at.petrak.hexcasting.api.casting.iota.IotaType
import cn.xm1221.MieHexRevolution.ideawork.noise.RealmBlueprint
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
 * 6-channel world blueprint Iota specifying height and optional climate [NoiseMap]s for Idea Realms.
 */
class RealmBlueprintIota(val blueprint: RealmBlueprint) : Iota(Type, blueprint) {

    override fun isTruthy(): Boolean = !blueprint.isVoid || blueprint.channels.isNotEmpty()

    override fun toleratesOther(that: Iota?): Boolean =
        that is RealmBlueprintIota && this.blueprint == that.blueprint

    override fun serialize(): CompoundTag = blueprint.toTag()

    object Type : IotaType<RealmBlueprintIota>() {
        override fun deserialize(tag: Tag?, world: ServerLevel?): RealmBlueprintIota? {
            if (tag !is CompoundTag) return null
            val bp = RealmBlueprint.fromTag(tag) ?: return null
            return RealmBlueprintIota(bp)
        }

        override fun display(tag: Tag?): Component {
            val ctag = tag as? CompoundTag
                ?: return Component.literal("❖ Blueprint").withStyle(ChatFormatting.LIGHT_PURPLE)
            val bp = RealmBlueprint.fromTag(ctag)
                ?: return Component.literal("❖ Blueprint").withStyle(ChatFormatting.LIGHT_PURPLE)

            if (runCatching { Platform.isModLoaded("inline") }.getOrDefault(false)) {
                return InlineNoiseInterop.formatBlueprintDisplay(bp)
            }

            val summary = bp.slotSummary()
            val seaText = if (bp.seaLevel <= -64) "dry" else bp.seaLevel.toString()
            val skyText = bp.skyPreset?.key ?: "auto"
            val biomeText = if (bp.biomes.isNotEmpty()) "  Biomes=${bp.biomes.size}" else ""
            val tooltip = Component.literal("")
                .append(Component.literal("Realm Blueprint: $summary").withStyle(ChatFormatting.WHITE))
                .append("\n")
                .append(
                    Component.literal("Sea=$seaText  Sky=$skyText  Channels=${bp.mountedCount()}/6  Stamps=${bp.totalStamps()}$biomeText")
                        .withStyle(ChatFormatting.GRAY),
                )

            val style = Style.EMPTY
                .withColor(TextColor.fromRgb(COLOR_RGB))
                .withHoverEvent(HoverEvent(HoverEvent.Action.SHOW_TEXT, tooltip))
            val biomeSuffix = if (bp.biomes.isNotEmpty()) " [${bp.biomes.size}B]" else ""
            return Component.literal("❖ $summary$biomeSuffix").withStyle(style)
        }

        override fun color(): Int = (0xFF shl 24) or COLOR_RGB
    }

    companion object {
        const val COLOR_RGB = 0xC688FF
    }
}

package cn.xm1221.MieHexRevolution.api.casting.iota

import at.petrak.hexcasting.api.casting.iota.Iota
import at.petrak.hexcasting.api.casting.iota.IotaType
import net.minecraft.ChatFormatting
import net.minecraft.Util
import net.minecraft.nbt.CompoundTag
import net.minecraft.nbt.Tag
import net.minecraft.network.chat.Component
import net.minecraft.network.chat.HoverEvent
import net.minecraft.network.chat.Style
import net.minecraft.network.chat.TextColor
import net.minecraft.resources.ResourceLocation
import net.minecraft.server.level.ServerLevel
import java.util.UUID

/**
 * Native Hex Casting Iota referencing an IdeaWork-managed pocket/infinite realm.
 *
 * Client rendering reads strictly from serialized NBT and never touches server dimension registries.
 */
class RealmIota(val data: Data) : Iota(Type, data) {
    data class Data(
        val dimId: ResourceLocation,
        val presetIndex: Int,
        val ephemeral: Boolean,
        val ownerUuid: UUID,
        val colorRgb: Int = DEFAULT_COLOR,
        val infinite: Boolean = false,
    )

    override fun isTruthy(): Boolean = true

    override fun toleratesOther(that: Iota?): Boolean =
        that is RealmIota && this.data.dimId == that.data.dimId

    override fun serialize(): CompoundTag = CompoundTag().apply {
        putString(KEY_DIM, data.dimId.toString())
        putInt(KEY_PRESET, data.presetIndex)
        putBoolean(KEY_EPHEMERAL, data.ephemeral)
        putUUID(KEY_OWNER, data.ownerUuid)
        putInt(KEY_COLOR, data.colorRgb and 0xFFFFFF)
        putBoolean(KEY_INFINITE, data.infinite)
    }

    object Type : IotaType<RealmIota>() {
        override fun deserialize(tag: Tag?, world: ServerLevel?): RealmIota? {
            if (tag !is CompoundTag) return null
            val dimId = ResourceLocation.tryParse(tag.getString(KEY_DIM)) ?: return null
            if (dimId.namespace != "ideawork") return null
            val preset = tag.getInt(KEY_PRESET)
            val ephemeral = tag.getBoolean(KEY_EPHEMERAL)
            val owner = if (tag.hasUUID(KEY_OWNER)) tag.getUUID(KEY_OWNER) else Util.NIL_UUID
            val color = if (tag.contains(KEY_COLOR)) tag.getInt(KEY_COLOR) and 0xFFFFFF else DEFAULT_COLOR
            val infinite = tag.getBoolean(KEY_INFINITE)
            return RealmIota(Data(dimId, preset, ephemeral, owner, color, infinite))
        }

        override fun display(tag: Tag?): Component {
            val ctag = tag as? CompoundTag
                ?: return Component.literal("❖ Realm").withStyle(ChatFormatting.AQUA)
            val dimStr = ctag.getString(KEY_DIM).ifEmpty { "ideawork:unknown" }
            val shortName = dimStr.substringAfter(':').substringAfterLast('/').ifEmpty { dimStr }
            val ephemeral = ctag.getBoolean(KEY_EPHEMERAL)
            val infinite = ctag.getBoolean(KEY_INFINITE)
            val rgb = (if (ctag.contains(KEY_COLOR)) ctag.getInt(KEY_COLOR) else DEFAULT_COLOR) and 0xFFFFFF
            val lifeLabel = if (ephemeral) "Ephemeral" else "Persistent"
            val modeLabel = if (infinite) "Infinite Noise" else "Preset #${ctag.getInt(KEY_PRESET)}"

            val tooltip = Component.literal("")
                .append(Component.literal("❖ Idea Realm ($lifeLabel)").withStyle(ChatFormatting.WHITE))
                .append("\n")
                .append(Component.literal("ID: $dimStr").withStyle(ChatFormatting.GRAY))
                .append("\n")
                .append(Component.literal("Form: $modeLabel").withStyle(ChatFormatting.GRAY))

            val suffix = if (ephemeral) " ⏳" else if (infinite) " ∞" else ""
            val style = Style.EMPTY
                .withColor(TextColor.fromRgb(rgb))
                .withHoverEvent(HoverEvent(HoverEvent.Action.SHOW_TEXT, tooltip))
            return Component.literal("❖ $shortName$suffix").withStyle(style)
        }

        override fun color(): Int = (0xFF shl 24) or DEFAULT_COLOR
    }

    companion object {
        const val DEFAULT_COLOR = 0x7CE8FF

        private const val KEY_DIM = "dim"
        private const val KEY_PRESET = "preset"
        private const val KEY_EPHEMERAL = "ephemeral"
        private const val KEY_OWNER = "owner"
        private const val KEY_COLOR = "color"
        private const val KEY_INFINITE = "infinite"
    }
}

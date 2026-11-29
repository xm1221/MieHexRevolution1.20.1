package cn.xm1221.MieHexRevolution.api.casting.iota

import at.petrak.hexcasting.api.casting.iota.Iota
import at.petrak.hexcasting.api.casting.iota.IotaType
import cn.xm1221.MieLib.render.RenderEntry
import cn.xm1221.MieLib.render.RenderShape
import net.minecraft.ChatFormatting
import net.minecraft.nbt.CompoundTag
import net.minecraft.network.chat.Component
import net.minecraft.network.chat.HoverEvent
import net.minecraft.network.chat.Style
import net.minecraft.network.chat.TextColor
import net.minecraft.resources.ResourceLocation
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.phys.Vec3
import kotlin.math.roundToInt

/**
 * 指向服务端已登记自定义渲染条目的句柄 Iota，携带类型、维度、锚点、永久标志与预览色。
 */
class RenderIota(val data: Data) : Iota(Type, data) {
    enum class Kind(val key: String, val label: String) {
        LINE("line", "Line"),
        CURVE("curve", "Curve"),
        PLANE("plane", "Plane"),
        SURFACE("surface", "Surface"),
        VISTA("vista", "Vista"),
        WINDOW("window", "Window"),
        ;

        companion object {
            fun fromKey(key: String): Kind = entries.firstOrNull { it.key == key } ?: LINE

            fun fromShape(shape: RenderShape): Kind = when (shape) {
                is RenderShape.Polyline -> LINE
                is RenderShape.Polygon -> PLANE
                is RenderShape.Surface -> SURFACE
                is RenderShape.Vista -> VISTA
                is RenderShape.Window -> WINDOW
            }
        }
    }

    data class Data(
        val id: Long,
        val kind: Kind,
        val dimension: ResourceLocation,
        val anchor: Vec3,
        val permanent: Boolean,
        val colorRgb: Int = DEFAULT_COLOR,
    )

    override fun isTruthy(): Boolean = true

    override fun toleratesOther(that: Iota?): Boolean =
        that is RenderIota && this.data.id == that.data.id

    override fun serialize(): CompoundTag = CompoundTag().apply {
        putLong(KEY_ID, data.id)
        putString(KEY_KIND, data.kind.key)
        putString(KEY_DIM, data.dimension.toString())
        putDouble(KEY_X, data.anchor.x)
        putDouble(KEY_Y, data.anchor.y)
        putDouble(KEY_Z, data.anchor.z)
        putBoolean(KEY_PERM, data.permanent)
        putInt(KEY_COLOR, data.colorRgb and 0xFFFFFF)
    }

    object Type : IotaType<RenderIota>() {
        override fun deserialize(tag: net.minecraft.nbt.Tag?, world: ServerLevel?): RenderIota? {
            if (tag !is CompoundTag) return null
            val id = tag.getLong(KEY_ID)
            if (id <= 0L) return null
            val kind = Kind.fromKey(tag.getString(KEY_KIND))
            val dim = ResourceLocation.tryParse(tag.getString(KEY_DIM)) ?: ResourceLocation("minecraft", "overworld")
            val anchor = Vec3(tag.getDouble(KEY_X), tag.getDouble(KEY_Y), tag.getDouble(KEY_Z))
            val perm = tag.getBoolean(KEY_PERM)
            val color = if (tag.contains(KEY_COLOR)) tag.getInt(KEY_COLOR) and 0xFFFFFF else DEFAULT_COLOR
            return RenderIota(Data(id, kind, dim, anchor, perm, color))
        }

        override fun display(tag: net.minecraft.nbt.Tag?): Component {
            val ctag = tag as? CompoundTag ?: return Component.literal("✦ Render").withStyle(ChatFormatting.LIGHT_PURPLE)
            val id = ctag.getLong(KEY_ID)
            val kind = Kind.fromKey(ctag.getString(KEY_KIND))
            val dimStr = ctag.getString(KEY_DIM).ifEmpty { "minecraft:overworld" }
            val x = ctag.getDouble(KEY_X)
            val y = ctag.getDouble(KEY_Y)
            val z = ctag.getDouble(KEY_Z)
            val perm = ctag.getBoolean(KEY_PERM)
            val rgb = (if (ctag.contains(KEY_COLOR)) ctag.getInt(KEY_COLOR) else DEFAULT_COLOR) and 0xFFFFFF

            val sigil = sigilHex(id)
            val tooltip = Component.literal("")
                .append(Component.literal("${kind.label} [${if (perm) "Permanent" else "Temporary"}]").withStyle(ChatFormatting.WHITE))
                .append("\n")
                .append(Component.literal("Dim: $dimStr").withStyle(ChatFormatting.GRAY))
                .append("\n")
                .append(Component.literal("Pos: (%.1f, %.1f, %.1f)".format(x, y, z)).withStyle(ChatFormatting.GRAY))
                .append("\n")
                .append(Component.literal("Sigil: $sigil").withStyle(ChatFormatting.DARK_GRAY))

            val permMark = if (perm) " ∞" else ""
            val text = "✦ ${kind.label} (${x.roundToInt()}, ${y.roundToInt()}, ${z.roundToInt()})$permMark"
            val style = Style.EMPTY
                .withColor(TextColor.fromRgb(rgb))
                .withHoverEvent(HoverEvent(HoverEvent.Action.SHOW_TEXT, tooltip))
            return Component.literal(text).withStyle(style)
        }

        override fun color(): Int = (0xFF shl 24) or DEFAULT_COLOR
    }

    companion object {
        const val DEFAULT_COLOR = 0xB388FF

        private const val KEY_ID = "id"
        private const val KEY_KIND = "kind"
        private const val KEY_DIM = "dim"
        private const val KEY_X = "x"
        private const val KEY_Y = "y"
        private const val KEY_Z = "z"
        private const val KEY_PERM = "perm"
        private const val KEY_COLOR = "color"

        fun fromEntry(entry: RenderEntry, kindOverride: Kind? = null): RenderIota {
            val rgb = entry.style.rgb?.let {
                val r = (it.x.coerceIn(0.0, 1.0) * 255.0).roundToInt() and 0xFF
                val g = (it.y.coerceIn(0.0, 1.0) * 255.0).roundToInt() and 0xFF
                val b = (it.z.coerceIn(0.0, 1.0) * 255.0).roundToInt() and 0xFF
                (r shl 16) or (g shl 8) or b
            } ?: DEFAULT_COLOR
            return RenderIota(
                Data(
                    id = entry.id,
                    kind = kindOverride ?: Kind.fromShape(entry.shape),
                    dimension = entry.dimension,
                    anchor = entry.shape.anchorPos(),
                    permanent = entry.isPermanent,
                    colorRgb = rgb,
                ),
            )
        }

        private fun sigilHex(id: Long): String {
            var h = id * -0x61c8864680b583ebL
            h = h xor (h ushr 30)
            h *= -0x40a7b892e31b1a47L
            h = h xor (h ushr 27)
            return "%04X".format((h and 0xFFFFL).toInt())
        }
    }
}

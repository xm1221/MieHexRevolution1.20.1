package cn.xm1221.MieHexRevolution.api.casting.iota

import at.petrak.hexcasting.api.casting.iota.Iota
import at.petrak.hexcasting.api.casting.iota.IotaType
import net.minecraft.ChatFormatting
import net.minecraft.nbt.CompoundTag
import net.minecraft.network.chat.Component
import net.minecraft.network.chat.HoverEvent
import net.minecraft.network.chat.Style
import net.minecraft.network.chat.TextColor
import net.minecraft.resources.ResourceLocation
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.phys.Vec3

/**
 * 指向服务端已拍摄全息景快照（VistaScene）的句柄 Iota，携带尺寸、源维度与源中心位置。
 */
class VistaIota(val data: Data) : Iota(Type, data) {
    data class Data(
        val sceneId: Long,
        val sizeX: Int,
        val sizeY: Int,
        val sizeZ: Int,
        val sourceDim: ResourceLocation,
        val sourceCenter: Vec3,
    )

    override fun isTruthy(): Boolean = true

    override fun toleratesOther(that: Iota?): Boolean =
        that is VistaIota && this.data.sceneId == that.data.sceneId

    override fun serialize(): CompoundTag = CompoundTag().apply {
        putLong(KEY_SCENE_ID, data.sceneId)
        putInt(KEY_SX, data.sizeX)
        putInt(KEY_SY, data.sizeY)
        putInt(KEY_SZ, data.sizeZ)
        putString(KEY_DIM, data.sourceDim.toString())
        putDouble(KEY_X, data.sourceCenter.x)
        putDouble(KEY_Y, data.sourceCenter.y)
        putDouble(KEY_Z, data.sourceCenter.z)
    }

    object Type : IotaType<VistaIota>() {
        override fun deserialize(tag: net.minecraft.nbt.Tag?, world: ServerLevel?): VistaIota? {
            if (tag !is CompoundTag) return null
            val sceneId = tag.getLong(KEY_SCENE_ID)
            if (sceneId <= 0L) return null
            val sx = tag.getInt(KEY_SX).coerceAtLeast(1)
            val sy = tag.getInt(KEY_SY).coerceAtLeast(1)
            val sz = tag.getInt(KEY_SZ).coerceAtLeast(1)
            val dim = ResourceLocation.tryParse(tag.getString(KEY_DIM)) ?: ResourceLocation("minecraft", "overworld")
            val center = Vec3(tag.getDouble(KEY_X), tag.getDouble(KEY_Y), tag.getDouble(KEY_Z))
            return VistaIota(Data(sceneId, sx, sy, sz, dim, center))
        }

        override fun display(tag: net.minecraft.nbt.Tag?): Component {
            val ctag = tag as? CompoundTag ?: return Component.literal("◈ Vista").withStyle(ChatFormatting.AQUA)
            val sceneId = ctag.getLong(KEY_SCENE_ID)
            val sx = ctag.getInt(KEY_SX).coerceAtLeast(1)
            val sy = ctag.getInt(KEY_SY).coerceAtLeast(1)
            val sz = ctag.getInt(KEY_SZ).coerceAtLeast(1)
            val dimStr = ctag.getString(KEY_DIM).ifEmpty { "minecraft:overworld" }
            val x = ctag.getDouble(KEY_X)
            val y = ctag.getDouble(KEY_Y)
            val z = ctag.getDouble(KEY_Z)

            val tooltip = Component.literal("")
                .append(Component.literal("Vista Snapshot ${sx}×${sy}×${sz}").withStyle(ChatFormatting.WHITE))
                .append("\n")
                .append(Component.literal("Source Dim: $dimStr").withStyle(ChatFormatting.GRAY))
                .append("\n")
                .append(Component.literal("Center: (%.1f, %.1f, %.1f)".format(x, y, z)).withStyle(ChatFormatting.GRAY))
                .append("\n")
                .append(Component.literal("Sigil: ${sigilHex(sceneId)}").withStyle(ChatFormatting.DARK_GRAY))

            val style = Style.EMPTY
                .withColor(TextColor.fromRgb(COLOR_RGB))
                .withHoverEvent(HoverEvent(HoverEvent.Action.SHOW_TEXT, tooltip))
            return Component.literal("◈ Vista ${sx}×${sy}×${sz}").withStyle(style)
        }

        override fun color(): Int = (0xFF shl 24) or COLOR_RGB
    }

    companion object {
        const val COLOR_RGB = 0x55E6E6

        private const val KEY_SCENE_ID = "sceneId"
        private const val KEY_SX = "sx"
        private const val KEY_SY = "sy"
        private const val KEY_SZ = "sz"
        private const val KEY_DIM = "dim"
        private const val KEY_X = "x"
        private const val KEY_Y = "y"
        private const val KEY_Z = "z"

        private fun sigilHex(id: Long): String {
            var h = id * -0x61c8864680b583ebL
            h = h xor (h ushr 30)
            h *= -0x40a7b892e31b1a47L
            h = h xor (h ushr 27)
            return "%04X".format((h and 0xFFFFL).toInt())
        }
    }
}

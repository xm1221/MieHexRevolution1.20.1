package cn.xm1221.MieHexRevolution.api.casting.iota

import at.petrak.hexcasting.api.casting.eval.CastingEnvironment
import at.petrak.hexcasting.api.casting.iota.Iota
import at.petrak.hexcasting.api.casting.iota.IotaType
import com.mojang.serialization.Codec
import com.mojang.serialization.MapCodec
import com.mojang.serialization.codecs.RecordCodecBuilder
import net.minecraft.ChatFormatting
import net.minecraft.network.RegistryFriendlyByteBuf
import net.minecraft.network.chat.Component
import net.minecraft.network.chat.HoverEvent
import net.minecraft.network.chat.Style
import net.minecraft.network.chat.TextColor
import net.minecraft.network.codec.StreamCodec
import net.minecraft.resources.ResourceLocation
import net.minecraft.world.phys.Vec3
import java.util.function.Supplier

/**
 * 指向服务端已拍摄全息景快照（VistaScene）的句柄 Iota，携带尺寸、源维度与源中心位置。
 */
class VistaIota(val data: Data) : Iota(Supplier { Type }) {
    data class Data(
        val sceneId: Long,
        val sizeX: Int,
        val sizeY: Int,
        val sizeZ: Int,
        val sourceDim: ResourceLocation,
        val sourceCenter: Vec3,
    )

    override fun isTruthy(env: CastingEnvironment?): Boolean = true

    override fun toleratesOther(that: Iota?): Boolean =
        that is VistaIota && this.data.sceneId == that.data.sceneId

    override fun hashCode(): Int = data.sceneId.hashCode()

    override fun display(): Component {
        val sx = data.sizeX.coerceAtLeast(1)
        val sy = data.sizeY.coerceAtLeast(1)
        val sz = data.sizeZ.coerceAtLeast(1)
        val x = data.sourceCenter.x
        val y = data.sourceCenter.y
        val z = data.sourceCenter.z

        val tooltip = Component.literal("")
            .append(Component.literal("Vista Snapshot ${sx}×${sy}×${sz}").withStyle(ChatFormatting.WHITE))
            .append("\n")
            .append(Component.literal("Source Dim: ${data.sourceDim}").withStyle(ChatFormatting.GRAY))
            .append("\n")
            .append(Component.literal("Center: (%.1f, %.1f, %.1f)".format(x, y, z)).withStyle(ChatFormatting.GRAY))
            .append("\n")
            .append(Component.literal("Sigil: ${sigilHex(data.sceneId)}").withStyle(ChatFormatting.DARK_GRAY))

        val style = Style.EMPTY
            .withColor(TextColor.fromRgb(COLOR_RGB))
            .withHoverEvent(HoverEvent(HoverEvent.Action.SHOW_TEXT, tooltip))
        return Component.literal("◈ Vista ${sx}×${sy}×${sz}").withStyle(style)
    }

    object Type : IotaType<VistaIota>() {
        override fun codec(): MapCodec<VistaIota> = MAP_CODEC

        override fun streamCodec(): StreamCodec<RegistryFriendlyByteBuf, VistaIota> = STREAM_CODEC

        override fun color(): Int = (0xFF shl 24) or COLOR_RGB
    }

    companion object {
        const val COLOR_RGB = 0x55E6E6

        private val VEC3_CODEC: Codec<Vec3> = RecordCodecBuilder.create { inst ->
            inst.group(
                Codec.DOUBLE.fieldOf("x").forGetter { it.x },
                Codec.DOUBLE.fieldOf("y").forGetter { it.y },
                Codec.DOUBLE.fieldOf("z").forGetter { it.z },
            ).apply(inst, ::Vec3)
        }

        @JvmField
        val MAP_CODEC: MapCodec<VistaIota> = RecordCodecBuilder.mapCodec { inst ->
            inst.group(
                Codec.LONG.fieldOf("sceneId").forGetter { it.data.sceneId },
                Codec.INT.fieldOf("sx").forGetter { it.data.sizeX },
                Codec.INT.fieldOf("sy").forGetter { it.data.sizeY },
                Codec.INT.fieldOf("sz").forGetter { it.data.sizeZ },
                ResourceLocation.CODEC.fieldOf("dim").forGetter { it.data.sourceDim },
                VEC3_CODEC.fieldOf("center").forGetter { it.data.sourceCenter },
            ).apply(inst) { sceneId, sx, sy, sz, dim, center ->
                VistaIota(Data(sceneId, sx.coerceAtLeast(1), sy.coerceAtLeast(1), sz.coerceAtLeast(1), dim, center))
            }
        }

        @JvmField
        val STREAM_CODEC: StreamCodec<RegistryFriendlyByteBuf, VistaIota> = StreamCodec.of(
            { buf, iota ->
                val d = iota.data
                buf.writeLong(d.sceneId)
                buf.writeVarInt(d.sizeX)
                buf.writeVarInt(d.sizeY)
                buf.writeVarInt(d.sizeZ)
                buf.writeResourceLocation(d.sourceDim)
                buf.writeDouble(d.sourceCenter.x)
                buf.writeDouble(d.sourceCenter.y)
                buf.writeDouble(d.sourceCenter.z)
            },
            { buf ->
                val sceneId = buf.readLong()
                val sx = buf.readVarInt().coerceAtLeast(1)
                val sy = buf.readVarInt().coerceAtLeast(1)
                val sz = buf.readVarInt().coerceAtLeast(1)
                val dim = buf.readResourceLocation()
                val center = Vec3(buf.readDouble(), buf.readDouble(), buf.readDouble())
                VistaIota(Data(sceneId, sx, sy, sz, dim, center))
            },
        )

        private fun sigilHex(id: Long): String {
            var h = id * -0x61c8864680b583ebL
            h = h xor (h ushr 30)
            h *= -0x40a7b892e31b1a47L
            h = h xor (h ushr 27)
            return "%04X".format((h and 0xFFFFL).toInt())
        }
    }
}

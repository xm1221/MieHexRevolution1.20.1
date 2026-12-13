package cn.xm1221.MieHexRevolution.api.casting.iota

import at.petrak.hexcasting.api.casting.eval.CastingEnvironment
import at.petrak.hexcasting.api.casting.iota.Iota
import at.petrak.hexcasting.api.casting.iota.IotaType
import cn.xm1221.MieLib.render.RenderEntry
import cn.xm1221.MieLib.render.RenderShape
import com.mojang.serialization.Codec
import com.mojang.serialization.MapCodec
import com.mojang.serialization.codecs.RecordCodecBuilder
import net.minecraft.network.RegistryFriendlyByteBuf
import net.minecraft.network.chat.Component
import net.minecraft.network.chat.HoverEvent
import net.minecraft.network.chat.Style
import net.minecraft.network.chat.TextColor
import net.minecraft.network.codec.StreamCodec
import net.minecraft.resources.ResourceLocation
import net.minecraft.world.phys.Vec3
import java.util.function.Supplier
import kotlin.math.roundToInt

/**
 * 指向服务端已登记自定义渲染条目的句柄 Iota，携带类型、维度、锚点、永久标志与预览色。
 */
class RenderIota(val data: Data) : Iota(Supplier { Type }) {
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

    override fun isTruthy(env: CastingEnvironment?): Boolean = true

    override fun toleratesOther(that: Iota?): Boolean =
        that is RenderIota && this.data.id == that.data.id

    override fun hashCode(): Int = data.id.hashCode()

    override fun display(): Component {
        val sigil = sigilHex(data.id)
        val x = data.anchor.x
        val y = data.anchor.y
        val z = data.anchor.z
        val rgb = data.colorRgb and 0xFFFFFF
        val tooltip = Component.literal("")
            .append(Component.literal("${data.kind.label} [${if (data.permanent) "Permanent" else "Temporary"}]").withStyle(net.minecraft.ChatFormatting.WHITE))
            .append("\n")
            .append(Component.literal("Dim: ${data.dimension}").withStyle(net.minecraft.ChatFormatting.GRAY))
            .append("\n")
            .append(Component.literal("Pos: (%.1f, %.1f, %.1f)".format(x, y, z)).withStyle(net.minecraft.ChatFormatting.GRAY))
            .append("\n")
            .append(Component.literal("Sigil: $sigil").withStyle(net.minecraft.ChatFormatting.DARK_GRAY))

        val permMark = if (data.permanent) " ∞" else ""
        val text = "✦ ${data.kind.label} (${x.roundToInt()}, ${y.roundToInt()}, ${z.roundToInt()})$permMark"
        val style = Style.EMPTY
            .withColor(TextColor.fromRgb(rgb))
            .withHoverEvent(HoverEvent(HoverEvent.Action.SHOW_TEXT, tooltip))
        return Component.literal(text).withStyle(style)
    }

    object Type : IotaType<RenderIota>() {
        override fun codec(): MapCodec<RenderIota> = MAP_CODEC

        override fun streamCodec(): StreamCodec<RegistryFriendlyByteBuf, RenderIota> = STREAM_CODEC

        override fun color(): Int = (0xFF shl 24) or DEFAULT_COLOR
    }

    companion object {
        const val DEFAULT_COLOR = 0xB388FF

        private val VEC3_CODEC: Codec<Vec3> = RecordCodecBuilder.create { inst ->
            inst.group(
                Codec.DOUBLE.fieldOf("x").forGetter { it.x },
                Codec.DOUBLE.fieldOf("y").forGetter { it.y },
                Codec.DOUBLE.fieldOf("z").forGetter { it.z },
            ).apply(inst, ::Vec3)
        }

        @JvmField
        val MAP_CODEC: MapCodec<RenderIota> = RecordCodecBuilder.mapCodec { inst ->
            inst.group(
                Codec.LONG.fieldOf("id").forGetter { it.data.id },
                Codec.STRING.fieldOf("kind").forGetter { it.data.kind.key },
                ResourceLocation.CODEC.fieldOf("dim").forGetter { it.data.dimension },
                VEC3_CODEC.fieldOf("anchor").forGetter { it.data.anchor },
                Codec.BOOL.fieldOf("perm").forGetter { it.data.permanent },
                Codec.INT.optionalFieldOf("color", DEFAULT_COLOR).forGetter { it.data.colorRgb and 0xFFFFFF },
            ).apply(inst) { id, kindKey, dim, anchor, perm, color ->
                RenderIota(Data(id, Kind.fromKey(kindKey), dim, anchor, perm, color and 0xFFFFFF))
            }
        }

        @JvmField
        val STREAM_CODEC: StreamCodec<RegistryFriendlyByteBuf, RenderIota> = StreamCodec.of(
            { buf, iota ->
                val d = iota.data
                buf.writeLong(d.id)
                buf.writeUtf(d.kind.key)
                buf.writeResourceLocation(d.dimension)
                buf.writeDouble(d.anchor.x)
                buf.writeDouble(d.anchor.y)
                buf.writeDouble(d.anchor.z)
                buf.writeBoolean(d.permanent)
                buf.writeInt(d.colorRgb and 0xFFFFFF)
            },
            { buf ->
                val id = buf.readLong()
                val kind = Kind.fromKey(buf.readUtf())
                val dim = buf.readResourceLocation()
                val anchor = Vec3(buf.readDouble(), buf.readDouble(), buf.readDouble())
                val perm = buf.readBoolean()
                val color = buf.readInt() and 0xFFFFFF
                RenderIota(Data(id, kind, dim, anchor, perm, color))
            },
        )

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

package cn.xm1221.MieHexRevolution.api.casting.iota

import at.petrak.hexcasting.api.casting.iota.Iota
import at.petrak.hexcasting.api.casting.iota.IotaType
import cn.xm1221.MieHexRevolution.ideawork.noise.FiniteChunkMath
import cn.xm1221.MieHexRevolution.interop.inline.InlineNoiseInterop
import com.mojang.serialization.Codec
import com.mojang.serialization.DataResult
import dev.architectury.platform.Platform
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
        val skyPresetKey: String? = null,
        val biomeCount: Int = 0,
        val accentColors: List<Int> = emptyList(),
        val chunkRadius: Int = 0,
    ) {
        fun chunkCount(): Int = FiniteChunkMath.chunksForRadius(chunkRadius)

        fun shortName(): String {
            val s = dimId.toString()
            return s.substringAfter(':').substringAfterLast('/').ifEmpty { s }
        }

        fun toTag(): CompoundTag = CompoundTag().apply {
            putString(KEY_DIM, dimId.toString())
            putInt(KEY_PRESET, presetIndex)
            putBoolean(KEY_EPHEMERAL, ephemeral)
            putUUID(KEY_OWNER, ownerUuid)
            putInt(KEY_COLOR, colorRgb and 0xFFFFFF)
            putBoolean(KEY_INFINITE, infinite)
            skyPresetKey?.let { putString(KEY_SKY, it) }
            if (biomeCount > 0) putInt(KEY_BIOME_COUNT, biomeCount)
            if (accentColors.isNotEmpty()) {
                putIntArray(KEY_ACCENTS, accentColors.take(MAX_ACCENT_COLORS).map { it and 0xFFFFFF }.toIntArray())
            }
            putInt(KEY_CHUNK_RADIUS, chunkRadius.coerceAtLeast(0))
        }

        companion object {
            const val MAX_ACCENT_COLORS = 4

            val CODEC: Codec<Data> = CompoundTag.CODEC.comapFlatMap(
                { tag ->
                    val parsed = fromTag(tag)
                    if (parsed != null) DataResult.success(parsed) else DataResult.error { "Invalid RealmIota NBT" }
                },
                { it.toTag() },
            )

            fun fromTag(tag: CompoundTag): Data? {
                val dimId = ResourceLocation.tryParse(tag.getString(KEY_DIM)) ?: return null
                if (dimId.namespace != "ideawork") return null
                val preset = tag.getInt(KEY_PRESET)
                val ephemeral = tag.getBoolean(KEY_EPHEMERAL)
                val owner = if (tag.hasUUID(KEY_OWNER)) tag.getUUID(KEY_OWNER) else Util.NIL_UUID
                val color = if (tag.contains(KEY_COLOR)) tag.getInt(KEY_COLOR) and 0xFFFFFF else DEFAULT_COLOR
                val infinite = tag.getBoolean(KEY_INFINITE)
                val sky = if (tag.contains(KEY_SKY, Tag.TAG_STRING.toInt())) {
                    tag.getString(KEY_SKY).ifEmpty { null }
                } else {
                    null
                }
                val biomeCount = if (tag.contains(KEY_BIOME_COUNT)) {
                    tag.getInt(KEY_BIOME_COUNT).coerceAtLeast(0)
                } else {
                    0
                }
                val accents = if (tag.contains(KEY_ACCENTS, Tag.TAG_INT_ARRAY.toInt())) {
                    tag.getIntArray(KEY_ACCENTS).take(MAX_ACCENT_COLORS).map { it and 0xFFFFFF }
                } else {
                    emptyList()
                }
                val chunkRadius = if (tag.contains(KEY_CHUNK_RADIUS)) {
                    tag.getInt(KEY_CHUNK_RADIUS).coerceAtLeast(0)
                } else {
                    0
                }
                return Data(
                    dimId = dimId,
                    presetIndex = preset,
                    ephemeral = ephemeral,
                    ownerUuid = owner,
                    colorRgb = color,
                    infinite = infinite,
                    skyPresetKey = sky,
                    biomeCount = biomeCount,
                    accentColors = accents,
                    chunkRadius = chunkRadius,
                )
            }
        }
    }

    override fun isTruthy(): Boolean = true

    override fun toleratesOther(that: Iota?): Boolean =
        that is RealmIota && this.data.dimId == that.data.dimId

    override fun serialize(): CompoundTag = data.toTag()

    object Type : IotaType<RealmIota>() {
        override fun deserialize(tag: Tag?, world: ServerLevel?): RealmIota? {
            if (tag !is CompoundTag) return null
            val data = Data.fromTag(tag) ?: return null
            return RealmIota(data)
        }

        override fun display(tag: Tag?): Component {
            val ctag = tag as? CompoundTag
                ?: return Component.literal("❖ Realm").withStyle(ChatFormatting.AQUA)
            val parsed = Data.fromTag(ctag)
            if (parsed != null && runCatching { Platform.isModLoaded("inline") }.getOrDefault(false)) {
                return InlineNoiseInterop.formatRealmDisplay(parsed)
            }

            val dimStr = ctag.getString(KEY_DIM).ifEmpty { "ideawork:unknown" }
            val shortName = dimStr.substringAfter(':').substringAfterLast('/').ifEmpty { dimStr }
            val ephemeral = ctag.getBoolean(KEY_EPHEMERAL)
            val infinite = ctag.getBoolean(KEY_INFINITE)
            val chunkRadius = if (ctag.contains(KEY_CHUNK_RADIUS)) ctag.getInt(KEY_CHUNK_RADIUS).coerceAtLeast(0) else 0
            val side = 2 * chunkRadius + 1
            val chunkCount = side * side
            val rgb = (if (ctag.contains(KEY_COLOR)) ctag.getInt(KEY_COLOR) else DEFAULT_COLOR) and 0xFFFFFF
            val lifeComp = Component.translatable(
                if (ephemeral) "miehex_revolution.tooltip.realm.ephemeral" else "miehex_revolution.tooltip.realm.persistent",
            )
            val modeComp = if (infinite) {
                Component.translatable("miehex_revolution.tooltip.realm.mode_finite", chunkCount, side, side)
            } else {
                Component.translatable("miehex_revolution.tooltip.realm.mode_void")
            }

            val tooltip = Component.literal("")
                .append(Component.translatable("miehex_revolution.tooltip.realm.header", lifeComp).withStyle(ChatFormatting.WHITE))
                .append("\n")
                .append(Component.literal("ID: $dimStr").withStyle(ChatFormatting.GRAY))
                .append("\n")
                .append(Component.translatable("miehex_revolution.tooltip.realm.form", modeComp).withStyle(ChatFormatting.GRAY))

            val suffix = if (ephemeral) " ⏳" else if (infinite) " [${side}×${side}]" else ""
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
        private const val KEY_SKY = "sky"
        private const val KEY_BIOME_COUNT = "biomes"
        private const val KEY_ACCENTS = "accents"
        private const val KEY_CHUNK_RADIUS = "chunkRadius"
    }
}

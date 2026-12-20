package cn.xm1221.MieHexRevolution.interop.inline

import cn.xm1221.MieHexRevolution.Miehex_revolution
import cn.xm1221.MieHexRevolution.api.casting.iota.NoiseMapIota
import cn.xm1221.MieHexRevolution.api.casting.iota.RealmIota
import cn.xm1221.MieHexRevolution.ideawork.noise.NoiseMap
import cn.xm1221.MieHexRevolution.ideawork.tooltip.NoiseMapTooltipData
import cn.xm1221.MieHexRevolution.ideawork.tooltip.RealmTooltipData
import com.mojang.serialization.Codec
import com.samsthenerd.inline.api.InlineAPI
import com.samsthenerd.inline.api.InlineData
import com.samsthenerd.inline.api.InlineData.InlineDataType
import com.samsthenerd.inline.tooltips.CustomTooltipManager
import net.minecraft.ChatFormatting
import net.minecraft.network.chat.Component
import net.minecraft.network.chat.HoverEvent
import net.minecraft.network.chat.Style
import net.minecraft.network.chat.TextColor
import net.minecraft.resources.ResourceLocation
import net.minecraft.world.inventory.tooltip.TooltipComponent
import java.util.Optional

class NoiseMapInlineData(val map: NoiseMap) : InlineData<NoiseMapInlineData> {
    override fun getType(): InlineDataType<NoiseMapInlineData> = Type

    override fun getRendererId(): ResourceLocation = RENDERER_ID

    override fun getExtraStyle(): Style {
        val stack = CustomTooltipManager.getForTooltip(NoiseMapTooltipProvider, map)
        return Style.EMPTY.withHoverEvent(HoverEvent(HoverEvent.Action.SHOW_ITEM, HoverEvent.ItemStackInfo(stack)))
    }

    override fun asText(withExtra: Boolean): Component =
        Component.literal(".").withStyle(asStyle(withExtra))

    object Type : InlineDataType<NoiseMapInlineData> {
        private val ID = Miehex_revolution.id("noise_map")
        private val CODEC: Codec<NoiseMapInlineData> =
            NoiseMap.CODEC.xmap(::NoiseMapInlineData) { it.map }

        override fun getId(): ResourceLocation = ID

        override fun getCodec(): Codec<NoiseMapInlineData> = CODEC
    }

    companion object {
        val RENDERER_ID: ResourceLocation = Miehex_revolution.id("noise_map")
    }
}

class RealmInlineData(val realm: RealmIota.Data) : InlineData<RealmInlineData> {
    override fun getType(): InlineDataType<RealmInlineData> = Type

    override fun getRendererId(): ResourceLocation = RENDERER_ID

    override fun getExtraStyle(): Style {
        val stack = CustomTooltipManager.getForTooltip(RealmTooltipProvider, realm)
        return Style.EMPTY.withHoverEvent(HoverEvent(HoverEvent.Action.SHOW_ITEM, HoverEvent.ItemStackInfo(stack)))
    }

    override fun asText(withExtra: Boolean): Component =
        Component.literal(".").withStyle(asStyle(withExtra))

    object Type : InlineDataType<RealmInlineData> {
        private val ID = Miehex_revolution.id("realm")
        private val CODEC: Codec<RealmInlineData> =
            RealmIota.Data.CODEC.xmap(::RealmInlineData) { it.realm }

        override fun getId(): ResourceLocation = ID

        override fun getCodec(): Codec<RealmInlineData> = CODEC
    }

    companion object {
        val RENDERER_ID: ResourceLocation = Miehex_revolution.id("realm")
    }
}

object NoiseMapTooltipProvider : CustomTooltipManager.CustomTooltipProvider<NoiseMap> {
    private val ID = Miehex_revolution.id("noise_map_tt")

    override fun getId(): ResourceLocation = ID

    override fun getTooltipText(content: NoiseMap): List<Component> {
        val channelLabel = content.channelHint?.key ?: "unbound"
        val (cx, cz) = content.previewCenter()
        return listOf(
            Component.translatable(
                "miehex_revolution.tooltip.noise_map.header",
                channelLabel,
                "%.1f".format(content.minVal),
                "%.1f".format(content.maxVal),
            ).withStyle(ChatFormatting.AQUA),
            Component.translatable(
                "miehex_revolution.tooltip.noise_map.meta",
                "%.0f".format(content.wavelength),
                content.octaves,
                content.stamps.size,
                "%.0f".format(cx),
                "%.0f".format(cz),
            ).withStyle(ChatFormatting.GRAY),
        )
    }

    override fun getTooltipData(content: NoiseMap): Optional<TooltipComponent> =
        Optional.of(NoiseMapTooltipData(content))

    override fun getCodec(): Codec<NoiseMap> = NoiseMap.CODEC
}

object RealmTooltipProvider : CustomTooltipManager.CustomTooltipProvider<RealmIota.Data> {
    private val ID = Miehex_revolution.id("realm_tt")

    override fun getId(): ResourceLocation = ID

    override fun getTooltipText(content: RealmIota.Data): List<Component> {
        val lifeComp = Component.translatable(
            if (content.ephemeral) "miehex_revolution.tooltip.realm.ephemeral" else "miehex_revolution.tooltip.realm.persistent",
        )
        return listOf(
            Component.translatable("miehex_revolution.tooltip.realm.header", lifeComp)
                .withStyle(ChatFormatting.AQUA),
            Component.literal("ID: ${content.dimId}").withStyle(ChatFormatting.GRAY),
        )
    }

    override fun getTooltipData(content: RealmIota.Data): Optional<TooltipComponent> =
        Optional.of(RealmTooltipData(content))

    override fun getCodec(): Codec<RealmIota.Data> = RealmIota.Data.CODEC
}

/**
 * Isolated Inline interop helper. Loaded only when `Platform.isModLoaded("inline")` is true.
 */
object InlineNoiseInterop {
    private var initialized = false

    fun init() {
        if (initialized) return
        initialized = true
        InlineAPI.INSTANCE.addDataType(NoiseMapInlineData.Type)
        InlineAPI.INSTANCE.addDataType(RealmInlineData.Type)
        CustomTooltipManager.registerProvider(NoiseMapTooltipProvider)
        CustomTooltipManager.registerProvider(RealmTooltipProvider)
    }

    fun formatNoiseMapDisplay(map: NoiseMap): Component {
        val inlineData = NoiseMapInlineData(map)
        val hoverStyle = inlineData.extraStyle.withColor(TextColor.fromRgb(NoiseMapIota.COLOR_RGB))
        val stampPart = if (map.stamps.isNotEmpty()) " +${map.stamps.size}✦" else ""
        val chPart = map.channelHint?.let { " ${it.shortCode}:" } ?: ""
        val label = "${chPart}[%.0f..%.0f] λ%.0f$stampPart".format(map.minVal, map.maxVal, map.wavelength)
        return Component.empty()
            .append(inlineData.asText(true))
            .append(Component.literal(label).withStyle(hoverStyle))
    }

    fun formatRealmDisplay(realm: RealmIota.Data): Component {
        val inlineData = RealmInlineData(realm)
        val hoverStyle = inlineData.extraStyle.withColor(TextColor.fromRgb(realm.colorRgb and 0xFFFFFF))
        val side = 2 * realm.chunkRadius + 1
        val suffix = if (realm.ephemeral) " ⏳" else if (realm.infinite) " [${side}×${side}]" else ""
        val biomeSuffix = if (realm.biomeCount > 0) " [${realm.biomeCount}B]" else ""
        return Component.empty()
            .append(inlineData.asText(true))
            .append(Component.literal(" ${realm.shortName()}$suffix$biomeSuffix").withStyle(hoverStyle))
    }
}

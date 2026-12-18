package cn.xm1221.MieHexRevolution.interop.inline

import cn.xm1221.MieHexRevolution.Miehex_revolution
import cn.xm1221.MieHexRevolution.api.casting.iota.NoiseMapIota
import cn.xm1221.MieHexRevolution.api.casting.iota.RealmBlueprintIota
import cn.xm1221.MieHexRevolution.ideawork.noise.NoiseChannel
import cn.xm1221.MieHexRevolution.ideawork.noise.NoiseMap
import cn.xm1221.MieHexRevolution.ideawork.noise.RealmBlueprint
import cn.xm1221.MieHexRevolution.ideawork.tooltip.NoiseMapTooltipData
import cn.xm1221.MieHexRevolution.ideawork.tooltip.RealmBlueprintTooltipData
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

class RealmBlueprintInlineData(val blueprint: RealmBlueprint) : InlineData<RealmBlueprintInlineData> {
    override fun getType(): InlineDataType<RealmBlueprintInlineData> = Type

    override fun getRendererId(): ResourceLocation = RENDERER_ID

    override fun getExtraStyle(): Style {
        val stack = CustomTooltipManager.getForTooltip(RealmBlueprintTooltipProvider, blueprint)
        return Style.EMPTY.withHoverEvent(HoverEvent(HoverEvent.Action.SHOW_ITEM, HoverEvent.ItemStackInfo(stack)))
    }

    override fun asText(withExtra: Boolean): Component =
        Component.literal(".").withStyle(asStyle(withExtra))

    object Type : InlineDataType<RealmBlueprintInlineData> {
        private val ID = Miehex_revolution.id("realm_blueprint")
        private val CODEC: Codec<RealmBlueprintInlineData> =
            RealmBlueprint.CODEC.xmap(::RealmBlueprintInlineData) { it.blueprint }

        override fun getId(): ResourceLocation = ID

        override fun getCodec(): Codec<RealmBlueprintInlineData> = CODEC
    }

    companion object {
        val RENDERER_ID: ResourceLocation = Miehex_revolution.id("realm_blueprint")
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

object RealmBlueprintTooltipProvider : CustomTooltipManager.CustomTooltipProvider<RealmBlueprint> {
    private val ID = Miehex_revolution.id("realm_blueprint_tt")

    override fun getId(): ResourceLocation = ID

    override fun getTooltipText(content: RealmBlueprint): List<Component> {
        val (cx, cz) = content.previewCenter()
        val seaText = if (content.seaLevel <= -64) "dry" else content.seaLevel.toString()
        val skyText = content.skyPreset?.key ?: "auto"
        val lines = mutableListOf<Component>(
            Component.translatable(
                "miehex_revolution.tooltip.realm_blueprint.header",
                content.slotSummary(),
            ).withStyle(ChatFormatting.LIGHT_PURPLE),
            Component.translatable(
                "miehex_revolution.tooltip.realm_blueprint.env",
                seaText,
                skyText,
            ).withStyle(ChatFormatting.AQUA),
        )
        if (!content.isVoid) {
            lines.add(
                Component.translatable(
                    "miehex_revolution.tooltip.realm_blueprint.center",
                    "%.0f".format(cx),
                    "%.0f".format(cz),
                    content.totalStamps(),
                ).withStyle(ChatFormatting.GRAY),
            )
        }
        if (content.biomes.isNotEmpty()) {
            lines.add(
                Component.translatable(
                    "miehex_revolution.tooltip.realm_blueprint.biomes",
                    content.biomes.size,
                ).withStyle(ChatFormatting.LIGHT_PURPLE),
            )
        }
        return lines
    }

    override fun getTooltipData(content: RealmBlueprint): Optional<TooltipComponent> =
        Optional.of(RealmBlueprintTooltipData(content))

    override fun getCodec(): Codec<RealmBlueprint> = RealmBlueprint.CODEC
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
        InlineAPI.INSTANCE.addDataType(RealmBlueprintInlineData.Type)
        CustomTooltipManager.registerProvider(NoiseMapTooltipProvider)
        CustomTooltipManager.registerProvider(RealmBlueprintTooltipProvider)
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

    fun formatBlueprintDisplay(bp: RealmBlueprint): Component {
        val inlineData = RealmBlueprintInlineData(bp)
        val hoverStyle = inlineData.extraStyle.withColor(TextColor.fromRgb(RealmBlueprintIota.COLOR_RGB))
        val slotPart = NoiseChannel.entries.joinToString(" ") {
            "${it.shortCode}${if (bp.channels.containsKey(it)) "✓" else "·"}"
        }
        val modeTag = if (bp.isVoid) "VOID" else slotPart
        val biomeSuffix = if (bp.biomes.isNotEmpty()) " [${bp.biomes.size}B]" else ""
        return Component.empty()
            .append(inlineData.asText(true))
            .append(Component.literal(" $modeTag$biomeSuffix").withStyle(hoverStyle))
    }
}

package cn.xm1221.MieHexRevolution.fabric

import cn.xm1221.MieHexRevolution.Miehex_revolution
import cn.xm1221.MieHexRevolution.Miehex_revolutionClient
import cn.xm1221.MieHexRevolution.block.astrolabe.client.RealmAstrolabeBlockEntityRenderer
import cn.xm1221.MieHexRevolution.block.idea.client.IdeaBlockEntityRenderer
import cn.xm1221.MieHexRevolution.block.keystone.client.RealmKeystoneBlockEntityRenderer
import cn.xm1221.MieHexRevolution.client.EngravedItemOverlayRenderer
import cn.xm1221.MieHexRevolution.client.ideawork.BiomeSpiritClientVisuals
import cn.xm1221.MieHexRevolution.client.ideawork.BiomeSpiritTooltipComponent
import cn.xm1221.MieHexRevolution.client.ideawork.GenesisWorldVfxRenderer
import cn.xm1221.MieHexRevolution.client.ideawork.NoiseMapTooltipComponent
import cn.xm1221.MieHexRevolution.client.ideawork.NoisePreviewTextureCache
import cn.xm1221.MieHexRevolution.client.ideawork.RealmTooltipComponent
import cn.xm1221.MieHexRevolution.client.pigment.CustomPigmentTextures
import cn.xm1221.MieHexRevolution.ideawork.tooltip.BiomeSpiritTooltipData
import cn.xm1221.MieHexRevolution.ideawork.tooltip.NoiseMapTooltipData
import cn.xm1221.MieHexRevolution.ideawork.tooltip.RealmTooltipData
import cn.xm1221.MieHexRevolution.registry.Miehex_revolutionBlocks
import dev.architectury.registry.ReloadListenerRegistry
import net.fabricmc.api.ClientModInitializer
import net.fabricmc.fabric.api.client.model.loading.v1.ModelLoadingPlugin
import net.fabricmc.fabric.api.client.rendering.v1.ColorProviderRegistry
import net.fabricmc.fabric.api.client.rendering.v1.TooltipComponentCallback
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderEvents
import net.minecraft.server.packs.PackType

object FabricMiehex_revolutionClient : ClientModInitializer {
    override fun onInitializeClient() {
        Miehex_revolutionClient.init()
        IdeaBlockEntityRenderer.register()
        RealmKeystoneBlockEntityRenderer.register()
        RealmAstrolabeBlockEntityRenderer.register()
        WorldRenderEvents.AFTER_TRANSLUCENT.register { ctx ->
            ctx.matrixStack()?.let { stack ->
                GenesisWorldVfxRenderer.renderWorld(stack, ctx.camera(), ctx.tickDelta())
            }
        }
        TooltipComponentCallback.EVENT.register { data ->
            when (data) {
                is NoiseMapTooltipData -> NoiseMapTooltipComponent(data)
                is BiomeSpiritTooltipData -> BiomeSpiritTooltipComponent(data)
                is RealmTooltipData -> RealmTooltipComponent(data)
                else -> null
            }
        }
        ColorProviderRegistry.ITEM.register(
            { stack, tintIndex -> BiomeSpiritClientVisuals.getItemColor(stack, tintIndex) },
            Miehex_revolutionBlocks.BIOME_SPIRIT.get(),
        )
        ReloadListenerRegistry.register(
            PackType.CLIENT_RESOURCES,
            CustomPigmentTextures.RELOAD_LISTENER,
            Miehex_revolution.id("custom_pigment_textures"),
        )
        ReloadListenerRegistry.register(
            PackType.CLIENT_RESOURCES,
            EngravedItemOverlayRenderer.RELOAD_LISTENER,
            Miehex_revolution.id("engraved_item_overlays"),
        )
        ReloadListenerRegistry.register(
            PackType.CLIENT_RESOURCES,
            NoisePreviewTextureCache.RELOAD_LISTENER,
            Miehex_revolution.id("ideawork_preview_cache"),
        )
        ModelLoadingPlugin.register { ctx ->
            ctx.addModels(EngravedItemOverlayRenderer.allRegisteredModels())
        }
    }
}

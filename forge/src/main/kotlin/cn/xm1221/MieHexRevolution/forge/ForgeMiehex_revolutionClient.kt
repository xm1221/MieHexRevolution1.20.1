package cn.xm1221.MieHexRevolution.forge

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
import net.minecraftforge.client.ConfigScreenHandler.ConfigScreenFactory
import net.minecraftforge.client.event.ModelEvent
import net.minecraftforge.client.event.RegisterClientReloadListenersEvent
import net.minecraftforge.client.event.RegisterClientTooltipComponentFactoriesEvent
import net.minecraftforge.client.event.RegisterColorHandlersEvent
import net.minecraftforge.client.event.RenderLevelStageEvent
import net.minecraftforge.eventbus.api.SubscribeEvent
import net.minecraftforge.fml.event.lifecycle.FMLClientSetupEvent
import thedarkcolour.kotlinforforge.forge.LOADING_CONTEXT

object ForgeMiehex_revolutionClient {
    @Suppress("UNUSED_PARAMETER")
    fun init(event: FMLClientSetupEvent) {
        event.enqueueWork {
            Miehex_revolutionClient.init()
            IdeaBlockEntityRenderer.register()
            RealmKeystoneBlockEntityRenderer.register()
            RealmAstrolabeBlockEntityRenderer.register()
        }
        LOADING_CONTEXT.registerExtensionPoint(ConfigScreenFactory::class.java) {
            ConfigScreenFactory { _, parent -> Miehex_revolutionClient.getConfigScreen(parent) }
        }
    }

    @SubscribeEvent
    fun onRegisterClientTooltipComponents(event: RegisterClientTooltipComponentFactoriesEvent) {
        event.register(NoiseMapTooltipData::class.java, ::NoiseMapTooltipComponent)
        event.register(BiomeSpiritTooltipData::class.java, ::BiomeSpiritTooltipComponent)
        event.register(RealmTooltipData::class.java, ::RealmTooltipComponent)
    }

    @SubscribeEvent
    fun onRegisterItemColors(event: RegisterColorHandlersEvent.Item) {
        event.register(
            { stack, tintIndex -> BiomeSpiritClientVisuals.getItemColor(stack, tintIndex) },
            Miehex_revolutionBlocks.BIOME_SPIRIT.get(),
        )
    }

    @SubscribeEvent
    fun onRegisterReloadListeners(event: RegisterClientReloadListenersEvent) {
        event.registerReloadListener(CustomPigmentTextures.RELOAD_LISTENER)
        event.registerReloadListener(EngravedItemOverlayRenderer.RELOAD_LISTENER)
        event.registerReloadListener(NoisePreviewTextureCache.RELOAD_LISTENER)
    }

    @SubscribeEvent
    fun onRegisterAdditionalModels(event: ModelEvent.RegisterAdditional) {
        for (id in EngravedItemOverlayRenderer.allRegisteredModels()) {
            event.register(id)
        }
    }

    fun onRenderLevelStage(event: RenderLevelStageEvent) {
        if (event.stage != RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS) return
        GenesisWorldVfxRenderer.renderWorld(event.poseStack, event.camera, event.partialTick)
    }
}

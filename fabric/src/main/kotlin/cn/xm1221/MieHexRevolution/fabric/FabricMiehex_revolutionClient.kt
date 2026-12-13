package cn.xm1221.MieHexRevolution.fabric

import cn.xm1221.MieHexRevolution.Miehex_revolution
import cn.xm1221.MieHexRevolution.Miehex_revolutionClient
import cn.xm1221.MieHexRevolution.block.idea.client.IdeaBlockEntityRenderer
import cn.xm1221.MieHexRevolution.client.EngravedItemOverlayRenderer
import cn.xm1221.MieHexRevolution.client.pigment.CustomPigmentTextures
import dev.architectury.registry.ReloadListenerRegistry
import net.fabricmc.api.ClientModInitializer
import net.fabricmc.fabric.api.client.model.loading.v1.ModelLoadingPlugin
import net.minecraft.server.packs.PackType

/**
 * Client entrypoint: config (Cloth AutoConfig) and the Idea Block renderer.
 */
object FabricMiehex_revolutionClient : ClientModInitializer {
    override fun onInitializeClient() {
        Miehex_revolutionClient.init()
        IdeaBlockEntityRenderer.register()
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
        ModelLoadingPlugin.register { ctx ->
            ctx.addModels(EngravedItemOverlayRenderer.allRegisteredModels())
        }
    }
}

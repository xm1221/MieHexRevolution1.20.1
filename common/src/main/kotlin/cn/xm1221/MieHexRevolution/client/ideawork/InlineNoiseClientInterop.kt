package cn.xm1221.MieHexRevolution.client.ideawork

import cn.xm1221.MieHexRevolution.interop.inline.NoiseMapInlineData
import cn.xm1221.MieHexRevolution.interop.inline.RealmBlueprintInlineData
import com.mojang.blaze3d.systems.RenderSystem
import com.samsthenerd.inline.api.client.GlowHandling
import com.samsthenerd.inline.api.client.InlineClientAPI
import com.samsthenerd.inline.api.client.InlineRenderer
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.network.chat.Style
import net.minecraft.resources.ResourceLocation

object NoiseMapInlineRenderer : InlineRenderer<NoiseMapInlineData> {
    override fun getId(): ResourceLocation = NoiseMapInlineData.RENDERER_ID

    override fun charWidth(data: NoiseMapInlineData?, style: Style?, codepoint: Int): Int = 9

    override fun getGlowPreference(forData: NoiseMapInlineData?): GlowHandling = GlowHandling.None()

    override fun render(
        data: NoiseMapInlineData?,
        context: GuiGraphics?,
        index: Int,
        style: Style?,
        codepoint: Int,
        trContext: InlineRenderer.TextRenderingContext?,
    ): Int {
        if (data == null || context == null) return 0
        if (trContext != null && trContext.isGlowy) return 9
        val cached = NoisePreviewTextureCache.getOrCreateNoiseMap(data.map)
        val pose = context.pose()
        pose.pushPose()
        pose.translate(0f, -0.5f, 1f)
        RenderSystem.enableDepthTest()
        RenderSystem.enableBlend()
        RenderSystem.setShaderColor(1f, 1f, 1f, 1f)
        context.blit(
            cached.textureId,
            0,
            0,
            8,
            8,
            1f,
            1f,
            44,
            44,
            cached.width,
            cached.height,
        )
        pose.popPose()
        return 9
    }
}

object RealmBlueprintInlineRenderer : InlineRenderer<RealmBlueprintInlineData> {
    override fun getId(): ResourceLocation = RealmBlueprintInlineData.RENDERER_ID

    override fun charWidth(data: RealmBlueprintInlineData?, style: Style?, codepoint: Int): Int = 9

    override fun getGlowPreference(forData: RealmBlueprintInlineData?): GlowHandling = GlowHandling.None()

    override fun render(
        data: RealmBlueprintInlineData?,
        context: GuiGraphics?,
        index: Int,
        style: Style?,
        codepoint: Int,
        trContext: InlineRenderer.TextRenderingContext?,
    ): Int {
        if (data == null || context == null) return 0
        if (trContext != null && trContext.isGlowy) return 9
        val cached = NoisePreviewTextureCache.getOrCreateBlueprint(data.blueprint)
        val pose = context.pose()
        pose.pushPose()
        pose.translate(0f, -0.5f, 1f)
        RenderSystem.enableDepthTest()
        RenderSystem.enableBlend()
        RenderSystem.setShaderColor(1f, 1f, 1f, 1f)
        context.blit(
            cached.textureId,
            0,
            0,
            8,
            8,
            0f,
            0f,
            cached.width,
            cached.height,
            cached.width,
            cached.height,
        )
        pose.popPose()
        return 9
    }
}

/**
 * Registers Inline 2D/3D miniature thumbnail renderers on the client.
 * Loaded only when `Platform.isModLoaded("inline")` is true.
 */
object InlineNoiseClientInterop {
    private var initialized = false

    fun init() {
        if (initialized) return
        initialized = true
        InlineClientAPI.INSTANCE.addRenderer(NoiseMapInlineRenderer)
        InlineClientAPI.INSTANCE.addRenderer(RealmBlueprintInlineRenderer)
    }
}

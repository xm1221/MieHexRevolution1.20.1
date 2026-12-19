package cn.xm1221.MieHexRevolution.client.ideawork

import cn.xm1221.MieHexRevolution.interop.inline.NoiseMapInlineData
import cn.xm1221.MieHexRevolution.interop.inline.RealmBlueprintInlineData
import cn.xm1221.MieHexRevolution.interop.inline.RealmInlineData
import com.mojang.blaze3d.systems.RenderSystem
import com.samsthenerd.inline.api.client.GlowHandling
import com.samsthenerd.inline.api.client.InlineClientAPI
import com.samsthenerd.inline.api.client.InlineRenderer
import net.minecraft.Util
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.network.chat.Style
import net.minecraft.resources.ResourceLocation
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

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
        // Parchment mini-map border around 8x8 initial-chunk thumbnail
        context.fill(0, 0, 8, 8, 0xFFCFB888.toInt())
        context.blit(
            cached.textureId,
            1,
            1,
            6,
            6,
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

object RealmInlineRenderer : InlineRenderer<RealmInlineData> {
    override fun getId(): ResourceLocation = RealmInlineData.RENDERER_ID

    override fun charWidth(data: RealmInlineData?, style: Style?, codepoint: Int): Int = 9

    override fun getGlowPreference(forData: RealmInlineData?): GlowHandling = GlowHandling.None()

    override fun render(
        data: RealmInlineData?,
        context: GuiGraphics?,
        index: Int,
        style: Style?,
        codepoint: Int,
        trContext: InlineRenderer.TextRenderingContext?,
    ): Int {
        if (data == null || context == null) return 0
        if (trContext != null && trContext.isGlowy) return 9
        val realm = data.realm
        val t = (Util.getMillis() % 60_000L) / 1000.0
        val mainArgb = (0xFF shl 24) or (realm.colorRgb and 0xFFFFFF)
        val accentArgb = (0xFF shl 24) or (realm.accentColors.firstOrNull() ?: 0xE6C8FF)

        val pose = context.pose()
        pose.pushPose()
        pose.translate(0f, -0.5f, 1f)
        RenderSystem.enableDepthTest()
        RenderSystem.enableBlend()
        RenderSystem.setShaderColor(1f, 1f, 1f, 1f)

        // Deep portal frame
        context.fill(1, 0, 7, 8, 0xFF1A162C.toInt())
        context.fill(0, 1, 8, 7, 0xFF1A162C.toInt())

        // Animated swirling orb dots
        for (i in 0 until 4) {
            val a = t * 2.6 + i * (PI * 0.5)
            val px = (3.5 + cos(a) * 2.4).roundToInt().coerceIn(0, 7)
            val py = (3.5 + sin(a) * 2.4).roundToInt().coerceIn(0, 7)
            context.fill(px, py, px + 1, py + 1, if (i % 2 == 0) mainArgb else accentArgb)
        }
        // Bright center spark
        context.fill(3, 3, 5, 5, mainArgb)
        context.fill(3, 3, 4, 4, 0xFFFFFFFF.toInt())

        pose.popPose()
        return 9
    }
}

/**
 * Registers Inline miniature thumbnail renderers on the client.
 * Loaded only when `Platform.isModLoaded("inline")` is true.
 */
object InlineNoiseClientInterop {
    private var initialized = false

    fun init() {
        if (initialized) return
        initialized = true
        InlineClientAPI.INSTANCE.addRenderer(NoiseMapInlineRenderer)
        InlineClientAPI.INSTANCE.addRenderer(RealmBlueprintInlineRenderer)
        InlineClientAPI.INSTANCE.addRenderer(RealmInlineRenderer)
    }
}

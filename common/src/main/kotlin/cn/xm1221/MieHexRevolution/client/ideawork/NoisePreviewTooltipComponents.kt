package cn.xm1221.MieHexRevolution.client.ideawork

import cn.xm1221.MieHexRevolution.ideawork.noise.NoiseChannel
import cn.xm1221.MieHexRevolution.ideawork.tooltip.NoiseMapTooltipData
import cn.xm1221.MieHexRevolution.ideawork.tooltip.RealmBlueprintTooltipData
import com.mojang.blaze3d.systems.RenderSystem
import net.minecraft.client.gui.Font
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.gui.screens.inventory.tooltip.ClientTooltipComponent

class NoiseMapTooltipComponent(
    private val data: NoiseMapTooltipData,
) : ClientTooltipComponent {

    override fun getHeight(): Int = 98

    override fun getWidth(font: Font): Int = 96

    override fun renderImage(font: Font, x: Int, y: Int, guiGraphics: GuiGraphics) {
        val cached = NoisePreviewTextureCache.getOrCreateNoiseMap(data.map)
        RenderSystem.enableBlend()
        RenderSystem.setShaderColor(1f, 1f, 1f, 1f)
        guiGraphics.blit(
            cached.textureId,
            x + 2,
            y + 2,
            92,
            92,
            0f,
            0f,
            cached.width,
            cached.height,
            cached.width,
            cached.height,
        )
    }
}

class RealmBlueprintTooltipComponent(
    private val data: RealmBlueprintTooltipData,
) : ClientTooltipComponent {

    override fun getHeight(): Int = 102

    override fun getWidth(font: Font): Int = 144

    override fun renderImage(font: Font, x: Int, y: Int, guiGraphics: GuiGraphics) {
        val bp = data.blueprint
        val cached = NoisePreviewTextureCache.getOrCreateBlueprint(bp)
        RenderSystem.enableBlend()
        RenderSystem.setShaderColor(1f, 1f, 1f, 1f)
        guiGraphics.blit(
            cached.textureId,
            x + 2,
            y + 2,
            96,
            96,
            0f,
            0f,
            cached.width,
            cached.height,
            cached.width,
            cached.height,
        )

        val badgeX = x + 102
        for (channel in NoiseChannel.entries) {
            val mounted = bp.channels[channel] != null
            val rowY = y + 3 + channel.slot * 16
            val bg = if (mounted) 0xCC243B4A.toInt() else 0xAA171A24.toInt()
            val accent = if (mounted) 0xFF62E6B8.toInt() else 0xFF4B5563.toInt()
            guiGraphics.fill(badgeX, rowY, badgeX + 40, rowY + 13, bg)
            guiGraphics.fill(badgeX, rowY, badgeX + 2, rowY + 13, accent)
            val label = "${channel.shortCode} ${if (mounted) "✓" else "·"}"
            val textColor = if (mounted) 0xE2FFF4 else 0x808A9B
            guiGraphics.drawString(font, label, badgeX + 5, rowY + 3, textColor, false)
        }
    }
}

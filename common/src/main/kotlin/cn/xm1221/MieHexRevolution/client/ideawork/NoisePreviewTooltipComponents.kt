package cn.xm1221.MieHexRevolution.client.ideawork

import cn.xm1221.MieHexRevolution.ideawork.noise.NoiseChannel
import cn.xm1221.MieHexRevolution.ideawork.tooltip.BiomeSpiritTooltipData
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

    override fun getHeight(): Int = if (data.blueprint.biomes.isNotEmpty()) 114 else 102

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

        if (bp.biomes.isNotEmpty()) {
            val stripY = y + 101
            val maxDots = bp.biomes.size.coerceAtMost(10)
            for (i in 0 until maxDots) {
                val colors = BiomeSpiritClientVisuals.resolveColors(bp.biomes[i].spirit)
                val sx = x + 2 + i * 10
                guiGraphics.fill(sx, stripY, sx + 8, stripY + 8, (0xFF shl 24) or colors.skyRgb)
                guiGraphics.fill(sx, stripY + 4, sx + 8, stripY + 8, (0xFF shl 24) or colors.surfaceRgb)
            }
            val countText = "${bp.biomes.size}✦"
            guiGraphics.drawString(font, countText, x + 108, stripY + 1, 0xD8B4FE, false)
        }
    }
}

class BiomeSpiritTooltipComponent(
    private val data: BiomeSpiritTooltipData,
) : ClientTooltipComponent {

    override fun getHeight(): Int = 28

    override fun getWidth(font: Font): Int = 104

    override fun renderImage(font: Font, x: Int, y: Int, guiGraphics: GuiGraphics) {
        val colors = BiomeSpiritClientVisuals.resolveColors(data.spec)

        // Framed 100x8 sky -> fog gradient strip
        val barX = x + 2
        val barY = y + 2
        val barW = 100
        guiGraphics.fill(barX - 1, barY - 1, barX + barW + 1, barY + 9, 0xFF2B283A.toInt())
        for (px in 0 until barW step 2) {
            val t = px.toFloat() / (barW - 1)
            val argb = (0xFF shl 24) or lerpRgb(colors.skyRgb, colors.fogRgb, t)
            guiGraphics.fill(barX + px, barY, (barX + px + 2).coerceAtMost(barX + barW), barY + 8, argb)
        }

        // 4 framed 10x10 swatches: water, grass, foliage, surface
        val swatches = intArrayOf(colors.waterRgb, colors.grassRgb, colors.foliageRgb, colors.surfaceRgb)
        val swatchY = y + 13
        for (i in swatches.indices) {
            val sx = x + 2 + i * 14
            guiGraphics.fill(sx, swatchY, sx + 10, swatchY + 10, 0xFF2B283A.toInt())
            guiGraphics.fill(sx + 1, swatchY + 1, sx + 9, swatchY + 9, (0xFF shl 24) or swatches[i])
        }
    }

    private fun lerpRgb(a: Int, b: Int, t: Float): Int {
        val ft = t.coerceIn(0f, 1f)
        val ar = (a ushr 16) and 0xFF
        val ag = (a ushr 8) and 0xFF
        val ab = a and 0xFF
        val br = (b ushr 16) and 0xFF
        val bg = (b ushr 8) and 0xFF
        val bb = b and 0xFF
        val r = (ar + (br - ar) * ft).toInt().coerceIn(0, 255)
        val g = (ag + (bg - ag) * ft).toInt().coerceIn(0, 255)
        val bl = (ab + (bb - ab) * ft).toInt().coerceIn(0, 255)
        return (r shl 16) or (g shl 8) or bl
    }
}

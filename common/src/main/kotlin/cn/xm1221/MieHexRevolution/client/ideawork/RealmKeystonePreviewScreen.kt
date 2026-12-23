package cn.xm1221.MieHexRevolution.client.ideawork

import at.petrak.hexcasting.api.misc.MediaConstants
import at.petrak.hexcasting.common.lib.HexItems
import cn.xm1221.MieHexRevolution.block.astrolabe.RealmSanctumStructure
import cn.xm1221.MieHexRevolution.block.keystone.KeystonePhase
import cn.xm1221.MieHexRevolution.block.keystone.RealmKeystoneBlockEntity
import cn.xm1221.MieHexRevolution.client.ideawork.NoisePreviewTextureCache.PreviewLayerMode
import cn.xm1221.MieHexRevolution.ideawork.keystone.RealmKeystoneCost
import cn.xm1221.MieHexRevolution.ideawork.noise.FiniteChunkMath
import cn.xm1221.MieHexRevolution.ideawork.noise.NoiseChannel
import cn.xm1221.MieHexRevolution.ideawork.noise.RealmBlueprint
import cn.xm1221.MieHexRevolution.item.BiomeSpiritItem
import com.mojang.blaze3d.systems.RenderSystem
import net.minecraft.ChatFormatting
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.gui.screens.Screen
import net.minecraft.core.BlockPos
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.network.chat.Component
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import org.lwjgl.glfw.GLFW
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Interactive stylized Hex-slate & cartography World Preview Screen for [RealmKeystoneBlockEntity].
 *
 * Follows `minecraft-gui-art-direction`: integer pixel geometry, parchment/bronze map bezel,
 * deep slate ledger panel, zero blur/marketing cards, and live world-coordinate inspection.
 */
class RealmKeystonePreviewScreen(
    private val keystonePos: BlockPos,
) : Screen(Component.translatable("miehex_revolution.keystone.preview.title")) {

    private var layerMode: PreviewLayerMode = PreviewLayerMode.TERRAIN_BIOME
    private var zoomLevel: Int = 1
    private var panX: Double = 0.0
    private var panZ: Double = 0.0
    private var draggingMap: Boolean = false
    private var lastMouseX: Double = 0.0
    private var lastMouseY: Double = 0.0

    private var ledgerScroll: Int = 0
    private var ledgerMaxScroll: Int = 0
    private var draggingScrollbar: Boolean = false
    private var scrollbarDragOffset: Int = 0
    private var ledgerViewportTop: Int = 0
    private var ledgerViewportBottom: Int = 0
    private var ledgerScrollbarX: Int = 0
    private var ledgerThumbY: Int = 0
    private var ledgerThumbH: Int = 0

    private var panelX: Int = 0
    private var panelY: Int = 0
    private val panelW: Int = 344
    private val panelH: Int = 218

    private val mapBoxSize: Int = 160
    private var mapX: Int = 0
    private var mapY: Int = 0
    private var infoX: Int = 0

    override fun isPauseScreen(): Boolean = false

    override fun init() {
        panelX = (width - panelW) / 2
        panelY = (height - panelH) / 2
        mapX = panelX + 10
        mapY = panelY + 34
        infoX = mapX + mapBoxSize + 12
    }

    override fun render(guiGraphics: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
        renderBackground(guiGraphics)
        val mc = Minecraft.getInstance()
        val level = mc.level
        val be = level?.getBlockEntity(keystonePos) as? RealmKeystoneBlockEntity
        if (be == null) {
            onClose()
            return
        }

        // Main outer Hex-slate frame
        drawSlatePanel(guiGraphics, panelX, panelY, panelW, panelH)

        if (be.isReturnGate) {
            renderReturnGateView(guiGraphics, be)
            super.render(guiGraphics, mouseX, mouseY, partialTick)
            return
        }

        val bp = be.blueprint
        val req = be.currentRequirement()
        val targetR = be.targetRadius.coerceIn(0, 8)
        val builtR = be.builtRadius

        // Header bar
        val titleComp = Component.translatable("miehex_revolution.keystone.preview.title")
        guiGraphics.drawString(font, titleComp, panelX + 10, panelY + 7, 0xF2E8FF, false)

        val phaseComp = Component.translatable("miehex_revolution.keystone.phase.${be.phase.name.lowercase()}")
        val phaseCol = when (be.phase) {
            KeystonePhase.CONFIGURING -> 0xD8A8FF
            KeystonePhase.INCUBATING -> 0xFFE27A
            KeystonePhase.READY -> 0x7CF59A
            KeystonePhase.OPENING -> 0x90F4FF
            KeystonePhase.OPEN -> 0x62E6FF
        }
        val phaseW = font.width(phaseComp) + 8
        val badgeX = panelX + panelW - 10 - phaseW
        guiGraphics.fill(badgeX, panelY + 5, badgeX + phaseW, panelY + 17, 0xFF28223D.toInt())
        guiGraphics.fill(badgeX, panelY + 5, badgeX + 2, panelY + 17, (0xFF shl 24) or phaseCol)
        guiGraphics.drawString(font, phaseComp, badgeX + 5, panelY + 7, phaseCol, false)

        // Layer mode tabs + zoom controls above map
        drawMapTabs(guiGraphics, mouseX, mouseY)

        // Map frame (parchment-bronze cartography rim)
        drawMapBezel(guiGraphics, mapX - 3, mapY - 3, mapBoxSize + 6, mapBoxSize + 6)

        val mapTex = NoisePreviewTextureCache.getOrCreateKeystoneMap(
            bp = bp,
            builtRadius = builtR,
            targetRadius = targetR,
            layerMode = layerMode,
            mapSize = NoisePreviewTextureCache.KEYSTONE_MAP_SIZE,
        )

        clampPan()
        guiGraphics.enableScissor(mapX, mapY, mapX + mapBoxSize, mapY + mapBoxSize)
        RenderSystem.enableBlend()
        RenderSystem.setShaderColor(1f, 1f, 1f, 1f)
        val drawSize = mapBoxSize * zoomLevel
        val offsetX = (mapBoxSize - drawSize) * 0.5 - panX * (drawSize - mapBoxSize) * 0.5
        val offsetY = (mapBoxSize - drawSize) * 0.5 - panZ * (drawSize - mapBoxSize) * 0.5
        guiGraphics.blit(
            mapTex.textureId,
            mapX + offsetX.roundToInt(),
            mapY + offsetY.roundToInt(),
            drawSize,
            drawSize,
            0f,
            0f,
            mapTex.width,
            mapTex.height,
            mapTex.width,
            mapTex.height,
        )
        guiGraphics.disableScissor()

        // Zoom badge at top-right of map
        val zoomLabel = "${zoomLevel}x"
        val zw = font.width(zoomLabel) + 6
        guiGraphics.fill(mapX + mapBoxSize - zw - 2, mapY + 2, mapX + mapBoxSize - 2, mapY + 13, 0xCC161322.toInt())
        guiGraphics.drawString(font, zoomLabel, mapX + mapBoxSize - zw + 1, mapY + 4, 0xE6D8FF, false)

        val hoveredWorldPos = computeHoveredWorldPos(mouseX, mouseY, offsetX, offsetY, drawSize, targetR)
        val hoveredBiomeIdx = if (hoveredWorldPos != null && bp.biomes.isNotEmpty()) {
            bp.sampleBiomeIndexAt(hoveredWorldPos.first.toDouble(), hoveredWorldPos.second.toDouble())
                .takeIf { it in bp.biomes.indices } ?: 0
        } else {
            -1
        }

        if (layerMode == PreviewLayerMode.BIOME_ZONES) {
            renderBiomeZoneLegend(guiGraphics, bp, hoveredBiomeIdx)
        }

        // Bottom live coordinate/biome/height inspector bar under map
        renderHoverBar(guiGraphics, bp, builtR, hoveredWorldPos, hoveredBiomeIdx)

        // Right-hand scrollable info ledger
        renderInfoLedger(guiGraphics, be, bp, req, builtR, targetR, phaseCol, hoveredBiomeIdx, mouseX, mouseY)

        // Hover tooltip for visual channel icon chips
        renderChannelChipTooltips(guiGraphics, bp, mouseX, mouseY)

        super.render(guiGraphics, mouseX, mouseY, partialTick)
    }

    private fun computeHoveredWorldPos(
        mouseX: Int,
        mouseY: Int,
        offsetX: Double,
        offsetY: Double,
        drawSize: Int,
        targetR: Int,
    ): Pair<Int, Int>? {
        if (mouseX !in mapX until (mapX + mapBoxSize) || mouseY !in mapY until (mapY + mapBoxSize)) {
            return null
        }
        val u = ((mouseX - (mapX + offsetX)) / drawSize.toDouble()).coerceIn(0.0, 0.9999)
        val v = ((mouseY - (mapY + offsetY)) / drawSize.toDouble()).coerceIn(0.0, 0.9999)
        val minBlock = -targetR * 16.0
        val totalBlocks = (2 * targetR + 1) * 16.0
        val wx = floor(minBlock + u * totalBlocks).toInt()
        val wz = floor(minBlock + v * totalBlocks).toInt()
        return wx to wz
    }

    private fun renderBiomeZoneLegend(guiGraphics: GuiGraphics, bp: RealmBlueprint, hoveredBiomeIdx: Int) {
        val pillX = mapX + 3
        val pillY = mapY + mapBoxSize - 15
        if (hoveredBiomeIdx in bp.biomes.indices) {
            val entry = bp.biomes[hoveredBiomeIdx]
            val col = BiomeSpiritClientVisuals.resolveColors(entry.spirit).surfaceRgb
            val name = BiomeSpiritItem.pureBiomeName(entry.spirit).string
            val clipped = font.plainSubstrByWidth(name, mapBoxSize - 24)
            val pillW = (16 + font.width(clipped)).coerceAtMost(mapBoxSize - 6)
            guiGraphics.fill(pillX, pillY, pillX + pillW, pillY + 12, 0xFF3D345C.toInt())
            guiGraphics.fill(pillX + 1, pillY + 1, pillX + pillW - 1, pillY + 11, 0xCC161322.toInt())
            guiGraphics.fill(pillX + 3, pillY + 3, pillX + 9, pillY + 9, (0xFF shl 24) or col)
            guiGraphics.drawString(font, clipped, pillX + 12, pillY + 2, 0xF2E8FF, false)
            return
        }

        if (bp.biomes.isEmpty()) {
            val label = Component.translatable("miehex_revolution.keystone.preview.default_biome").string
            val clipped = font.plainSubstrByWidth(label, mapBoxSize - 14)
            val pillW = (8 + font.width(clipped)).coerceAtMost(mapBoxSize - 6)
            guiGraphics.fill(pillX, pillY, pillX + pillW, pillY + 12, 0xFF3D345C.toInt())
            guiGraphics.fill(pillX + 1, pillY + 1, pillX + pillW - 1, pillY + 11, 0xCC161322.toInt())
            guiGraphics.drawString(font, clipped, pillX + 4, pillY + 2, 0xB8B0CC, false)
            return
        }

        val maxSwatches = bp.biomes.size.coerceAtMost(8)
        val countText = if (bp.biomes.size > maxSwatches) "+${bp.biomes.size - maxSwatches}" else "${bp.biomes.size}"
        val textW = font.width(countText)
        val pillW = (6 + maxSwatches * 8 + textW + 4).coerceAtMost(mapBoxSize - 6)
        guiGraphics.fill(pillX, pillY, pillX + pillW, pillY + 12, 0xFF3D345C.toInt())
        guiGraphics.fill(pillX + 1, pillY + 1, pillX + pillW - 1, pillY + 11, 0xCC161322.toInt())
        for (i in 0 until maxSwatches) {
            val col = BiomeSpiritClientVisuals.resolveColors(bp.biomes[i].spirit).surfaceRgb
            val sx = pillX + 3 + i * 8
            guiGraphics.fill(sx, pillY + 3, sx + 6, pillY + 9, (0xFF shl 24) or col)
        }
        guiGraphics.drawString(font, countText, pillX + 4 + maxSwatches * 8, pillY + 2, 0xD8B4FE, false)
    }

    private fun drawMapTabs(guiGraphics: GuiGraphics, mouseX: Int, mouseY: Int) {
        val tabs = listOf(
            PreviewLayerMode.TERRAIN_BIOME to "miehex_revolution.keystone.preview.tab.terrain",
            PreviewLayerMode.ELEVATION to "miehex_revolution.keystone.preview.tab.elevation",
            PreviewLayerMode.BIOME_ZONES to "miehex_revolution.keystone.preview.tab.biomes",
        )
        var tx = mapX
        val ty = panelY + 19
        for ((mode, key) in tabs) {
            val label = Component.translatable(key)
            val w = font.width(label) + 8
            val active = layerMode == mode
            val hovered = mouseX in tx until (tx + w) && mouseY in ty until (ty + 11)
            val bg = when {
                active -> 0xFF4C3C7A.toInt()
                hovered -> 0xFF332A4E.toInt()
                else -> 0xFF211C33.toInt()
            }
            val border = if (active) 0xFFB896FF.toInt() else 0xFF3D345C.toInt()
            guiGraphics.fill(tx, ty, tx + w, ty + 11, border)
            guiGraphics.fill(tx + 1, ty + 1, tx + w - 1, ty + 10, bg)
            guiGraphics.drawString(font, label, tx + 4, ty + 2, if (active) 0xFFFFFF else 0xB8B0CC, false)
            tx += w + 3
        }

        // Spacious -, +, Reset buttons on the right side of tab bar
        val resetW = 16
        val stepW = 13
        val resetX = mapX + mapBoxSize - resetW
        val plusX = resetX - stepW - 1
        val minusX = plusX - stepW - 1
        drawSmallBtn(guiGraphics, minusX, ty, stepW, "-", mouseX, mouseY)
        drawSmallBtn(guiGraphics, plusX, ty, stepW, "+", mouseX, mouseY)
        drawSmallBtn(guiGraphics, resetX, ty, resetW, "R", mouseX, mouseY)
    }

    private fun drawSmallBtn(guiGraphics: GuiGraphics, x: Int, y: Int, w: Int, text: String, mx: Int, my: Int) {
        val hovered = mx in x until (x + w) && my in y until (y + 11)
        guiGraphics.fill(x, y, x + w, y + 11, if (hovered) 0xFF9C78E8.toInt() else 0xFF3D345C.toInt())
        guiGraphics.fill(x + 1, y + 1, x + w - 1, y + 10, if (hovered) 0xFF3A3058.toInt() else 0xFF211C33.toInt())
        val tw = font.width(text)
        guiGraphics.drawString(font, text, x + (w - tw) / 2, y + 2, 0xEAE2FF, false)
    }

    private fun renderHoverBar(
        guiGraphics: GuiGraphics,
        bp: RealmBlueprint,
        builtR: Int,
        hoveredWorldPos: Pair<Int, Int>?,
        hoveredBiomeIdx: Int,
    ) {
        val barY = mapY + mapBoxSize + 5
        guiGraphics.fill(mapX - 2, barY, mapX + mapBoxSize + 2, barY + 13, 0xFF141120.toInt())

        if (hoveredWorldPos != null) {
            val (wx, wz) = hoveredWorldPos
            val cx = wx shr 4
            val cz = wz shr 4

            val text = if (bp.isVoid || bp.heightMap == null) {
                if (hoveredBiomeIdx in bp.biomes.indices) {
                    val biomeLabel = BiomeSpiritItem.pureBiomeName(bp.biomes[hoveredBiomeIdx].spirit).string
                    Component.translatable("miehex_revolution.keystone.preview.hover_void_biome", wx, wz, biomeLabel)
                } else {
                    Component.translatable("miehex_revolution.keystone.preview.hover_void", wx, wz)
                }
            } else {
                val y = bp.heightMap!!.sampleForChannel(wx.toDouble(), wz.toDouble(), NoiseChannel.HEIGHT).roundToInt()
                val biomeLabel = if (hoveredBiomeIdx in bp.biomes.indices) {
                    BiomeSpiritItem.pureBiomeName(bp.biomes[hoveredBiomeIdx].spirit).string
                } else {
                    Component.translatable("miehex_revolution.keystone.preview.default_biome").string
                }
                val ringTag = if (builtR in 0 until Int.MAX_VALUE && max(abs(cx), abs(cz)) > builtR) " [+]" else ""
                Component.translatable("miehex_revolution.keystone.preview.hover", wx, wz, y, "$biomeLabel$ringTag")
            }
            val clipped = font.plainSubstrByWidth(text.string, mapBoxSize - 2)
            guiGraphics.drawString(font, clipped, mapX + 2, barY + 3, 0xD8F2FF, false)
        } else {
            val hint = font.plainSubstrByWidth(
                Component.translatable("miehex_revolution.keystone.preview.hover_hint").string,
                mapBoxSize - 2,
            )
            guiGraphics.drawString(font, hint, mapX + 2, barY + 3, 0x9088A8, false)
        }
    }

    private fun renderInfoLedger(
        guiGraphics: GuiGraphics,
        be: RealmKeystoneBlockEntity,
        bp: RealmBlueprint,
        req: RealmKeystoneCost.KeystoneRequirement,
        builtR: Int,
        targetR: Int,
        phaseCol: Int,
        hoveredBiomeIdx: Int,
        mouseX: Int,
        mouseY: Int,
    ) {
        val rightW = panelX + panelW - 10 - infoX
        var y = panelY + 21

        val side = 2 * targetR + 1
        val chunks = FiniteChunkMath.chunksForRadius(targetR)
        val skyKey = bp.skyPreset?.key ?: if (bp.isVoid) "twilight" else "day"
        val skyComp = Component.translatable("miehex_revolution.keystone.sky.$skyKey")
        val seaComp = if (bp.seaLevel <= -64) {
            Component.translatable("miehex_revolution.keystone.preview.sea_dry")
        } else {
            Component.translatable("miehex_revolution.keystone.preview.sea_level", bp.seaLevel)
        }

        val scaleLine = Component.translatable("miehex_revolution.astrolabe.ui.radius_val", chunks, side, side)
            .append(Component.literal(" · "))
            .append(skyComp)
        guiGraphics.drawString(font, font.plainSubstrByWidth(scaleLine.string, rightW), infoX, y, 0x9AD8FF, false)
        y += 11

        // Visual channel icon strip (6 bespoke pixel glyphs) + Sea Level label — replaces raw H/T/M/C/E/W!
        val chipY = y
        for (i in NoiseChannel.entries.indices) {
            val ch = NoiseChannel.entries[i]
            val cx = infoX + i * 14
            val bound = bp.channels.containsKey(ch)
            val border = if (bound) (0xFF shl 24) or RealmChannelGlyphs.channelAccentRgb(ch) else 0xFF342C52.toInt()
            val bg = if (bound) 0xFF26203B.toInt() else 0xFF141120.toInt()
            guiGraphics.fill(cx, chipY, cx + 12, chipY + 12, border)
            guiGraphics.fill(cx + 1, chipY + 1, cx + 11, chipY + 11, bg)
            RealmChannelGlyphs.drawChannelIcon(guiGraphics, ch, cx + 1, chipY + 1, active = bound)
        }
        val seaW = font.width(seaComp)
        guiGraphics.drawString(font, seaComp, infoX + rightW - seaW, chipY + 2, 0xA8D8F5, false)
        y += 15

        // Built vs pending ring legend when expanding
        if (builtR in 0 until targetR) {
            guiGraphics.fill(infoX, y + 1, infoX + 6, y + 7, 0xFF56E8FF.toInt())
            val bComp = Component.translatable("miehex_revolution.keystone.preview.legend_built")
            guiGraphics.drawString(font, bComp, infoX + 9, y, 0x98E8FF, false)
            val exOff = infoX + 14 + font.width(bComp)
            guiGraphics.fill(exOff, y + 1, exOff + 6, y + 7, 0xFFE8B84A.toInt())
            guiGraphics.drawString(font, Component.translatable("miehex_revolution.keystone.preview.legend_expand"), exOff + 9, y, 0xFFE28A, false)
            y += 11
        }

        // Fixed header divider
        guiGraphics.fill(infoX, y, infoX + rightW, y + 1, 0xFF342C52.toInt())
        y += 4

        val breakdown = if (bp.biomes.isEmpty()) {
            emptyList()
        } else {
            NoisePreviewTextureCache.computeBiomeBreakdown(bp, builtR, targetR)
        }
        val showAutoClimateHint = bp.biomes.size > 1 && !bp.hasAnyClimateChannel
        val autoClimateLines = if (showAutoClimateHint) {
            font.split(Component.translatable("miehex_revolution.keystone.preview.auto_climate"), (rightW - 10).coerceAtLeast(60))
        } else {
            emptyList()
        }
        val biomeSectionH = 10 + if (bp.biomes.isEmpty()) {
            10
        } else {
            autoClimateLines.size * 10 + breakdown.size * 10
        }
        val materialsSectionH = if (req.isEmpty) 0 else 10 + 9 + 12 + req.materials.size * 11
        val totalContentH = biomeSectionH + 9 + materialsSectionH

        ledgerViewportTop = y
        ledgerViewportBottom = panelY + panelH - 19
        val viewportH = (ledgerViewportBottom - ledgerViewportTop).coerceAtLeast(16)
        ledgerMaxScroll = (totalContentH - viewportH).coerceAtLeast(0)
        ledgerScroll = ledgerScroll.coerceIn(0, ledgerMaxScroll)
        val hasScrollbar = ledgerMaxScroll > 0
        val contentW = if (hasScrollbar) rightW - 6 else rightW

        val hoveredEntry = bp.biomes.getOrNull(hoveredBiomeIdx)
        var cy = ledgerViewportTop - ledgerScroll

        guiGraphics.enableScissor(infoX - 1, ledgerViewportTop, infoX + rightW + 1, ledgerViewportBottom)

        // Biome breakdown
        guiGraphics.drawString(
            font,
            Component.translatable("miehex_revolution.keystone.preview.biomes_header"),
            infoX, cy, 0xD8B4FE, false,
        )
        cy += 10
        if (bp.biomes.isEmpty()) {
            val defaultFull = font.plainSubstrByWidth(
                Component.translatable("miehex_revolution.keystone.preview.default_biome_full").string,
                contentW - 2,
            )
            guiGraphics.drawString(font, defaultFull, infoX + 2, cy, 0x8F89A8, false)
            cy += 10
        } else {
            if (autoClimateLines.isNotEmpty()) {
                for (line in autoClimateLines) {
                    guiGraphics.drawString(font, line, infoX + 2, cy, 0x9E90C8, false)
                    cy += 10
                }
            }
            for ((entry, pct) in breakdown) {
                if (hoveredEntry == entry) {
                    guiGraphics.fill(infoX, cy - 1, infoX + contentW, cy + 9, 0x554C3C7A)
                }
                val col = BiomeSpiritClientVisuals.resolveColors(entry.spirit).surfaceRgb
                guiGraphics.fill(infoX + 1, cy + 1, infoX + 7, cy + 7, (0xFF shl 24) or col)
                val name = BiomeSpiritItem.pureBiomeName(entry.spirit).string
                val pctVal = pct.roundToInt()
                val label = "$name ($pctVal%)"
                val clipped = font.plainSubstrByWidth(label, contentW - 12)
                val rowCol = if (pct <= 0.001f) 0x8F89A8 else 0xE6E0F5
                guiGraphics.drawString(font, clipped, infoX + 10, cy, rowCol, false)
                cy += 10
            }
        }

        cy += 3
        guiGraphics.fill(infoX, cy, infoX + contentW, cy + 1, 0xFF342C52.toInt())
        cy += 5

        // Materials & Media progress
        if (!req.isEmpty) {
            val pct = (be.overallProgress(req) * 100f).toInt().coerceIn(0, 100)
            guiGraphics.drawString(
                font,
                Component.translatable("miehex_revolution.keystone.preview.materials_header", pct),
                infoX, cy, 0xFFE27A, false,
            )
            cy += 10

            // High-contrast progress bar
            guiGraphics.fill(infoX, cy, infoX + contentW, cy + 6, 0xFF6B58A8.toInt())
            guiGraphics.fill(infoX + 1, cy + 1, infoX + contentW - 1, cy + 5, 0xFF0E0B1A.toInt())
            val fillW = ((contentW - 2) * (pct / 100f)).roundToInt().coerceIn(0, (contentW - 2).coerceAtLeast(0))
            if (fillW > 0) {
                guiGraphics.fill(infoX + 1, cy + 1, infoX + 1 + fillW, cy + 5, 0xFFA478F8.toInt())
                guiGraphics.fill(infoX + 1, cy + 1, infoX + 1 + fillW, cy + 2, 0xFFDCC2FF.toInt())
            }
            cy += 9

            val haveDust = be.suppliedMedia / MediaConstants.DUST_UNIT
            val needDust = req.mediaCost / MediaConstants.DUST_UNIT
            val mediaColor = if (be.suppliedMedia >= req.mediaCost) 0x7CF59A else 0xD8A8FF
            guiGraphics.pose().pushPose()
            guiGraphics.pose().translate(infoX.toFloat(), (cy - 1).toFloat(), 0f)
            guiGraphics.pose().scale(0.625f, 0.625f, 1f)
            guiGraphics.renderItem(ItemStack(HexItems.AMETHYST_DUST), 0, 0)
            guiGraphics.pose().popPose()
            guiGraphics.drawString(
                font,
                Component.translatable("miehex_revolution.keystone.report.media", haveDust, needDust),
                infoX + 13, cy + 1, mediaColor, false,
            )
            cy += 12

            for ((blockId, needed) in req.materials) {
                val have = be.suppliedMaterials[blockId] ?: 0
                val block = BuiltInRegistries.BLOCK.getOptional(blockId).orElse(null)
                val icon = if (block != null) ItemStack(block) else ItemStack(Items.STONE)
                val name = block?.name?.string ?: blockId.path
                val done = have >= needed
                val textCol = if (done) 0x7CF59A else 0xD2CCE0

                guiGraphics.pose().pushPose()
                guiGraphics.pose().translate(infoX.toFloat(), (cy - 1).toFloat(), 0f)
                guiGraphics.pose().scale(0.625f, 0.625f, 1f)
                guiGraphics.renderItem(icon, 0, 0)
                guiGraphics.pose().popPose()

                val qty = " $have/$needed"
                val availNameW = (contentW - 14 - font.width(qty)).coerceAtLeast(24)
                val shortName = font.plainSubstrByWidth(name, availNameW)
                guiGraphics.drawString(font, shortName + qty, infoX + 13, cy + 1, textCol, false)
                cy += 11
            }
        }

        guiGraphics.disableScissor()

        // Pixel scrollbar when ledger content overflows viewport
        if (hasScrollbar) {
            ledgerScrollbarX = infoX + rightW - 3
            guiGraphics.fill(ledgerScrollbarX - 1, ledgerViewportTop, ledgerScrollbarX + 3, ledgerViewportBottom, 0xFF342C52.toInt())
            guiGraphics.fill(ledgerScrollbarX, ledgerViewportTop + 1, ledgerScrollbarX + 2, ledgerViewportBottom - 1, 0xFF141120.toInt())
            ledgerThumbH = ((viewportH.toFloat() * viewportH.toFloat()) / totalContentH.toFloat())
                .roundToInt()
                .coerceIn(14, viewportH)
            ledgerThumbY = ledgerViewportTop +
                (((viewportH - ledgerThumbH).toFloat() * ledgerScroll.toFloat()) / ledgerMaxScroll.toFloat()).roundToInt()
            val thumbCol = if (draggingScrollbar) 0xFFB896FF.toInt() else 0xFF7B65B8.toInt()
            guiGraphics.fill(ledgerScrollbarX, ledgerThumbY, ledgerScrollbarX + 2, ledgerThumbY + ledgerThumbH, thumbCol)
        }

        // Bottom footer action cue + Sanctum build projection toggle when unformed
        val footerY = panelY + panelH - 15
        if (!be.isStructureFormed && !be.isReturnGate) {
            val btnW = 66
            val btnX = infoX + rightW - btnW
            val hovered = mouseX in btnX until (btnX + btnW) && mouseY in footerY until (footerY + 12)
            val isOn = RealmSanctumStructure.isClientVisualizing()
            val gLabel = Component.translatable(
                if (isOn) "miehex_revolution.keystone.preview.guide_on_short" else "miehex_revolution.keystone.preview.guide_off_short",
            )
            guiGraphics.fill(btnX, footerY, btnX + btnW, footerY + 12, if (hovered) 0xFFFFB86B.toInt() else 0xFF9C6A44.toInt())
            guiGraphics.fill(btnX + 1, footerY + 1, btnX + btnW - 1, footerY + 11, if (hovered) 0xFF4A2E26.toInt() else 0xFF2E1E1B.toInt())
            val gw = font.width(gLabel)
            guiGraphics.drawString(font, gLabel, btnX + (btnW - gw) / 2, footerY + 2, 0xFFD288, false)

            val footerComp = when (be.phase) {
                KeystonePhase.CONFIGURING -> Component.translatable("miehex_revolution.keystone.report.configuring")
                KeystonePhase.INCUBATING -> {
                    val incPct = ((be.incubationTicks.toFloat() / req.incubationTicks.coerceAtLeast(1)) * 100f)
                        .toInt().coerceIn(0, 100)
                    Component.translatable("miehex_revolution.keystone.lens.incubating", incPct)
                }
                KeystonePhase.READY -> Component.translatable("miehex_revolution.keystone.lens.ready")
                KeystonePhase.OPENING -> Component.translatable("miehex_revolution.keystone.phase.opening")
                KeystonePhase.OPEN -> Component.translatable("miehex_revolution.keystone.preview.walk_to_enter")
            }
            val footerTrim = font.plainSubstrByWidth(footerComp.string, (rightW - btnW - 4).coerceAtLeast(20))
            guiGraphics.drawString(font, footerTrim, infoX, footerY + 2, phaseCol, false)
        } else {
            val footerComp = when (be.phase) {
                KeystonePhase.CONFIGURING -> Component.translatable("miehex_revolution.keystone.report.configuring")
                KeystonePhase.INCUBATING -> {
                    val incPct = ((be.incubationTicks.toFloat() / req.incubationTicks.coerceAtLeast(1)) * 100f)
                        .toInt().coerceIn(0, 100)
                    Component.translatable("miehex_revolution.keystone.lens.incubating", incPct)
                }
                KeystonePhase.READY -> Component.translatable("miehex_revolution.keystone.lens.ready")
                KeystonePhase.OPENING -> Component.translatable("miehex_revolution.keystone.phase.opening")
                KeystonePhase.OPEN -> Component.translatable("miehex_revolution.keystone.preview.walk_to_enter")
            }
            val footerTrim = font.plainSubstrByWidth(footerComp.string, rightW)
            guiGraphics.drawString(font, footerTrim, infoX, footerY + 2, phaseCol, false)
        }
    }

    private fun renderChannelChipTooltips(guiGraphics: GuiGraphics, bp: RealmBlueprint, mouseX: Int, mouseY: Int) {
        val chipY = panelY + 32
        if (mouseY !in chipY until (chipY + 12)) return
        for (i in NoiseChannel.entries.indices) {
            val cx = infoX + i * 14
            if (mouseX in cx until (cx + 12)) {
                val ch = NoiseChannel.entries[i]
                val statusKey = if (bp.channels.containsKey(ch)) {
                    "miehex_revolution.channel.status.bound"
                } else {
                    "miehex_revolution.channel.status.unbound"
                }
                val tip = RealmChannelGlyphs.fullTooltip(ch).copy()
                    .append(Component.literal(" · ").withStyle(ChatFormatting.DARK_GRAY))
                    .append(
                        Component.translatable(statusKey)
                            .withStyle(if (bp.channels.containsKey(ch)) ChatFormatting.GREEN else ChatFormatting.GRAY),
                    )
                guiGraphics.renderTooltip(font, tip, mouseX, mouseY)
                return
            }
        }
    }

    private fun renderReturnGateView(guiGraphics: GuiGraphics, be: RealmKeystoneBlockEntity) {
        val header = Component.translatable("miehex_revolution.keystone.return.header")
            .withStyle(ChatFormatting.AQUA, ChatFormatting.BOLD)
        guiGraphics.drawCenteredString(font, header, panelX + panelW / 2, panelY + 46, 0x62E6FF)
        val destDim = be.returnTargetDimId?.toString() ?: "minecraft:overworld"
        val destPos = be.returnTargetPos
        if (destPos != null) {
            val targetComp = Component.translatable(
                "miehex_revolution.keystone.return.target",
                destDim,
                destPos.x,
                destPos.y,
                destPos.z,
            )
            guiGraphics.drawCenteredString(font, targetComp, panelX + panelW / 2, panelY + 72, 0xDCE6F5)
        }
        val walkHint = Component.translatable("miehex_revolution.keystone.preview.walk_to_return")
        guiGraphics.drawCenteredString(font, walkHint, panelX + panelW / 2, panelY + 104, 0x90E8FF)
    }

    override fun mouseClicked(mouseX: Double, mouseY: Double, button: Int): Boolean {
        if (button == 0) {
            val ty = panelY + 19
            if (mouseY >= ty && mouseY < ty + 11) {
                val tabs = listOf(
                    PreviewLayerMode.TERRAIN_BIOME to "miehex_revolution.keystone.preview.tab.terrain",
                    PreviewLayerMode.ELEVATION to "miehex_revolution.keystone.preview.tab.elevation",
                    PreviewLayerMode.BIOME_ZONES to "miehex_revolution.keystone.preview.tab.biomes",
                )
                var tx = mapX
                for ((mode, key) in tabs) {
                    val w = font.width(Component.translatable(key)) + 8
                    if (mouseX >= tx && mouseX < tx + w) {
                        layerMode = mode
                        return true
                    }
                    tx += w + 3
                }

                val resetW = 16
                val stepW = 13
                val resetX = mapX + mapBoxSize - resetW
                val plusX = resetX - stepW - 1
                val minusX = plusX - stepW - 1
                if (mouseX >= minusX && mouseX < minusX + stepW) {
                    zoomLevel = (zoomLevel - 1).coerceAtLeast(1)
                    clampPan()
                    return true
                }
                if (mouseX >= plusX && mouseX < plusX + stepW) {
                    zoomLevel = (zoomLevel + 1).coerceAtMost(4)
                    clampPan()
                    return true
                }
                if (mouseX >= resetX && mouseX < resetX + resetW) {
                    zoomLevel = 1
                    panX = 0.0
                    panZ = 0.0
                    return true
                }
            }

            // Sanctum build guide button in footer when unformed
            val be = Minecraft.getInstance().level?.getBlockEntity(keystonePos) as? RealmKeystoneBlockEntity
            if (be != null && !be.isStructureFormed && !be.isReturnGate) {
                val rightW = panelX + panelW - 10 - infoX
                val btnW = 66
                val btnX = infoX + rightW - btnW
                val footerY = panelY + panelH - 15
                if (mouseX >= btnX && mouseX < btnX + btnW && mouseY >= footerY && mouseY < footerY + 12) {
                    val nowOn = RealmSanctumStructure.toggleClientVisualize(keystonePos)
                    if (nowOn) onClose()
                    return true
                }
            }

            if (ledgerMaxScroll > 0 &&
                mouseX >= ledgerScrollbarX - 2 && mouseX <= ledgerScrollbarX + 5 &&
                mouseY >= ledgerViewportTop && mouseY <= ledgerViewportBottom
            ) {
                draggingScrollbar = true
                if (mouseY >= ledgerThumbY && mouseY <= ledgerThumbY + ledgerThumbH) {
                    scrollbarDragOffset = (mouseY - ledgerThumbY).toInt()
                } else {
                    scrollbarDragOffset = ledgerThumbH / 2
                    updateScrollFromMouse(mouseY)
                }
                return true
            }

            if (mouseX >= mapX && mouseX < mapX + mapBoxSize && mouseY >= mapY && mouseY < mapY + mapBoxSize) {
                draggingMap = true
                lastMouseX = mouseX
                lastMouseY = mouseY
                return true
            }
        }
        return super.mouseClicked(mouseX, mouseY, button)
    }

    override fun mouseDragged(mouseX: Double, mouseY: Double, button: Int, dragX: Double, dragY: Double): Boolean {
        if (draggingScrollbar && button == 0 && ledgerMaxScroll > 0) {
            updateScrollFromMouse(mouseY)
            return true
        }
        if (draggingMap && button == 0 && zoomLevel > 1) {
            val drawSize = mapBoxSize * zoomLevel
            val span = (drawSize - mapBoxSize).toDouble().coerceAtLeast(1.0)
            panX -= ((mouseX - lastMouseX) * 2.0) / span
            panZ -= ((mouseY - lastMouseY) * 2.0) / span
            lastMouseX = mouseX
            lastMouseY = mouseY
            clampPan()
            return true
        }
        return super.mouseDragged(mouseX, mouseY, button, dragX, dragY)
    }

    override fun mouseReleased(mouseX: Double, mouseY: Double, button: Int): Boolean {
        if (button == 0) {
            draggingMap = false
            draggingScrollbar = false
        }
        return super.mouseReleased(mouseX, mouseY, button)
    }

    override fun mouseScrolled(mouseX: Double, mouseY: Double, delta: Double): Boolean {
        if (mouseX >= mapX && mouseX < mapX + mapBoxSize && mouseY >= mapY && mouseY < mapY + mapBoxSize) {
            zoomLevel = if (delta > 0) (zoomLevel + 1).coerceAtMost(4) else (zoomLevel - 1).coerceAtLeast(1)
            clampPan()
            return true
        }
        if (ledgerMaxScroll > 0 &&
            mouseX >= infoX - 2 && mouseX <= panelX + panelW - 8 &&
            mouseY >= ledgerViewportTop && mouseY <= ledgerViewportBottom
        ) {
            ledgerScroll = (ledgerScroll - (delta * 14.0).roundToInt()).coerceIn(0, ledgerMaxScroll)
            return true
        }
        return super.mouseScrolled(mouseX, mouseY, delta)
    }

    override fun keyPressed(keyCode: Int, scanCode: Int, modifiers: Int): Boolean {
        when (keyCode) {
            GLFW.GLFW_KEY_1 -> { layerMode = PreviewLayerMode.TERRAIN_BIOME; return true }
            GLFW.GLFW_KEY_2 -> { layerMode = PreviewLayerMode.ELEVATION; return true }
            GLFW.GLFW_KEY_3 -> { layerMode = PreviewLayerMode.BIOME_ZONES; return true }
        }
        if (Minecraft.getInstance().options.keyInventory.matches(keyCode, scanCode)) {
            onClose()
            return true
        }
        return super.keyPressed(keyCode, scanCode, modifiers)
    }

    private fun updateScrollFromMouse(mouseY: Double) {
        val viewportH = (ledgerViewportBottom - ledgerViewportTop).coerceAtLeast(16)
        val travel = (viewportH - ledgerThumbH).coerceAtLeast(1)
        val thumbTop = (mouseY - scrollbarDragOffset - ledgerViewportTop).coerceIn(0.0, travel.toDouble())
        ledgerScroll = ((thumbTop / travel.toDouble()) * ledgerMaxScroll).roundToInt().coerceIn(0, ledgerMaxScroll)
    }

    private fun clampPan() {
        if (zoomLevel <= 1) {
            panX = 0.0
            panZ = 0.0
        } else {
            panX = panX.coerceIn(-1.0, 1.0)
            panZ = panZ.coerceIn(-1.0, 1.0)
        }
    }

    private fun drawSlatePanel(gui: GuiGraphics, x: Int, y: Int, w: Int, h: Int) {
        gui.fill(x, y, x + w, y + h, 0xFF0E0C18.toInt())
        gui.fill(x + 1, y + 1, x + w - 1, y + h - 1, 0xFF4B3D74.toInt())
        gui.fill(x + 2, y + 2, x + w - 2, y + h - 2, 0xFF1A1728.toInt())
        // Top highlight bevel
        gui.fill(x + 1, y + 1, x + w - 1, y + 2, 0xFF7B65B8.toInt())
        gui.fill(x + 1, y + 1, x + 2, y + h - 1, 0xFF7B65B8.toInt())
    }

    private fun drawMapBezel(gui: GuiGraphics, x: Int, y: Int, w: Int, h: Int) {
        gui.fill(x, y, x + w, y + h, 0xFF221D2E.toInt())
        gui.fill(x + 1, y + 1, x + w - 1, y + h - 1, 0xFF9C8458.toInt())
        gui.fill(x + 2, y + 2, x + w - 2, y + h - 2, 0xFFCFB888.toInt())
        gui.fill(x + 3, y + 3, x + w - 3, y + h - 3, 0xFF141220.toInt())
    }
}

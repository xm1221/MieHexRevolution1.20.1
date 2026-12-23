package cn.xm1221.MieHexRevolution.client.ideawork

import at.petrak.hexcasting.api.misc.MediaConstants
import cn.xm1221.MieHexRevolution.block.astrolabe.RealmAstrolabeBlockEntity
import cn.xm1221.MieHexRevolution.block.astrolabe.RealmSanctumStructure
import cn.xm1221.MieHexRevolution.block.keystone.KeystonePhase
import cn.xm1221.MieHexRevolution.client.ideawork.NoisePreviewTextureCache.PreviewLayerMode
import cn.xm1221.MieHexRevolution.config.Miehex_revolutionServerConfig
import cn.xm1221.MieHexRevolution.ideawork.noise.FiniteChunkMath
import cn.xm1221.MieHexRevolution.ideawork.noise.NoiseChannel
import cn.xm1221.MieHexRevolution.ideawork.noise.RealmBlueprint
import cn.xm1221.MieHexRevolution.ideawork.noise.RealmSkyPreset
import cn.xm1221.MieHexRevolution.item.BiomeSpiritItem
import cn.xm1221.MieHexRevolution.menu.RealmAstrolabeMenu
import cn.xm1221.MieHexRevolution.networking.msg.MsgAstrolabeActionC2S
import cn.xm1221.MieHexRevolution.networking.msg.MsgAstrolabeActionC2S.Action
import com.mojang.blaze3d.systems.RenderSystem
import net.minecraft.ChatFormatting
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.network.chat.Component
import net.minecraft.world.entity.player.Inventory
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import kotlin.math.floor
import kotlin.math.roundToInt

/**
 * Interactive Hex-slate & cartography container GUI for [RealmAstrolabeBlockEntity].
 * Follows `minecraft-gui-art-direction` (integer pixel geometry, recessed 18×18 slots,
 * parchment-bronze map bezel, clear disabled/hover states, server-authoritative mutations).
 */
class RealmAstrolabeScreen(
    menu: RealmAstrolabeMenu,
    playerInventory: Inventory,
    title: Component,
) : AbstractContainerScreen<RealmAstrolabeMenu>(menu, playerInventory, title) {

    private var layerMode: PreviewLayerMode = PreviewLayerMode.TERRAIN_BIOME
    private var zoomLevel: Int = 1
    private var panX: Double = 0.0
    private var panZ: Double = 0.0
    private var draggingMap: Boolean = false
    private var lastMouseX: Double = 0.0
    private var lastMouseY: Double = 0.0

    init {
        imageWidth = 336
        imageHeight = 226
    }

    override fun renderLabels(guiGraphics: GuiGraphics, mouseX: Int, mouseY: Int) {
        // Rendered inside renderBg / render for crisp alignment with custom Hex-slate panels.
    }

    override fun render(guiGraphics: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
        renderBackground(guiGraphics)
        super.render(guiGraphics, mouseX, mouseY, partialTick)
        renderCustomTooltips(guiGraphics, mouseX, mouseY)
        renderTooltip(guiGraphics, mouseX, mouseY)
    }

    override fun renderBg(guiGraphics: GuiGraphics, partialTick: Float, mouseX: Int, mouseY: Int) {
        val x0 = leftPos
        val y0 = topPos
        val be = menu.blockEntity

        drawSlatePanel(guiGraphics, x0, y0, imageWidth, imageHeight)
        // Divider separating cartography column (left) from slot/inventory column (right)
        guiGraphics.fill(x0 + 139, y0 + 18, x0 + 140, y0 + imageHeight - 6, 0xFF342C52.toInt())

        // Header title
        guiGraphics.drawString(font, title, x0 + 10, y0 + 7, 0xF2E8FF, false)

        if (be == null) return
        val bp = be.blueprint
        val req = be.currentRequirement()
        val targetR = be.targetRadius.coerceIn(0, 8)
        val builtR = be.builtRadius

        // Phase & structure status badge top-right
        val phaseComp = if (!be.isStructureFormed) {
            Component.translatable(
                "miehex_revolution.astrolabe.badge.unformed",
                be.matchedStructureCount,
                RealmSanctumStructure.STRUCTURAL_TOTAL,
            )
        } else {
            Component.translatable("miehex_revolution.keystone.phase.${be.phase.name.lowercase()}")
        }
        val phaseCol = when {
            !be.isStructureFormed -> 0xFF8C6B
            be.phase == KeystonePhase.CONFIGURING -> 0xD8A8FF
            be.phase == KeystonePhase.INCUBATING -> 0xFFE27A
            be.phase == KeystonePhase.READY -> 0x7CF59A
            else -> 0x62E6FF
        }
        val badgeW = font.width(phaseComp) + 8
        val badgeX = x0 + imageWidth - 10 - badgeW
        guiGraphics.fill(badgeX, y0 + 5, badgeX + badgeW, y0 + 17, 0xFF28223D.toInt())
        guiGraphics.fill(badgeX, y0 + 5, badgeX + 2, y0 + 17, (0xFF shl 24) or phaseCol)
        guiGraphics.drawString(font, phaseComp, badgeX + 5, y0 + 7, phaseCol, false)

        // === Left Column: Map Tabs + Live 120x120 Map Preview + Parameter Controls ===
        drawMapTabs(guiGraphics, x0, y0, mouseX, mouseY)

        val mapX = x0 + MAP_REL_X
        val mapY = y0 + MAP_REL_Y
        drawMapBezel(guiGraphics, mapX - 3, mapY - 3, MAP_SIZE + 6, MAP_SIZE + 6)

        val mapTex = NoisePreviewTextureCache.getOrCreateKeystoneMap(
            bp = bp,
            builtRadius = builtR,
            targetRadius = targetR,
            layerMode = layerMode,
            mapSize = NoisePreviewTextureCache.KEYSTONE_MAP_SIZE,
        )

        clampPan()
        guiGraphics.enableScissor(mapX, mapY, mapX + MAP_SIZE, mapY + MAP_SIZE)
        RenderSystem.enableBlend()
        RenderSystem.setShaderColor(1f, 1f, 1f, 1f)
        val drawSize = MAP_SIZE * zoomLevel
        val offsetX = (MAP_SIZE - drawSize) * 0.5 - panX * (drawSize - MAP_SIZE) * 0.5
        val offsetY = (MAP_SIZE - drawSize) * 0.5 - panZ * (drawSize - MAP_SIZE) * 0.5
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

        // Zoom badge inside map top-right
        val zoomLabel = "${zoomLevel}x"
        val zw = font.width(zoomLabel) + 6
        guiGraphics.fill(mapX + MAP_SIZE - zw - 2, mapY + 2, mapX + MAP_SIZE - 2, mapY + 13, 0xCC161322.toInt())
        guiGraphics.drawString(font, zoomLabel, mapX + MAP_SIZE - zw + 1, mapY + 4, 0xE6D8FF, false)

        // Parameter rows under map
        drawParameterControls(guiGraphics, x0, y0, be, bp, req, mouseX, mouseY)

        // === Right Column: Slots, Material Ledger & Player Inventory ===
        guiGraphics.drawString(
            font,
            Component.translatable("miehex_revolution.astrolabe.ui.noise_slots"),
            x0 + 148, y0 + 20, 0xD8B4FE, false,
        )
        guiGraphics.drawString(
            font,
            Component.translatable("miehex_revolution.astrolabe.ui.sky_slot"),
            x0 + 267, y0 + 20, 0x9AD8FF, false,
        )
        guiGraphics.drawString(
            font,
            Component.translatable("miehex_revolution.astrolabe.ui.feed_slot"),
            x0 + 303, y0 + 20, 0xFFE27A, false,
        )

        val channelCodes = arrayOf("H", "T", "M", "C", "E", "W")
        for (i in 0 until 6) {
            val sx = x0 + 149 + i * 18
            val sy = y0 + 30
            val occupied = !menu.getSlot(i).item.isEmpty
            drawSlotFrame(guiGraphics, sx, sy, locked = be.isCreated)
            if (!occupied) {
                val cw = font.width(channelCodes[i])
                guiGraphics.drawString(font, channelCodes[i], sx + (16 - cw) / 2, sy + 4, 0x7A6D9E, false)
            }
        }

        // Slot 6: Sky Dye / Pigment
        drawSlotFrame(guiGraphics, x0 + 269, y0 + 30, locked = be.isCreated)
        if (menu.getSlot(RealmAstrolabeBlockEntity.SLOT_SKY_COLOR).item.isEmpty) {
            guiGraphics.fill(x0 + 274, y0 + 35, x0 + 280, y0 + 41, 0xFF4F6FA8.toInt())
            guiGraphics.fill(x0 + 275, y0 + 36, x0 + 279, y0 + 40, 0xFF78B7FF.toInt())
        }

        // Slot 13: Feeder slot
        drawSlotFrame(guiGraphics, x0 + 305, y0 + 30, highlight = !req.isEmpty && be.phase == KeystonePhase.CONFIGURING)
        if (menu.getSlot(13).item.isEmpty) {
            val arrow = "+"
            val aw = font.width(arrow)
            guiGraphics.drawString(font, arrow, x0 + 305 + (16 - aw) / 2, y0 + 34, 0xB89850, false)
        }

        guiGraphics.drawString(
            font,
            Component.translatable("miehex_revolution.astrolabe.ui.biome_slots"),
            x0 + 148, y0 + 50, 0x9CE8A6, false,
        )
        for (i in 0 until 6) {
            val sx = x0 + 149 + i * 18
            val sy = y0 + 60
            drawSlotFrame(guiGraphics, sx, sy, locked = be.isCreated)
        }

        // Compact Media Dust readout box next to Biome slots
        drawMediaStatusBox(guiGraphics, x0 + 268, y0 + 59, 54, 18, be, req)

        // Material progress ledger box
        drawMaterialLedger(guiGraphics, x0 + 148, y0 + 83, 174, 49, be, req)

        // Player inventory + hotbar slot frames
        for (row in 0 until 3) {
            for (col in 0 until 9) {
                drawSlotFrame(guiGraphics, x0 + 157 + col * 18, y0 + 140 + row * 18)
            }
        }
        for (col in 0 until 9) {
            drawSlotFrame(guiGraphics, x0 + 157 + col * 18, y0 + 198)
        }
    }

    private fun drawMapTabs(guiGraphics: GuiGraphics, x0: Int, y0: Int, mouseX: Int, mouseY: Int) {
        val tabs = listOf(
            PreviewLayerMode.TERRAIN_BIOME to "miehex_revolution.keystone.preview.tab.terrain",
            PreviewLayerMode.ELEVATION to "miehex_revolution.keystone.preview.tab.elevation",
            PreviewLayerMode.BIOME_ZONES to "miehex_revolution.keystone.preview.tab.biomes",
        )
        var tx = x0 + 9
        val ty = y0 + 19
        for ((mode, key) in tabs) {
            val label = Component.translatable(key)
            val w = font.width(label) + 7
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
            tx += w + 2
        }

        val resetX = x0 + MAP_REL_X + MAP_SIZE + 2 - 11
        val plusX = resetX - 12
        val minusX = plusX - 12
        drawSmallBtn(guiGraphics, minusX, ty, 11, "-", mouseX, mouseY)
        drawSmallBtn(guiGraphics, plusX, ty, 11, "+", mouseX, mouseY)
        drawSmallBtn(guiGraphics, resetX, ty, 11, "R", mouseX, mouseY)
    }

    private fun drawParameterControls(
        guiGraphics: GuiGraphics,
        x0: Int,
        y0: Int,
        be: RealmAstrolabeBlockEntity,
        bp: RealmBlueprint,
        req: cn.xm1221.MieHexRevolution.ideawork.keystone.RealmKeystoneCost.KeystoneRequirement,
        mouseX: Int,
        mouseY: Int,
    ) {
        val maxR = Miehex_revolutionServerConfig.config.maxKeystoneChunkRadius.coerceIn(0, 8)
        val minR = if (be.isCreated) be.builtRadius.coerceAtLeast(0) else 0
        val side = 2 * be.targetRadius + 1
        val chunks = FiniteChunkMath.chunksForRadius(be.targetRadius)

        // Row 1 (y0 + 160): Radius [- ] [ N chunks (SxS) ] [ +]
        val rY = y0 + 160
        drawActionBtn(guiGraphics, x0 + 10, rY, 12, 12, "-", mouseX, mouseY, enabled = be.targetRadius > minR)
        val rText = Component.translatable("miehex_revolution.astrolabe.ui.radius_val", chunks, side)
        val rTw = font.width(rText)
        guiGraphics.fill(x0 + 23, rY, x0 + 119, rY + 12, 0xFF141120.toInt())
        guiGraphics.drawString(font, rText, x0 + 23 + (96 - rTw) / 2, rY + 2, 0x9AD8FF, false)
        drawActionBtn(guiGraphics, x0 + 120, rY, 12, 12, "+", mouseX, mouseY, enabled = be.targetRadius < maxR)

        // Row 2 (y0 + 175): Sea Level [--] [-] [ Y=63 / 无海 ] [+] [++] [干]
        val sY = y0 + 175
        val seaUnlocked = !be.isCreated
        drawActionBtn(guiGraphics, x0 + 10, sY, 14, 12, "-8", mouseX, mouseY, enabled = seaUnlocked && bp.seaLevel > -64)
        drawActionBtn(guiGraphics, x0 + 25, sY, 11, 12, "-", mouseX, mouseY, enabled = seaUnlocked && bp.seaLevel > -64)
        val seaLabel = if (bp.seaLevel <= -64) {
            Component.translatable("miehex_revolution.keystone.preview.sea_dry")
        } else {
            Component.translatable("miehex_revolution.keystone.preview.sea_level", bp.seaLevel)
        }
        val sTw = font.width(seaLabel)
        guiGraphics.fill(x0 + 37, sY, x0 + 91, sY + 12, 0xFF141120.toInt())
        guiGraphics.drawString(font, seaLabel, x0 + 37 + (54 - sTw) / 2, sY + 2, if (seaUnlocked) 0xA8E0FF else 0x7A7492, false)
        drawActionBtn(guiGraphics, x0 + 92, sY, 11, 12, "+", mouseX, mouseY, enabled = seaUnlocked && bp.seaLevel < 319)
        drawActionBtn(guiGraphics, x0 + 104, sY, 14, 12, "+8", mouseX, mouseY, enabled = seaUnlocked && bp.seaLevel < 319)
        drawActionBtn(
            guiGraphics,
            x0 + 119,
            sY,
            13,
            12,
            Component.translatable("miehex_revolution.astrolabe.ui.dry_short").string,
            mouseX,
            mouseY,
            enabled = seaUnlocked,
            active = bp.seaLevel <= -64,
        )

        // Row 3 (y0 + 190): Sky Preset [<] [Sky] [>] + Custom Sky Color Swatch
        val kY = y0 + 190
        val skyUnlocked = !be.isCreated
        drawActionBtn(guiGraphics, x0 + 10, kY, 12, 12, "<", mouseX, mouseY, enabled = skyUnlocked)
        val skyKey = bp.skyPreset?.key ?: if (bp.isVoid) "twilight" else "day"
        val skyComp = Component.translatable("miehex_revolution.keystone.sky.$skyKey")
        val clippedSky = font.plainSubstrByWidth(skyComp.string, 80)
        val kTw = font.width(clippedSky)
        guiGraphics.fill(x0 + 23, kY, x0 + 105, kY + 12, 0xFF141120.toInt())
        guiGraphics.drawString(font, clippedSky, x0 + 23 + (82 - kTw) / 2, kY + 2, if (skyUnlocked) 0xE6D8FF else 0x7A7492, false)
        drawActionBtn(guiGraphics, x0 + 106, kY, 12, 12, ">", mouseX, mouseY, enabled = skyUnlocked)

        val swatchCol = bp.customSkyRgb ?: be.primaryAccentRgb()
        guiGraphics.fill(x0 + 120, kY, x0 + 132, kY + 12, 0xFF3D345C.toInt())
        guiGraphics.fill(x0 + 121, kY + 1, x0 + 131, kY + 11, (0xFF shl 24) or (swatchCol and 0xFFFFFF))

        // Row 4 (y0 + 205): Primary Action / Status Button (122 x 15)
        val bX = x0 + 10
        val bY = y0 + 205
        val bW = 122
        val bH = 15
        val hovered = mouseX in bX until (bX + bW) && mouseY in bY until (bY + bH)
        when {
            !be.isStructureFormed -> {
                val guideLabel = Component.translatable(
                    if (RealmSanctumStructure.isClientVisualizing()) "miehex_revolution.astrolabe.ui.btn_guide_on" else "miehex_revolution.astrolabe.ui.btn_guide_off",
                    be.matchedStructureCount,
                    RealmSanctumStructure.STRUCTURAL_TOTAL,
                )
                val border = if (hovered) 0xFFFFB86B.toInt() else 0xFF9C6A44.toInt()
                val bg = if (hovered) 0xFF4A2E26.toInt() else 0xFF2E1E1B.toInt()
                guiGraphics.fill(bX, bY, bX + bW, bY + bH, border)
                guiGraphics.fill(bX + 1, bY + 1, bX + bW - 1, bY + bH - 1, bg)
                val tw = font.width(guideLabel)
                guiGraphics.drawString(font, guideLabel, bX + (bW - tw) / 2, bY + 4, 0xFFD288, false)
            }
            be.phase == KeystonePhase.READY -> {
                val key = if (be.isCreated) "miehex_revolution.astrolabe.ui.btn_expand" else "miehex_revolution.astrolabe.ui.btn_genesis"
                val label = Component.translatable(key)
                val border = if (hovered) 0xFFFFEB99.toInt() else 0xFFD9A640.toInt()
                val bg = if (hovered) 0xFF4A3D7A.toInt() else 0xFF332A58.toInt()
                guiGraphics.fill(bX, bY, bX + bW, bY + bH, border)
                guiGraphics.fill(bX + 1, bY + 1, bX + bW - 1, bY + bH - 1, bg)
                val tw = font.width(label)
                guiGraphics.drawString(font, label, bX + (bW - tw) / 2, bY + 4, 0xFFF29A, false)
            }
            be.phase == KeystonePhase.INCUBATING -> {
                val pct = ((be.incubationTicks.toFloat() / req.incubationTicks.coerceAtLeast(1)) * 100f)
                    .toInt().coerceIn(0, 100)
                val label = Component.translatable("miehex_revolution.keystone.lens.incubating", pct)
                guiGraphics.fill(bX, bY, bX + bW, bY + bH, 0xFF6B5A34.toInt())
                guiGraphics.fill(bX + 1, bY + 1, bX + bW - 1, bY + bH - 1, 0xFF191524.toInt())
                val fillW = ((bW - 2) * (pct / 100f)).roundToInt().coerceIn(0, bW - 2)
                if (fillW > 0) {
                    guiGraphics.fill(bX + 1, bY + 1, bX + 1 + fillW, bY + bH - 1, 0xFF755A22.toInt())
                }
                val tw = font.width(label)
                guiGraphics.drawString(font, label, bX + (bW - tw) / 2, bY + 4, 0xFFE680, false)
            }
            be.phase == KeystonePhase.OPEN -> {
                val label = Component.translatable("miehex_revolution.astrolabe.ui.btn_open")
                guiGraphics.fill(bX, bY, bX + bW, bY + bH, 0xFF3E7A96.toInt())
                guiGraphics.fill(bX + 1, bY + 1, bX + bW - 1, bY + bH - 1, 0xFF162838.toInt())
                val tw = font.width(label)
                guiGraphics.drawString(font, label, bX + (bW - tw) / 2, bY + 4, 0x72E8FF, false)
            }
            else -> {
                val pct = (be.overallProgress(req) * 100f).toInt().coerceIn(0, 100)
                val label = Component.translatable("miehex_revolution.astrolabe.ui.btn_supplying", pct)
                guiGraphics.fill(bX, bY, bX + bW, bY + bH, 0xFF3D345C.toInt())
                guiGraphics.fill(bX + 1, bY + 1, bX + bW - 1, bY + bH - 1, 0xFF191526.toInt())
                val tw = font.width(label)
                guiGraphics.drawString(font, label, bX + (bW - tw) / 2, bY + 4, 0xB8B0CC, false)
            }
        }
    }

    private fun drawMediaStatusBox(
        guiGraphics: GuiGraphics,
        x: Int,
        y: Int,
        w: Int,
        h: Int,
        be: RealmAstrolabeBlockEntity,
        req: cn.xm1221.MieHexRevolution.ideawork.keystone.RealmKeystoneCost.KeystoneRequirement,
    ) {
        guiGraphics.fill(x, y, x + w, y + h, 0xFF342C52.toInt())
        guiGraphics.fill(x + 1, y + 1, x + w - 1, y + h - 1, 0xFF141120.toInt())
        if (req.isEmpty) {
            val doneComp = Component.translatable("miehex_revolution.keystone.lens.open")
            val tw = font.width(doneComp)
            guiGraphics.drawString(font, doneComp, x + (w - tw) / 2, y + 5, 0x62E6FF, false)
            return
        }
        val haveDust = be.suppliedMedia / MediaConstants.DUST_UNIT
        val needDust = req.mediaCost / MediaConstants.DUST_UNIT
        val mediaDone = be.suppliedMedia >= req.mediaCost
        val text = "$haveDust/$needDust"
        val clipped = font.plainSubstrByWidth(text, w - 6)
        val tw = font.width(clipped)
        guiGraphics.drawString(font, clipped, x + (w - tw) / 2, y + 5, if (mediaDone) 0x7CF59A else 0xD8A8FF, false)
    }

    private fun drawMaterialLedger(
        guiGraphics: GuiGraphics,
        x: Int,
        y: Int,
        w: Int,
        h: Int,
        be: RealmAstrolabeBlockEntity,
        req: cn.xm1221.MieHexRevolution.ideawork.keystone.RealmKeystoneCost.KeystoneRequirement,
    ) {
        guiGraphics.fill(x, y, x + w, y + h, 0xFF342C52.toInt())
        guiGraphics.fill(x + 1, y + 1, x + w - 1, y + h - 1, 0xFF141120.toInt())

        if (req.isEmpty) {
            val msg = Component.translatable("miehex_revolution.keystone.preview.walk_to_enter")
            val clipped = font.plainSubstrByWidth(msg.string, w - 10)
            guiGraphics.drawString(font, clipped, x + 5, y + 20, 0x72E8FF, false)
            return
        }

        // Overall progress bar at top of ledger box
        val pct = (be.overallProgress(req) * 100f).toInt().coerceIn(0, 100)
        guiGraphics.fill(x + 4, y + 4, x + w - 4, y + 8, 0xFF0E0C18.toInt())
        val fillW = ((w - 10) * (pct / 100f)).roundToInt().coerceIn(0, w - 10)
        if (fillW > 0) {
            guiGraphics.fill(x + 5, y + 5, x + 5 + fillW, y + 7, 0xFF9C78E8.toInt())
        }

        val entries = req.materials.entries.toList()
        val maxShow = entries.size.coerceAtMost(8)
        for (i in 0 until maxShow) {
            val (blockId, needed) = entries[i]
            val col = i % 4
            val row = i / 4
            val cx = x + 5 + col * 42
            val cy = y + 11 + row * 18
            val have = be.suppliedMaterials[blockId] ?: 0
            val block = BuiltInRegistries.BLOCK.getOptional(blockId).orElse(null)
            val icon = if (block != null) ItemStack(block) else ItemStack(Items.STONE)
            val done = have >= needed

            guiGraphics.pose().pushPose()
            guiGraphics.pose().translate(cx.toFloat(), cy.toFloat(), 0f)
            guiGraphics.pose().scale(0.75f, 0.75f, 1f)
            guiGraphics.renderItem(icon, 0, 0)
            guiGraphics.pose().popPose()

            val qty = "$have/$needed"
            val clippedQty = font.plainSubstrByWidth(qty, 27)
            guiGraphics.drawString(font, clippedQty, cx + 13, cy + 3, if (done) 0x7CF59A else 0xD2CCE0, false)
        }
    }

    private fun renderCustomTooltips(guiGraphics: GuiGraphics, mouseX: Int, mouseY: Int) {
        val be = menu.blockEntity ?: return
        val x0 = leftPos
        val y0 = topPos
        val bp = be.blueprint
        val req = be.currentRequirement()

        // 1. Live Map Coordinate / Biome Hover Tooltip
        val mapX = x0 + MAP_REL_X
        val mapY = y0 + MAP_REL_Y
        if (mouseX in mapX until (mapX + MAP_SIZE) && mouseY in mapY until (mapY + MAP_SIZE)) {
            clampPan()
            val drawSize = MAP_SIZE * zoomLevel
            val offsetX = (MAP_SIZE - drawSize) * 0.5 - panX * (drawSize - MAP_SIZE) * 0.5
            val offsetY = (MAP_SIZE - drawSize) * 0.5 - panZ * (drawSize - MAP_SIZE) * 0.5
            val u = ((mouseX - (mapX + offsetX)) / drawSize.toDouble()).coerceIn(0.0, 0.9999)
            val v = ((mouseY - (mapY + offsetY)) / drawSize.toDouble()).coerceIn(0.0, 0.9999)
            val r = be.targetRadius.coerceIn(0, 8)
            val minBlock = -r * 16.0
            val totalBlocks = (2 * r + 1) * 16.0
            val wx = floor(minBlock + u * totalBlocks).toInt()
            val wz = floor(minBlock + v * totalBlocks).toInt()
            val hoveredBiomeIdx = if (bp.biomes.isNotEmpty()) {
                bp.sampleBiomeIndexAt(wx.toDouble(), wz.toDouble()).takeIf { it in bp.biomes.indices } ?: 0
            } else {
                -1
            }
            val tip = if (bp.isVoid || bp.heightMap == null) {
                if (hoveredBiomeIdx in bp.biomes.indices) {
                    val bName = BiomeSpiritItem.createStackFromSpec(bp.biomes[hoveredBiomeIdx].spirit).hoverName.string
                    Component.translatable("miehex_revolution.keystone.preview.hover_void_biome", wx, wz, bName)
                } else {
                    Component.translatable("miehex_revolution.keystone.preview.hover_void", wx, wz)
                }
            } else {
                val y = bp.heightMap!!.sampleForChannel(wx.toDouble(), wz.toDouble(), NoiseChannel.HEIGHT).roundToInt()
                val bName = if (hoveredBiomeIdx in bp.biomes.indices) {
                    BiomeSpiritItem.createStackFromSpec(bp.biomes[hoveredBiomeIdx].spirit).hoverName.string
                } else {
                    Component.translatable("miehex_revolution.keystone.preview.default_biome").string
                }
                Component.translatable("miehex_revolution.keystone.preview.hover", wx, wz, y, bName)
            }
            guiGraphics.renderTooltip(font, tip, mouseX, mouseY)
            return
        }

        // 2. Empty Slot Hint Tooltips
        val hoveredSlot = hoveredSlot
        if (hoveredSlot != null && !hoveredSlot.hasItem() && hoveredSlot.index < RealmAstrolabeBlockEntity.SLOT_COUNT) {
            val idx = hoveredSlot.index
            val tip: Component? = when (idx) {
                in 0..5 -> {
                    val ch = NoiseChannel.fromSlot(idx)
                    ch?.let {
                        Component.translatable("miehex_revolution.astrolabe.tip.noise_${it.key}")
                    }
                }
                RealmAstrolabeBlockEntity.SLOT_SKY_COLOR ->
                    Component.translatable("miehex_revolution.astrolabe.tip.sky_color")
                in RealmAstrolabeBlockEntity.SLOT_BIOME_START..RealmAstrolabeBlockEntity.SLOT_BIOME_END ->
                    Component.translatable("miehex_revolution.astrolabe.tip.biome_spirit")
                RealmAstrolabeBlockEntity.SLOT_FEEDER ->
                    Component.translatable("miehex_revolution.astrolabe.tip.feeder")
                else -> null
            }
            if (tip != null) {
                guiGraphics.renderTooltip(font, tip, mouseX, mouseY)
                return
            }
        }

        // 3. Material Ledger Entry Tooltip
        val entries = req.materials.entries.toList()
        val maxShow = entries.size.coerceAtMost(8)
        for (i in 0 until maxShow) {
            val col = i % 4
            val row = i / 4
            val cx = x0 + 148 + 5 + col * 42
            val cy = y0 + 83 + 11 + row * 18
            if (mouseX in cx until (cx + 40) && mouseY in cy until (cy + 16)) {
                val (blockId, needed) = entries[i]
                val have = be.suppliedMaterials[blockId] ?: 0
                val block = BuiltInRegistries.BLOCK.getOptional(blockId).orElse(null)
                val name = block?.name ?: Component.literal(blockId.path)
                val line = name.copy().append(Component.literal(" ($have / $needed)")
                    .withStyle(if (have >= needed) ChatFormatting.GREEN else ChatFormatting.YELLOW))
                guiGraphics.renderTooltip(font, line, mouseX, mouseY)
                return
            }
        }

        // 4. Media Dust Box Tooltip
        if (!req.isEmpty && mouseX in (x0 + 268) until (x0 + 322) && mouseY in (y0 + 59) until (y0 + 77)) {
            val haveDust = be.suppliedMedia / MediaConstants.DUST_UNIT
            val needDust = req.mediaCost / MediaConstants.DUST_UNIT
            guiGraphics.renderTooltip(
                font,
                Component.translatable("miehex_revolution.keystone.report.media", haveDust, needDust),
                mouseX,
                mouseY,
            )
            return
        }

        // 5. Sky Swatch Tooltip
        if (mouseX in (x0 + 120) until (x0 + 132) && mouseY in (y0 + 190) until (y0 + 202)) {
            val col = bp.customSkyRgb
            val line = if (col != null) {
                Component.translatable("miehex_revolution.astrolabe.tip.sky_rgb", String.format("#%06X", col))
            } else {
                Component.translatable("miehex_revolution.astrolabe.tip.sky_auto")
            }
            guiGraphics.renderTooltip(font, line, mouseX, mouseY)
        }
    }

    override fun mouseClicked(mouseX: Double, mouseY: Double, button: Int): Boolean {
        if (button == 0) {
            val be = menu.blockEntity
            val x0 = leftPos
            val y0 = topPos
            val mx = mouseX.toInt()
            val my = mouseY.toInt()

            // Map tabs & zoom buttons
            val ty = y0 + 19
            if (my in ty until (ty + 11)) {
                val tabs = listOf(
                    PreviewLayerMode.TERRAIN_BIOME to "miehex_revolution.keystone.preview.tab.terrain",
                    PreviewLayerMode.ELEVATION to "miehex_revolution.keystone.preview.tab.elevation",
                    PreviewLayerMode.BIOME_ZONES to "miehex_revolution.keystone.preview.tab.biomes",
                )
                var tx = x0 + 9
                for ((mode, key) in tabs) {
                    val w = font.width(Component.translatable(key)) + 7
                    if (mx in tx until (tx + w)) {
                        layerMode = mode
                        return true
                    }
                    tx += w + 2
                }
                val resetX = x0 + MAP_REL_X + MAP_SIZE + 2 - 11
                val plusX = resetX - 12
                val minusX = plusX - 12
                if (mx in minusX until (minusX + 11)) {
                    zoomLevel = (zoomLevel - 1).coerceAtLeast(1); clampPan(); return true
                }
                if (mx in plusX until (plusX + 11)) {
                    zoomLevel = (zoomLevel + 1).coerceAtMost(4); clampPan(); return true
                }
                if (mx in resetX until (resetX + 11)) {
                    zoomLevel = 1; panX = 0.0; panZ = 0.0; return true
                }
            }

            // Map drag start
            val mapX = x0 + MAP_REL_X
            val mapY = y0 + MAP_REL_Y
            if (mx in mapX until (mapX + MAP_SIZE) && my in mapY until (mapY + MAP_SIZE)) {
                draggingMap = true
                lastMouseX = mouseX
                lastMouseY = mouseY
                return true
            }

            if (be != null) {
                val bp = be.blueprint
                val maxR = Miehex_revolutionServerConfig.config.maxKeystoneChunkRadius.coerceIn(0, 8)
                val minR = if (be.isCreated) be.builtRadius.coerceAtLeast(0) else 0

                // Row 1: Radius
                val rY = y0 + 160
                if (my in rY until (rY + 12)) {
                    if (mx in (x0 + 10) until (x0 + 22) && be.targetRadius > minR) {
                        MsgAstrolabeActionC2S(be.blockPos, Action.SET_RADIUS, be.targetRadius - 1).sendToServer()
                        return true
                    }
                    if (mx in (x0 + 120) until (x0 + 132) && be.targetRadius < maxR) {
                        MsgAstrolabeActionC2S(be.blockPos, Action.SET_RADIUS, be.targetRadius + 1).sendToServer()
                        return true
                    }
                }

                // Row 2: Sea Level
                val sY = y0 + 175
                if (!be.isCreated && my in sY until (sY + 12)) {
                    when {
                        mx in (x0 + 10) until (x0 + 24) && bp.seaLevel > -64 -> {
                            MsgAstrolabeActionC2S(be.blockPos, Action.SET_SEA_LEVEL, (bp.seaLevel - 8).coerceAtLeast(-64)).sendToServer()
                            return true
                        }
                        mx in (x0 + 25) until (x0 + 36) && bp.seaLevel > -64 -> {
                            MsgAstrolabeActionC2S(be.blockPos, Action.SET_SEA_LEVEL, (bp.seaLevel - 1).coerceAtLeast(-64)).sendToServer()
                            return true
                        }
                        mx in (x0 + 92) until (x0 + 103) && bp.seaLevel < 319 -> {
                            MsgAstrolabeActionC2S(be.blockPos, Action.SET_SEA_LEVEL, (bp.seaLevel + 1).coerceAtMost(319)).sendToServer()
                            return true
                        }
                        mx in (x0 + 104) until (x0 + 118) && bp.seaLevel < 319 -> {
                            MsgAstrolabeActionC2S(be.blockPos, Action.SET_SEA_LEVEL, (bp.seaLevel + 8).coerceAtMost(319)).sendToServer()
                            return true
                        }
                        mx in (x0 + 119) until (x0 + 132) -> {
                            val nextSea = if (bp.seaLevel <= -64) RealmBlueprint.DEFAULT_SEA_LEVEL else -64
                            MsgAstrolabeActionC2S(be.blockPos, Action.SET_SEA_LEVEL, nextSea).sendToServer()
                            return true
                        }
                    }
                }

                // Row 3: Sky Preset
                val kY = y0 + 190
                if (!be.isCreated && my in kY until (kY + 12)) {
                    val curIdx = bp.skyPreset?.index ?: if (bp.isVoid) 1 else 0
                    val count = RealmSkyPreset.entries.size
                    if (mx in (x0 + 10) until (x0 + 22)) {
                        val prev = (curIdx - 1 + count) % count
                        MsgAstrolabeActionC2S(be.blockPos, Action.SET_SKY_PRESET, prev).sendToServer()
                        return true
                    }
                    if (mx in (x0 + 106) until (x0 + 118)) {
                        val next = (curIdx + 1) % count
                        MsgAstrolabeActionC2S(be.blockPos, Action.SET_SKY_PRESET, next).sendToServer()
                        return true
                    }
                }

                // Row 4: Action Button
                val bX = x0 + 10
                val bY = y0 + 205
                if (mx in bX until (bX + 122) && my in bY until (bY + 15)) {
                    if (!be.isStructureFormed) {
                        val nowOn = RealmSanctumStructure.toggleClientVisualize(be.blockPos)
                        if (nowOn) {
                            onClose()
                        }
                        return true
                    }
                    if (be.phase == KeystonePhase.READY) {
                        MsgAstrolabeActionC2S(be.blockPos, Action.TRIGGER_GENESIS, 0).sendToServer()
                        return true
                    }
                }
            }
        }
        return super.mouseClicked(mouseX, mouseY, button)
    }

    override fun mouseDragged(mouseX: Double, mouseY: Double, button: Int, dragX: Double, dragY: Double): Boolean {
        if (draggingMap && button == 0 && zoomLevel > 1) {
            val drawSize = MAP_SIZE * zoomLevel
            val span = (drawSize - MAP_SIZE).toDouble().coerceAtLeast(1.0)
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
        }
        return super.mouseReleased(mouseX, mouseY, button)
    }

    override fun mouseScrolled(mouseX: Double, mouseY: Double, delta: Double): Boolean {
        val mapX = leftPos + MAP_REL_X
        val mapY = topPos + MAP_REL_Y
        if (mouseX >= mapX && mouseX < mapX + MAP_SIZE && mouseY >= mapY && mouseY < mapY + MAP_SIZE) {
            zoomLevel = if (delta > 0) (zoomLevel + 1).coerceAtMost(4) else (zoomLevel - 1).coerceAtLeast(1)
            clampPan()
            return true
        }
        return super.mouseScrolled(mouseX, mouseY, delta)
    }

    override fun keyPressed(keyCode: Int, scanCode: Int, modifiers: Int): Boolean {
        if (Minecraft.getInstance().options.keyInventory.matches(keyCode, scanCode)) {
            onClose()
            return true
        }
        return super.keyPressed(keyCode, scanCode, modifiers)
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

    private fun drawSlatePanel(guiGraphics: GuiGraphics, x: Int, y: Int, w: Int, h: Int) {
        guiGraphics.fill(x, y, x + w, y + h, 0xFF0E0C18.toInt())
        guiGraphics.fill(x + 1, y + 1, x + w - 1, y + h - 1, 0xFF4B3D74.toInt())
        guiGraphics.fill(x + 2, y + 2, x + w - 2, y + h - 2, 0xFF1A1728.toInt())
        guiGraphics.fill(x + 1, y + 1, x + w - 1, y + 2, 0xFF7B65B8.toInt())
        guiGraphics.fill(x + 1, y + 1, x + 2, y + h - 1, 0xFF7B65B8.toInt())
    }

    private fun drawMapBezel(guiGraphics: GuiGraphics, x: Int, y: Int, w: Int, h: Int) {
        guiGraphics.fill(x, y, x + w, y + h, 0xFF221D2E.toInt())
        guiGraphics.fill(x + 1, y + 1, x + w - 1, y + h - 1, 0xFF9C8458.toInt())
        guiGraphics.fill(x + 2, y + 2, x + w - 2, y + h - 2, 0xFFCFB888.toInt())
        guiGraphics.fill(x + 3, y + 3, x + w - 3, y + h - 3, 0xFF141220.toInt())
    }

    private fun drawSlotFrame(
        guiGraphics: GuiGraphics,
        slotX: Int,
        slotY: Int,
        locked: Boolean = false,
        highlight: Boolean = false,
    ) {
        val x = slotX - 1
        val y = slotY - 1
        val tl = if (highlight) 0xFFB89640.toInt() else 0xFF0E0C18.toInt()
        val br = if (highlight) 0xFFE2C068.toInt() else 0xFF4A3E6E.toInt()
        val bg = if (locked) 0xFF1B1928.toInt() else 0xFF241F36.toInt()
        guiGraphics.fill(x, y, x + 18, y + 18, br)
        guiGraphics.fill(x, y, x + 17, y + 17, tl)
        guiGraphics.fill(x + 1, y + 1, x + 17, y + 17, bg)
    }

    private fun drawSmallBtn(guiGraphics: GuiGraphics, x: Int, y: Int, w: Int, text: String, mx: Int, my: Int) {
        val hovered = mx in x until (x + w) && my in y until (y + 11)
        guiGraphics.fill(x, y, x + w, y + 11, if (hovered) 0xFF9C78E8.toInt() else 0xFF3D345C.toInt())
        guiGraphics.fill(x + 1, y + 1, x + w - 1, y + 10, if (hovered) 0xFF3A3058.toInt() else 0xFF211C33.toInt())
        val tw = font.width(text)
        guiGraphics.drawString(font, text, x + (w - tw) / 2, y + 2, 0xEAE2FF, false)
    }

    private fun drawActionBtn(
        guiGraphics: GuiGraphics,
        x: Int,
        y: Int,
        w: Int,
        h: Int,
        text: String,
        mx: Int,
        my: Int,
        enabled: Boolean = true,
        active: Boolean = false,
    ) {
        val hovered = enabled && mx in x until (x + w) && my in y until (y + h)
        val border = when {
            !enabled -> 0xFF28223A.toInt()
            active -> 0xFFD9A640.toInt()
            hovered -> 0xFF9C78E8.toInt()
            else -> 0xFF3D345C.toInt()
        }
        val bg = when {
            !enabled -> 0xFF171422.toInt()
            active -> 0xFF423222.toInt()
            hovered -> 0xFF3A3058.toInt()
            else -> 0xFF211C33.toInt()
        }
        val fg = if (enabled) 0xEAE2FF else 0x5C5472
        guiGraphics.fill(x, y, x + w, y + h, border)
        guiGraphics.fill(x + 1, y + 1, x + w - 1, y + h - 1, bg)
        val tw = font.width(text)
        guiGraphics.drawString(font, text, x + (w - tw) / 2, y + 2, fg, false)
    }

    companion object {
        private const val MAP_REL_X = 11
        private const val MAP_REL_Y = 34
        private const val MAP_SIZE = 120
    }
}

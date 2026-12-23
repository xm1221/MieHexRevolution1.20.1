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
import cn.xm1221.MieHexRevolution.ideawork.noise.RealmSkyPreset
import cn.xm1221.MieHexRevolution.item.BiomeSpiritItem
import cn.xm1221.MieHexRevolution.menu.RealmKeystoneMenu
import cn.xm1221.MieHexRevolution.networking.msg.MsgKeystoneActionC2S
import cn.xm1221.MieHexRevolution.networking.msg.MsgKeystoneActionC2S.Action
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
 * Unified Hex-slate & cartography Sanctum Console GUI for [RealmKeystoneBlockEntity].
 *
 * Strictly follows `minecraft-gui-art-direction`:
 * - Integer pixel geometry & vanilla-proportioned 18×18 recessed slots
 * - Dedicated pixel-art icons for all 6 terrain/climate noise channels (no H/T/M/C/E/W codes)
 * - Cohesive "Atmosphere & Sky" group uniting sky preset selector, multi-color swatch, and dye/pigment slot
 * - Cohesive "Supply & Genesis" ledger uniting feeder slot, amethyst media bar, high-contrast progress bar,
 *   material checklist, and bottom genesis/expand trigger button
 */
class RealmKeystoneScreen(
    menu: RealmKeystoneMenu,
    playerInventory: Inventory,
    title: Component,
) : AbstractContainerScreen<RealmKeystoneMenu>(menu, playerInventory, title) {

    private var layerMode: PreviewLayerMode = PreviewLayerMode.TERRAIN_BIOME
    private var zoomLevel: Int = 1
    private var panX: Double = 0.0
    private var panZ: Double = 0.0
    private var draggingMap: Boolean = false
    private var lastMouseX: Double = 0.0
    private var lastMouseY: Double = 0.0

    init {
        imageWidth = 356
        imageHeight = 244
    }

    override fun renderLabels(guiGraphics: GuiGraphics, mouseX: Int, mouseY: Int) {
        // Rendered inside renderBg for crisp alignment with custom Hex-slate panels.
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
        // Header separator & column divider
        guiGraphics.fill(x0 + 6, y0 + 18, x0 + imageWidth - 6, y0 + 19, 0xFF342C52.toInt())
        guiGraphics.fill(x0 + 148, y0 + 19, x0 + 149, y0 + imageHeight - 6, 0xFF342C52.toInt())

        // Header title
        guiGraphics.drawString(font, title, x0 + 10, y0 + 6, 0xF2E8FF, false)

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
            be.phase == KeystonePhase.OPENING -> 0x90F4FF
            else -> 0x62E6FF
        }
        val badgeW = font.width(phaseComp) + 10
        val badgeX = x0 + imageWidth - 10 - badgeW
        guiGraphics.fill(badgeX, y0 + 4, badgeX + badgeW, y0 + 16, 0xFF28223D.toInt())
        guiGraphics.fill(badgeX, y0 + 4, badgeX + 2, y0 + 16, (0xFF shl 24) or phaseCol)
        guiGraphics.drawString(font, phaseComp, badgeX + 6, y0 + 6, phaseCol, false)

        // === Left Column: Cartography Map + Scale + Sea Level + Unified Atmosphere & Sky ===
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
        val zoomLabel = "${zoomLevel}×"
        val zw = font.width(zoomLabel) + 6
        guiGraphics.fill(mapX + MAP_SIZE - zw - 2, mapY + 2, mapX + MAP_SIZE - 2, mapY + 13, 0xCC161322.toInt())
        guiGraphics.drawString(font, zoomLabel, mapX + MAP_SIZE - zw + 1, mapY + 4, 0xE6D8FF, false)

        // Compact live hover / morphology status bar below map
        drawMapStatusStrip(guiGraphics, x0, y0, be, bp, offsetX, offsetY, drawSize, mouseX, mouseY)

        // Scale, Sea Level, and Unified Atmosphere & Sky Panel
        drawLeftParameterControls(guiGraphics, x0, y0, be, bp, mouseX, mouseY)

        // === Right Column: Noise Channels, Biome Spirits, Unified Supply & Genesis, Player Inv ===
        // 1. Noise Channel Slots (0..5) with bespoke pixel-art icons
        guiGraphics.drawString(
            font,
            Component.translatable("miehex_revolution.astrolabe.ui.noise_slots"),
            x0 + 158, y0 + 20, 0xD8B4FE, false,
        )
        val boundCount = bp.mountedCount()
        val boundText = "$boundCount/6"
        guiGraphics.drawString(font, boundText, x0 + 266 - font.width(boundText), y0 + 20, 0x9C90BC, false)

        for (i in 0 until 6) {
            val sx = x0 + 160 + i * 18
            val sy = y0 + 30
            val channel = NoiseChannel.fromSlot(i) ?: continue
            val slotOccupied = !menu.getSlot(i).item.isEmpty
            val bound = bp.channels.containsKey(channel)
            drawSlotFrame(guiGraphics, sx, sy, locked = be.isCreated, accentRgb = if (bound) RealmChannelGlyphs.channelAccentRgb(channel) else null)
            if (!slotOccupied) {
                RealmChannelGlyphs.drawChannelIcon(guiGraphics, channel, sx + 3, sy + 3, active = bound)
            }
        }

        // Right-side morphology & Sanctum bonus pill beside Noise slots
        drawMorphologyBadge(guiGraphics, x0 + 272, y0 + 29, 76, 18, be, bp)

        // 2. Biome Spirit Slots (7..12)
        guiGraphics.drawString(
            font,
            Component.translatable("miehex_revolution.astrolabe.ui.biome_slots"),
            x0 + 158, y0 + 50, 0x9CE8A6, false,
        )
        val biomeCountText = "${bp.biomes.size}/${RealmBlueprint.MAX_BIOMES}"
        guiGraphics.drawString(font, biomeCountText, x0 + 266 - font.width(biomeCountText), y0 + 50, 0x8CB896, false)

        for (i in 0 until 6) {
            val sx = x0 + 160 + i * 18
            val sy = y0 + 60
            drawSlotFrame(guiGraphics, sx, sy, locked = be.isCreated)
        }

        // Compact Biome Swatch Summary Pill beside Biome slots
        drawBiomeSummaryPill(guiGraphics, x0 + 272, y0 + 59, 76, 18, bp)

        // 3. Unified Supply & Genesis Panel (Feeder slot + Media Dust + High-contrast Progress + Materials + Action Button)
        drawUnifiedSupplyPanel(guiGraphics, x0 + 156, y0 + 81, 192, 76, be, req, mouseX, mouseY)

        // 4. Player inventory + hotbar slot frames
        for (row in 0 until 3) {
            for (col in 0 until 9) {
                drawSlotFrame(guiGraphics, x0 + 171 + col * 18, y0 + 162 + row * 18)
            }
        }
        for (col in 0 until 9) {
            drawSlotFrame(guiGraphics, x0 + 171 + col * 18, y0 + 220)
        }
    }

    private fun drawMapTabs(guiGraphics: GuiGraphics, x0: Int, y0: Int, mouseX: Int, mouseY: Int) {
        val tabs = listOf(
            PreviewLayerMode.TERRAIN_BIOME to "miehex_revolution.keystone.preview.tab.terrain",
            PreviewLayerMode.ELEVATION to "miehex_revolution.keystone.preview.tab.elevation",
            PreviewLayerMode.BIOME_ZONES to "miehex_revolution.keystone.preview.tab.biomes",
        )
        var tx = x0 + 10
        val ty = y0 + 21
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

        // Spacious zoom controls: [-] (13px), [+] (13px), [R] (16px)
        val resetW = 16
        val stepW = 13
        val resetX = x0 + MAP_REL_X + MAP_SIZE + 3 - resetW
        val plusX = resetX - stepW - 1
        val minusX = plusX - stepW - 1
        drawSmallBtn(guiGraphics, minusX, ty, stepW, "-", mouseX, mouseY)
        drawSmallBtn(guiGraphics, plusX, ty, stepW, "+", mouseX, mouseY)
        drawSmallBtn(guiGraphics, resetX, ty, resetW, "R", mouseX, mouseY)
    }

    private fun drawMapStatusStrip(
        guiGraphics: GuiGraphics,
        x0: Int,
        y0: Int,
        be: RealmKeystoneBlockEntity,
        bp: RealmBlueprint,
        offsetX: Double,
        offsetY: Double,
        drawSize: Int,
        mouseX: Int,
        mouseY: Int,
    ) {
        val sx = x0 + 10
        val sy = y0 + 169
        val sw = 132
        guiGraphics.fill(sx, sy, sx + sw, sy + 11, 0xFF141120.toInt())

        val mapX = x0 + MAP_REL_X
        val mapY = y0 + MAP_REL_Y
        if (mouseX in mapX until (mapX + MAP_SIZE) && mouseY in mapY until (mapY + MAP_SIZE)) {
            val u = ((mouseX - (mapX + offsetX)) / drawSize.toDouble()).coerceIn(0.0, 0.9999)
            val v = ((mouseY - (mapY + offsetY)) / drawSize.toDouble()).coerceIn(0.0, 0.9999)
            val r = be.targetRadius.coerceIn(0, 8)
            val minBlock = -r * 16.0
            val totalBlocks = (2 * r + 1) * 16.0
            val wx = floor(minBlock + u * totalBlocks).toInt()
            val wz = floor(minBlock + v * totalBlocks).toInt()
            val bIdx = if (bp.biomes.isNotEmpty()) {
                bp.sampleBiomeIndexAt(wx.toDouble(), wz.toDouble()).takeIf { it in bp.biomes.indices } ?: 0
            } else {
                -1
            }
            val bName = if (bIdx in bp.biomes.indices) {
                BiomeSpiritItem.pureBiomeName(bp.biomes[bIdx].spirit).string
            } else {
                Component.translatable("miehex_revolution.keystone.preview.default_biome").string
            }
            val text = if (bp.isVoid || bp.heightMap == null) {
                "($wx,$wz) $bName"
            } else {
                val y = bp.heightMap!!.sampleForChannel(wx.toDouble(), wz.toDouble(), NoiseChannel.HEIGHT).roundToInt()
                "($wx,$wz) Y=$y $bName"
            }
            val clipped = font.plainSubstrByWidth(text, sw - 4)
            guiGraphics.drawString(font, clipped, sx + 2, sy + 2, 0xC8EEFF, false)
        } else {
            val hint = if (bp.isVoid) {
                Component.translatable("miehex_revolution.keystone.ui.void_hint")
            } else {
                Component.translatable("miehex_revolution.keystone.preview.hover_hint")
            }
            val clipped = font.plainSubstrByWidth(hint.string, sw - 4)
            guiGraphics.drawString(font, clipped, sx + 2, sy + 2, 0x8F87A8, false)
        }
    }

    private fun drawLeftParameterControls(
        guiGraphics: GuiGraphics,
        x0: Int,
        y0: Int,
        be: RealmKeystoneBlockEntity,
        bp: RealmBlueprint,
        mouseX: Int,
        mouseY: Int,
    ) {
        val maxR = be.effectiveMaxChunkRadius()
        val minR = if (be.isCreated) be.builtRadius.coerceAtLeast(0) else 0
        val side = 2 * be.targetRadius + 1
        val chunks = FiniteChunkMath.chunksForRadius(be.targetRadius)
        val canAdjustRadius = be.phase != KeystonePhase.OPENING

        // Row 1 (y0 + 182): Scale [- ] [ N 区块 (S×S) ] [ +]
        val rY = y0 + 182
        drawActionBtn(guiGraphics, x0 + 10, rY, 14, 12, "-", mouseX, mouseY, enabled = canAdjustRadius && be.targetRadius > minR)
        val rText = Component.translatable("miehex_revolution.astrolabe.ui.radius_val", chunks, side, side)
        val rTw = font.width(rText)
        guiGraphics.fill(x0 + 25, rY, x0 + 127, rY + 12, 0xFF141120.toInt())
        guiGraphics.drawString(font, rText, x0 + 25 + (102 - rTw) / 2, rY + 2, 0x9AD8FF, false)
        drawActionBtn(guiGraphics, x0 + 128, rY, 14, 12, "+", mouseX, mouseY, enabled = canAdjustRadius && be.targetRadius < maxR)

        // Row 2 (y0 + 197): Sea Level [-8] [-] [ 海面 Y=63 / 无海洋 ] [+] [+8] [干]
        val sY = y0 + 197
        val seaUnlocked = !be.isCreated
        drawActionBtn(guiGraphics, x0 + 10, sY, 16, 12, "-8", mouseX, mouseY, enabled = seaUnlocked && bp.seaLevel > -64)
        drawActionBtn(guiGraphics, x0 + 27, sY, 12, 12, "-", mouseX, mouseY, enabled = seaUnlocked && bp.seaLevel > -64)
        val seaLabel = if (bp.seaLevel <= -64) {
            Component.translatable("miehex_revolution.keystone.preview.sea_dry")
        } else {
            Component.translatable("miehex_revolution.keystone.preview.sea_level", bp.seaLevel)
        }
        val sTw = font.width(seaLabel)
        guiGraphics.fill(x0 + 40, sY, x0 + 96, sY + 12, 0xFF141120.toInt())
        guiGraphics.drawString(font, seaLabel, x0 + 40 + (56 - sTw) / 2, sY + 2, if (seaUnlocked) 0xA8E0FF else 0x7A7492, false)
        drawActionBtn(guiGraphics, x0 + 97, sY, 12, 12, "+", mouseX, mouseY, enabled = seaUnlocked && bp.seaLevel < 319)
        drawActionBtn(guiGraphics, x0 + 110, sY, 16, 12, "+8", mouseX, mouseY, enabled = seaUnlocked && bp.seaLevel < 319)
        drawActionBtn(
            guiGraphics,
            x0 + 127,
            sY,
            15,
            12,
            Component.translatable("miehex_revolution.astrolabe.ui.dry_short").string,
            mouseX,
            mouseY,
            enabled = seaUnlocked,
            active = bp.seaLevel <= -64,
        )

        // Row 3 (y0 + 212..238): Unified "天穹与天色" panel combining Sky Preset + Multi-color Swatch + Sky Dye/Pigment Slot!
        val aX = x0 + 10
        val aY = y0 + 212
        val aW = 132
        val aH = 26
        guiGraphics.fill(aX, aY, aX + aW, aY + aH, 0xFF342C52.toInt())
        guiGraphics.fill(aX + 1, aY + 1, aX + aW - 1, aY + aH - 1, 0xFF161324.toInt())

        val skyLabel = Component.translatable("miehex_revolution.keystone.ui.sky_group")
        guiGraphics.drawString(font, skyLabel, aX + 3, aY + 2, 0x9AD8FF, false)

        // Live multi-color sky swatch bar right beside the group label
        RealmChannelGlyphs.drawSkySwatchBar(
            guiGraphics,
            aX + 52,
            aY + 3,
            54,
            7,
            bp.effectiveSkyColors(),
            be.primaryAccentRgb(),
        )

        // Sky preset selector [<] [Sky] [>] directly below the label & swatch
        val kY = aY + 12
        val skyUnlocked = !be.isCreated
        drawActionBtn(guiGraphics, aX + 3, kY, 12, 12, "<", mouseX, mouseY, enabled = skyUnlocked)
        val skyKey = bp.skyPreset?.key ?: if (bp.isVoid) "twilight" else "day"
        val skyComp = Component.translatable("miehex_revolution.keystone.sky.$skyKey")
        val clippedSky = font.plainSubstrByWidth(skyComp.string, 74)
        val kTw = font.width(clippedSky)
        guiGraphics.fill(aX + 16, kY, aX + 93, kY + 12, 0xFF110E1C.toInt())
        guiGraphics.drawString(font, clippedSky, aX + 16 + (77 - kTw) / 2, kY + 2, if (skyUnlocked) 0xE6D8FF else 0x7A7492, false)
        drawActionBtn(guiGraphics, aX + 94, kY, 12, 12, ">", mouseX, mouseY, enabled = skyUnlocked)

        // Slot 6 (Sky Dye / Pigment) anchored at (x0 + 121, y0 + 216) right inside this panel!
        drawSlotFrame(guiGraphics, x0 + 121, y0 + 216, locked = be.isCreated, accentRgb = bp.customSkyRgb)
        if (menu.getSlot(RealmKeystoneBlockEntity.SLOT_SKY_COLOR).item.isEmpty) {
            RealmChannelGlyphs.drawSkySlotIcon(guiGraphics, x0 + 124, y0 + 219)
        }
    }

    private fun drawMorphologyBadge(
        guiGraphics: GuiGraphics,
        x: Int,
        y: Int,
        w: Int,
        h: Int,
        be: RealmKeystoneBlockEntity,
        bp: RealmBlueprint,
    ) {
        val border = if (bp.isVoid) 0xFF5A458A.toInt() else 0xFF3E6A60.toInt()
        val bg = if (bp.isVoid) 0xFF1D162E.toInt() else 0xFF152422.toInt()
        guiGraphics.fill(x, y, x + w, y + h, border)
        guiGraphics.fill(x + 1, y + 1, x + w - 1, y + h - 1, bg)
        val modeText = Component.translatable(
            if (bp.isVoid) "miehex_revolution.keystone.ui.mode_void" else "miehex_revolution.keystone.ui.mode_terrain",
        )
        val clippedMode = font.plainSubstrByWidth(modeText.string, w - 6)
        val mw = font.width(clippedMode)
        guiGraphics.drawString(font, clippedMode, x + (w - mw) / 2, y + 2, if (bp.isVoid) 0xD2A8FF else 0x8CF0B8, false)
        val bonusText = if (be.isStructureFormed) {
            Component.translatable("miehex_revolution.keystone.ui.sanctum_boost")
        } else {
            Component.translatable("miehex_revolution.keystone.ui.standalone_mode")
        }
        val clippedBonus = font.plainSubstrByWidth(bonusText.string, w - 4)
        val bw = font.width(clippedBonus)
        guiGraphics.drawString(font, clippedBonus, x + (w - bw) / 2, y + 10, if (be.isStructureFormed) 0xFFE27A else 0x8F87A8, false)
    }

    private fun drawBiomeSummaryPill(
        guiGraphics: GuiGraphics,
        x: Int,
        y: Int,
        w: Int,
        h: Int,
        bp: RealmBlueprint,
    ) {
        guiGraphics.fill(x, y, x + w, y + h, 0xFF342C52.toInt())
        guiGraphics.fill(x + 1, y + 1, x + w - 1, y + h - 1, 0xFF141120.toInt())
        if (bp.biomes.isEmpty()) {
            val label = Component.translatable("miehex_revolution.keystone.preview.default_biome")
            val tw = font.width(label)
            guiGraphics.drawString(font, label, x + (w - tw) / 2, y + 5, 0x8F87A8, false)
            return
        }
        val firstName = BiomeSpiritItem.pureBiomeName(bp.biomes[0].spirit).string
        val summary = if (bp.biomes.size == 1) firstName else "$firstName +${bp.biomes.size - 1}"
        val clipped = font.plainSubstrByWidth(summary, w - 6)
        guiGraphics.drawString(font, clipped, x + 3, y + 2, 0xC8F0D2, false)
        val maxDots = bp.biomes.size.coerceAtMost(8)
        for (i in 0 until maxDots) {
            val col = BiomeSpiritClientVisuals.resolveColors(bp.biomes[i].spirit).surfaceRgb
            val dx = x + 3 + i * 8
            guiGraphics.fill(dx, y + 12, dx + 6, y + 15, (0xFF shl 24) or col)
        }
    }

    private fun drawUnifiedSupplyPanel(
        guiGraphics: GuiGraphics,
        x: Int,
        y: Int,
        w: Int,
        h: Int,
        be: RealmKeystoneBlockEntity,
        req: RealmKeystoneCost.KeystoneRequirement,
        mouseX: Int,
        mouseY: Int,
    ) {
        // Outer recessed supply & genesis box
        guiGraphics.fill(x, y, x + w, y + h, 0xFF433868.toInt())
        guiGraphics.fill(x + 1, y + 1, x + w - 1, y + h - 1, 0xFF151222.toInt())

        // Slot 13: Feeder slot at (x0 + 161, y0 + 86) = (x + 5, y + 5)
        val feederActive = !req.isEmpty && be.phase == KeystonePhase.CONFIGURING
        drawSlotFrame(guiGraphics, x + 5, y + 5, highlight = feederActive)
        if (menu.getSlot(RealmKeystoneBlockEntity.SLOT_FEEDER).item.isEmpty) {
            RealmChannelGlyphs.drawFeederIcon(guiGraphics, x + 8, y + 8, highlight = feederActive)
        }

        // Media Dust Row with real Amethyst Dust icon + unit label ("粉") + bar
        val barX = x + 26
        val barW = w - 31
        val mediaY = y + 4
        guiGraphics.pose().pushPose()
        guiGraphics.pose().translate((barX - 1).toFloat(), (mediaY - 1).toFloat(), 0f)
        guiGraphics.pose().scale(0.68f, 0.68f, 1f)
        guiGraphics.renderItem(ItemStack(HexItems.AMETHYST_DUST), 0, 0)
        guiGraphics.pose().popPose()

        if (req.isEmpty) {
            val doneComp = Component.translatable("miehex_revolution.keystone.preview.walk_to_enter")
            val clipped = font.plainSubstrByWidth(doneComp.string, barW - 12)
            guiGraphics.drawString(font, clipped, barX + 12, mediaY + 1, 0x72E8FF, false)
        } else {
            val haveDust = be.suppliedMedia / MediaConstants.DUST_UNIT
            val needDust = req.mediaCost / MediaConstants.DUST_UNIT
            val mediaDone = be.suppliedMedia >= req.mediaCost
            val mediaText = Component.translatable("miehex_revolution.keystone.ui.media_dust", haveDust, needDust)
            val clippedMedia = font.plainSubstrByWidth(mediaText.string, barW - 14)
            guiGraphics.drawString(
                font,
                clippedMedia,
                barX + 12,
                mediaY + 1,
                if (mediaDone) 0x7CF59A else 0xDFB8FF,
                false,
            )

            // High-Contrast Illuminated Total Progress Bar (y + 15..23)
            val progY = y + 15
            val pct = (be.overallProgress(req) * 100f).toInt().coerceIn(0, 100)
            val pctStr = "$pct%"
            val pctW = font.width(pctStr)
            val trackW = (barW - pctW - 4).coerceAtLeast(40)
            // Bright crisp outer bezel + dark trough + luminous stepped amethyst bar
            guiGraphics.fill(barX, progY, barX + trackW, progY + 8, 0xFF6B58A8.toInt())
            guiGraphics.fill(barX + 1, progY + 1, barX + trackW - 1, progY + 7, 0xFF0E0B1A.toInt())
            val fillW = ((trackW - 2) * (pct / 100f)).roundToInt().coerceIn(0, trackW - 2)
            if (fillW > 0) {
                val fillMain = when (be.phase) {
                    KeystonePhase.READY -> 0xFF56D87C.toInt()
                    KeystonePhase.INCUBATING -> 0xFFE8B84A.toInt()
                    else -> 0xFFA478F8.toInt()
                }
                val fillHighlight = when (be.phase) {
                    KeystonePhase.READY -> 0xFF9EFFB8.toInt()
                    KeystonePhase.INCUBATING -> 0xFFFFE694.toInt()
                    else -> 0xFFDCC2FF.toInt()
                }
                guiGraphics.fill(barX + 1, progY + 1, barX + 1 + fillW, progY + 7, fillMain)
                guiGraphics.fill(barX + 1, progY + 1, barX + 1 + fillW, progY + 3, fillHighlight)
            }
            guiGraphics.drawString(font, pctStr, barX + trackW + 3, progY, 0xE8DCFF, false)
        }

        // Divider above material checklist
        guiGraphics.fill(x + 4, y + 25, x + w - 4, y + 26, 0xFF2D2548.toInt())

        // Material Checklist Grid (2 rows × 4 cols, y + 28..57)
        if (!req.isEmpty) {
            val entries = req.materials.entries.toList()
            val maxShow = entries.size.coerceAtMost(8)
            for (i in 0 until maxShow) {
                val (blockId, needed) = entries[i]
                val col = i % 4
                val row = i / 4
                val cx = x + 5 + col * 46
                val cy = y + 28 + row * 15
                val have = be.suppliedMaterials[blockId] ?: 0
                val block = BuiltInRegistries.BLOCK.getOptional(blockId).orElse(null)
                val icon = if (block != null) ItemStack(block) else ItemStack(Items.STONE)
                val done = have >= needed

                guiGraphics.pose().pushPose()
                guiGraphics.pose().translate(cx.toFloat(), cy.toFloat(), 0f)
                guiGraphics.pose().scale(0.68f, 0.68f, 1f)
                guiGraphics.renderItem(icon, 0, 0)
                guiGraphics.pose().popPose()

                val qty = "$have/$needed"
                val clippedQty = font.plainSubstrByWidth(qty, 32)
                guiGraphics.drawString(font, clippedQty, cx + 12, cy + 2, if (done) 0x7CF59A else 0xD8D0E8, false)
            }
        } else {
            val openNote = Component.translatable("miehex_revolution.keystone.ui.expand_hint")
            val clipped = font.plainSubstrByWidth(openNote.string, w - 12)
            guiGraphics.drawString(font, clipped, x + 6, y + 37, 0x9E96B8, false)
        }

        // Bottom Primary Action Button right inside the Supply & Genesis Box!
        val bX = x + 4
        val bY = y + 59
        val bW = w - 8
        val bH = 14
        val hovered = mouseX in bX until (bX + bW) && mouseY in bY until (bY + bH)
        when {
            !be.isStructureFormed -> {
                val guideLabel = Component.translatable(
                    if (RealmSanctumStructure.isClientVisualizing()) "miehex_revolution.astrolabe.ui.btn_guide_on"
                    else "miehex_revolution.astrolabe.ui.btn_guide_off",
                    be.matchedStructureCount,
                    RealmSanctumStructure.STRUCTURAL_TOTAL,
                )
                val border = if (hovered) 0xFFFFB86B.toInt() else 0xFF9C6A44.toInt()
                val bg = if (hovered) 0xFF4A2E26.toInt() else 0xFF2E1E1B.toInt()
                guiGraphics.fill(bX, bY, bX + bW, bY + bH, border)
                guiGraphics.fill(bX + 1, bY + 1, bX + bW - 1, bY + bH - 1, bg)
                val tw = font.width(guideLabel)
                guiGraphics.drawString(font, guideLabel, bX + (bW - tw) / 2, bY + 3, 0xFFD288, false)
            }
            be.phase == KeystonePhase.READY -> {
                val key = if (be.isCreated) "miehex_revolution.astrolabe.ui.btn_expand" else "miehex_revolution.astrolabe.ui.btn_genesis"
                val label = Component.translatable(key)
                val border = if (hovered) 0xFFFFEB99.toInt() else 0xFFD9A640.toInt()
                val bg = if (hovered) 0xFF4E3F82.toInt() else 0xFF352B5C.toInt()
                guiGraphics.fill(bX, bY, bX + bW, bY + bH, border)
                guiGraphics.fill(bX + 1, bY + 1, bX + bW - 1, bY + bH - 1, bg)
                val tw = font.width(label)
                guiGraphics.drawString(font, label, bX + (bW - tw) / 2, bY + 3, 0xFFF29A, false)
            }
            be.phase == KeystonePhase.OPENING -> {
                val openPct = ((be.openingTicks.toFloat() / RealmKeystoneBlockEntity.OPENING_DURATION_TICKS) * 100f)
                    .toInt().coerceIn(0, 100)
                val label = Component.translatable("miehex_revolution.keystone.ui.btn_opening", openPct)
                guiGraphics.fill(bX, bY, bX + bW, bY + bH, 0xFF66D8FF.toInt())
                guiGraphics.fill(bX + 1, bY + 1, bX + bW - 1, bY + bH - 1, 0xFF16283C.toInt())
                val fillW = ((bW - 2) * (openPct / 100f)).roundToInt().coerceIn(0, bW - 2)
                if (fillW > 0) {
                    guiGraphics.fill(bX + 1, bY + 1, bX + 1 + fillW, bY + bH - 1, 0xFF2D6C8C.toInt())
                }
                val tw = font.width(label)
                guiGraphics.drawString(font, label, bX + (bW - tw) / 2, bY + 3, 0x98F4FF, false)
            }
            be.phase == KeystonePhase.INCUBATING -> {
                val pct = ((be.incubationTicks.toFloat() / req.incubationTicks.coerceAtLeast(1)) * 100f)
                    .toInt().coerceIn(0, 100)
                val label = Component.translatable("miehex_revolution.keystone.lens.incubating", pct)
                guiGraphics.fill(bX, bY, bX + bW, bY + bH, 0xFF9C7B32.toInt())
                guiGraphics.fill(bX + 1, bY + 1, bX + bW - 1, bY + bH - 1, 0xFF191524.toInt())
                val fillW = ((bW - 2) * (pct / 100f)).roundToInt().coerceIn(0, bW - 2)
                if (fillW > 0) {
                    guiGraphics.fill(bX + 1, bY + 1, bX + 1 + fillW, bY + bH - 1, 0xFF755A22.toInt())
                }
                val tw = font.width(label)
                guiGraphics.drawString(font, label, bX + (bW - tw) / 2, bY + 3, 0xFFE680, false)
            }
            be.phase == KeystonePhase.OPEN -> {
                val label = Component.translatable("miehex_revolution.astrolabe.ui.btn_open")
                guiGraphics.fill(bX, bY, bX + bW, bY + bH, 0xFF3E7A96.toInt())
                guiGraphics.fill(bX + 1, bY + 1, bX + bW - 1, bY + bH - 1, 0xFF162838.toInt())
                val tw = font.width(label)
                guiGraphics.drawString(font, label, bX + (bW - tw) / 2, bY + 3, 0x72E8FF, false)
            }
            else -> {
                val pct = (be.overallProgress(req) * 100f).toInt().coerceIn(0, 100)
                val label = Component.translatable("miehex_revolution.astrolabe.ui.btn_supplying", pct)
                guiGraphics.fill(bX, bY, bX + bW, bY + bH, 0xFF493E6E.toInt())
                guiGraphics.fill(bX + 1, bY + 1, bX + bW - 1, bY + bH - 1, 0xFF1B172B.toInt())
                val tw = font.width(label)
                guiGraphics.drawString(font, label, bX + (bW - tw) / 2, bY + 3, 0xC4B8DF, false)
            }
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
                    val bName = BiomeSpiritItem.pureBiomeName(bp.biomes[hoveredBiomeIdx].spirit).string
                    Component.translatable("miehex_revolution.keystone.preview.hover_void_biome", wx, wz, bName)
                } else {
                    Component.translatable("miehex_revolution.keystone.preview.hover_void", wx, wz)
                }
            } else {
                val y = bp.heightMap!!.sampleForChannel(wx.toDouble(), wz.toDouble(), NoiseChannel.HEIGHT).roundToInt()
                val bName = if (hoveredBiomeIdx in bp.biomes.indices) {
                    BiomeSpiritItem.pureBiomeName(bp.biomes[hoveredBiomeIdx].spirit).string
                } else {
                    Component.translatable("miehex_revolution.keystone.preview.default_biome").string
                }
                Component.translatable("miehex_revolution.keystone.preview.hover", wx, wz, y, bName)
            }
            guiGraphics.renderTooltip(font, tip, mouseX, mouseY)
            return
        }

        // 2. Empty Slot Semantic Tooltips (full Chinese labels, zero single-letter abbreviations)
        val hoveredSlot = hoveredSlot
        if (hoveredSlot != null && !hoveredSlot.hasItem() && hoveredSlot.index < RealmKeystoneBlockEntity.SLOT_COUNT) {
            val idx = hoveredSlot.index
            val tip: Component? = when (idx) {
                in 0..5 -> NoiseChannel.fromSlot(idx)?.let { RealmChannelGlyphs.fullTooltip(it) }
                RealmKeystoneBlockEntity.SLOT_SKY_COLOR ->
                    Component.translatable("miehex_revolution.astrolabe.tip.sky_color")
                in RealmKeystoneBlockEntity.SLOT_BIOME_START..RealmKeystoneBlockEntity.SLOT_BIOME_END ->
                    Component.translatable("miehex_revolution.astrolabe.tip.biome_spirit")
                RealmKeystoneBlockEntity.SLOT_FEEDER ->
                    Component.translatable("miehex_revolution.astrolabe.tip.feeder")
                else -> null
            }
            if (tip != null) {
                guiGraphics.renderTooltip(font, tip, mouseX, mouseY)
                return
            }
        }

        // 3. Material Ledger Entry Tooltip
        val supplyX = x0 + 156
        val supplyY = y0 + 81
        val entries = req.materials.entries.toList()
        val maxShow = entries.size.coerceAtMost(8)
        for (i in 0 until maxShow) {
            val col = i % 4
            val row = i / 4
            val cx = supplyX + 5 + col * 46
            val cy = supplyY + 28 + row * 15
            if (mouseX in cx until (cx + 44) && mouseY in cy until (cy + 14)) {
                val (blockId, needed) = entries[i]
                val have = be.suppliedMaterials[blockId] ?: 0
                val block = BuiltInRegistries.BLOCK.getOptional(blockId).orElse(null)
                val name = block?.name ?: Component.literal(blockId.path)
                val line = name.copy().append(
                    Component.literal(" ($have / $needed)")
                        .withStyle(if (have >= needed) ChatFormatting.GREEN else ChatFormatting.YELLOW),
                )
                guiGraphics.renderTooltip(font, line, mouseX, mouseY)
                return
            }
        }

        // 4. Media Dust Bar Tooltip
        if (!req.isEmpty && mouseX in (supplyX + 26) until (supplyX + 188) && mouseY in (supplyY + 3) until (supplyY + 24)) {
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

        // 5. Biome Summary Pill Tooltip (shows pure biome breakdown percentages!)
        if (mouseX in (x0 + 272) until (x0 + 348) && mouseY in (y0 + 59) until (y0 + 77) && bp.biomes.isNotEmpty()) {
            val breakdown = NoisePreviewTextureCache.computeBiomeBreakdown(bp, be.builtRadius, be.targetRadius)
            val lines = breakdown.map { (entry, pct) ->
                val name = BiomeSpiritItem.pureBiomeName(entry.spirit)
                name.copy().append(Component.literal(" (${pct.roundToInt()}%)").withStyle(ChatFormatting.GRAY))
            }
            guiGraphics.renderComponentTooltip(font, lines, mouseX, mouseY)
            return
        }

        // 6. Sky Swatch Bar Tooltip (supports multi-color Hex Pigments!)
        val swX = x0 + 62
        val swY = y0 + 215
        if (mouseX in swX until (swX + 54) && mouseY in swY until (swY + 8)) {
            val cols = bp.effectiveSkyColors()
            val tip = when {
                cols.size > 1 -> {
                    val hexList = cols.joinToString(" → ") { String.format("#%06X", it and 0xFFFFFF) }
                    Component.translatable("miehex_revolution.keystone.tip.sky_multi", hexList)
                }
                cols.size == 1 ->
                    Component.translatable("miehex_revolution.astrolabe.tip.sky_rgb", String.format("#%06X", cols[0] and 0xFFFFFF))
                else ->
                    Component.translatable("miehex_revolution.astrolabe.tip.sky_auto")
            }
            guiGraphics.renderTooltip(font, tip, mouseX, mouseY)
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
            val ty = y0 + 21
            if (my in ty until (ty + 11)) {
                val tabs = listOf(
                    PreviewLayerMode.TERRAIN_BIOME to "miehex_revolution.keystone.preview.tab.terrain",
                    PreviewLayerMode.ELEVATION to "miehex_revolution.keystone.preview.tab.elevation",
                    PreviewLayerMode.BIOME_ZONES to "miehex_revolution.keystone.preview.tab.biomes",
                )
                var tx = x0 + 10
                for ((mode, key) in tabs) {
                    val w = font.width(Component.translatable(key)) + 7
                    if (mx in tx until (tx + w)) {
                        layerMode = mode
                        return true
                    }
                    tx += w + 2
                }
                val resetW = 16
                val stepW = 13
                val resetX = x0 + MAP_REL_X + MAP_SIZE + 3 - resetW
                val plusX = resetX - stepW - 1
                val minusX = plusX - stepW - 1
                if (mx in minusX until (minusX + stepW)) {
                    zoomLevel = (zoomLevel - 1).coerceAtLeast(1); clampPan(); return true
                }
                if (mx in plusX until (plusX + stepW)) {
                    zoomLevel = (zoomLevel + 1).coerceAtMost(4); clampPan(); return true
                }
                if (mx in resetX until (resetX + resetW)) {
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
                val maxR = be.effectiveMaxChunkRadius()
                val minR = if (be.isCreated) be.builtRadius.coerceAtLeast(0) else 0

                // Row 1: Radius
                val rY = y0 + 182
                if (be.phase != KeystonePhase.OPENING && my in rY until (rY + 12)) {
                    if (mx in (x0 + 10) until (x0 + 24) && be.targetRadius > minR) {
                        MsgKeystoneActionC2S(be.blockPos, Action.SET_RADIUS, be.targetRadius - 1).sendToServer()
                        return true
                    }
                    if (mx in (x0 + 128) until (x0 + 142) && be.targetRadius < maxR) {
                        MsgKeystoneActionC2S(be.blockPos, Action.SET_RADIUS, be.targetRadius + 1).sendToServer()
                        return true
                    }
                }

                // Row 2: Sea Level
                val sY = y0 + 197
                if (!be.isCreated && my in sY until (sY + 12)) {
                    when {
                        mx in (x0 + 10) until (x0 + 26) && bp.seaLevel > -64 -> {
                            MsgKeystoneActionC2S(be.blockPos, Action.SET_SEA_LEVEL, (bp.seaLevel - 8).coerceAtLeast(-64)).sendToServer()
                            return true
                        }
                        mx in (x0 + 27) until (x0 + 39) && bp.seaLevel > -64 -> {
                            MsgKeystoneActionC2S(be.blockPos, Action.SET_SEA_LEVEL, (bp.seaLevel - 1).coerceAtLeast(-64)).sendToServer()
                            return true
                        }
                        mx in (x0 + 97) until (x0 + 109) && bp.seaLevel < 319 -> {
                            MsgKeystoneActionC2S(be.blockPos, Action.SET_SEA_LEVEL, (bp.seaLevel + 1).coerceAtMost(319)).sendToServer()
                            return true
                        }
                        mx in (x0 + 110) until (x0 + 126) && bp.seaLevel < 319 -> {
                            MsgKeystoneActionC2S(be.blockPos, Action.SET_SEA_LEVEL, (bp.seaLevel + 8).coerceAtMost(319)).sendToServer()
                            return true
                        }
                        mx in (x0 + 127) until (x0 + 142) -> {
                            val nextSea = if (bp.seaLevel <= -64) RealmBlueprint.DEFAULT_SEA_LEVEL else -64
                            MsgKeystoneActionC2S(be.blockPos, Action.SET_SEA_LEVEL, nextSea).sendToServer()
                            return true
                        }
                    }
                }

                // Row 3: Sky Preset inside Unified Atmosphere & Sky Panel
                val kY = y0 + 224
                if (!be.isCreated && my in kY until (kY + 12)) {
                    val curIdx = bp.skyPreset?.index ?: if (bp.isVoid) 1 else 0
                    val count = RealmSkyPreset.entries.size
                    if (mx in (x0 + 13) until (x0 + 25)) {
                        val prev = (curIdx - 1 + count) % count
                        MsgKeystoneActionC2S(be.blockPos, Action.SET_SKY_PRESET, prev).sendToServer()
                        return true
                    }
                    if (mx in (x0 + 104) until (x0 + 116)) {
                        val next = (curIdx + 1) % count
                        MsgKeystoneActionC2S(be.blockPos, Action.SET_SKY_PRESET, next).sendToServer()
                        return true
                    }
                }

                // Supply Box Primary Action Button
                val bX = x0 + 160
                val bY = y0 + 140
                if (mx in bX until (bX + 184) && my in bY until (bY + 14)) {
                    if (!be.isStructureFormed) {
                        val nowOn = RealmSanctumStructure.toggleClientVisualize(be.blockPos)
                        if (nowOn) {
                            onClose()
                        }
                        return true
                    }
                    if (be.phase == KeystonePhase.READY) {
                        MsgKeystoneActionC2S(be.blockPos, Action.TRIGGER_GENESIS, 0).sendToServer()
                        onClose()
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
        accentRgb: Int? = null,
    ) {
        val x = slotX - 1
        val y = slotY - 1
        val tl = if (highlight) 0xFFB89640.toInt() else 0xFF0E0C18.toInt()
        val br = when {
            highlight -> 0xFFE2C068.toInt()
            accentRgb != null -> (0xFF shl 24) or (accentRgb and 0xFFFFFF)
            else -> 0xFF4A3E6E.toInt()
        }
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
            !enabled -> 0xFF2A253B.toInt()
            active -> 0xFFD9A640.toInt()
            hovered -> 0xFFB896FF.toInt()
            else -> 0xFF4A3E6E.toInt()
        }
        val bg = when {
            !enabled -> 0xFF171422.toInt()
            active -> 0xFF473620.toInt()
            hovered -> 0xFF3B3060.toInt()
            else -> 0xFF241F38.toInt()
        }
        val txtCol = when {
            !enabled -> 0x5E5875
            active -> 0xFFE680
            else -> 0xEFE6FF
        }
        guiGraphics.fill(x, y, x + w, y + h, border)
        guiGraphics.fill(x + 1, y + 1, x + w - 1, y + h - 1, bg)
        val tw = font.width(text)
        guiGraphics.drawString(font, text, x + (w - tw) / 2, y + 2, txtCol, false)
    }

    companion object {
        private const val MAP_REL_X = 13
        private const val MAP_REL_Y = 37
        private const val MAP_SIZE = 126
    }
}

package cn.xm1221.MieHexRevolution.client.ideawork

import at.petrak.hexcasting.api.misc.MediaConstants
import at.petrak.hexcasting.common.lib.HexItems
import cn.xm1221.MieHexRevolution.block.astrolabe.RealmSanctumStructure
import cn.xm1221.MieHexRevolution.block.keystone.KeystonePhase
import cn.xm1221.MieHexRevolution.block.keystone.RealmKeystoneBlockEntity
import cn.xm1221.MieHexRevolution.client.ideawork.NoisePreviewTextureCache.PreviewLayerMode
import cn.xm1221.MieHexRevolution.ideawork.RealmItemHelpers
import cn.xm1221.MieHexRevolution.ideawork.keystone.RealmKeystoneCost
import cn.xm1221.MieHexRevolution.ideawork.noise.FiniteChunkMath
import cn.xm1221.MieHexRevolution.ideawork.noise.NoiseChannel
import cn.xm1221.MieHexRevolution.ideawork.noise.NoiseMap
import cn.xm1221.MieHexRevolution.ideawork.noise.NoisePaintLayer
import cn.xm1221.MieHexRevolution.ideawork.noise.RealmBiomeScale
import cn.xm1221.MieHexRevolution.ideawork.noise.RealmBlueprint
import cn.xm1221.MieHexRevolution.ideawork.noise.RealmSkyPreset
import cn.xm1221.MieHexRevolution.item.BiomeSpiritItem
import cn.xm1221.MieHexRevolution.item.ChronoDialItem
import cn.xm1221.MieHexRevolution.item.InfiniteMatterItem
import cn.xm1221.MieHexRevolution.menu.RealmKeystoneMenu
import cn.xm1221.MieHexRevolution.networking.msg.MsgKeystoneActionC2S
import cn.xm1221.MieHexRevolution.networking.msg.MsgKeystoneActionC2S.Action
import cn.xm1221.MieHexRevolution.networking.msg.MsgKeystonePaintC2S
import com.mojang.blaze3d.platform.NativeImage
import com.mojang.blaze3d.systems.RenderSystem
import net.minecraft.ChatFormatting
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen
import net.minecraft.client.renderer.texture.DynamicTexture
import net.minecraft.client.resources.sounds.SimpleSoundInstance
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.network.chat.Component
import net.minecraft.resources.ResourceLocation
import net.minecraft.sounds.SoundEvents
import net.minecraft.world.entity.player.Inventory
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import java.util.Locale
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Unified Hex-slate & cartography Sanctum Console GUI for [RealmKeystoneBlockEntity].
 *
 * Key UX guarantees:
 * - Click-to-imprint virtual slots for the 6 noise channels and sky color (never traps Focuses or Dyes)
 * - Post-Genesis locking with crisp padlock indicators on unchangeable parameters (noise, biomes, sea level, sky)
 * - One-click deposit button from player inventory (and instant Creative Infinite Matter fill)
 * - Paginated material checklist (>8 entries supported via pager buttons and scroll wheel)
 * - Mouse wheel scrolling on sea level (±1 / Shift ±8) and material checklist
 */
class RealmKeystoneScreen(
    menu: RealmKeystoneMenu,
    playerInventory: Inventory,
    title: Component,
) : AbstractContainerScreen<RealmKeystoneMenu>(menu, playerInventory, title) {

    private enum class InventorySupplyState {
        NONE,
        HAS_MATERIALS,
        HAS_INFINITE,
    }

    private var layerMode: PreviewLayerMode = PreviewLayerMode.TERRAIN_BIOME
    private var zoomLevel: Int = 1
    private var panX: Double = 0.0
    private var panZ: Double = 0.0
    private var draggingMap: Boolean = false
    private var lastMouseX: Double = 0.0
    private var lastMouseY: Double = 0.0
    private var materialPage: Int = 0

    // In-GUI NoiseMap painting canvas state
    private var editingChannel: NoiseChannel? = null
    private var paintDeltas: ByteArray = ByteArray(PAINT_GRID_CELLS)
    private var paintMinBlock: Int = 0
    private var paintSpanBlocks: Int = 16
    private var paintSyncSig: String = ""
    private var paintMetaSig: String = ""
    private var pendingPaintPayload: ByteArray? = null
    private var pendingPaintChannel: NoiseChannel? = null
    private var pendingPaintDeadlineMs: Long = 0L
    private val paintUndoStack: ArrayDeque<ByteArray> = ArrayDeque()
    private var brushRadiusCells: Float = 4.5f
    private var activePaintMode: Int = 0 // 0=idle, 1=raise(+), -1=lower(-), 2=erase(toward 0)
    private var lastPaintU: Double = -1.0
    private var lastPaintV: Double = -1.0
    private var strokeMutated: Boolean = false
    private var canvasTexDirty: Boolean = true
    private var canvasTexture: DynamicTexture? = null
    private var canvasTexId: ResourceLocation? = null
    private var lastSanctumBadgeX: Int = 0
    private var lastSanctumBadgeW: Int = 0
    private var lastPhaseBadgeX: Int = 0
    private var lastPhaseBadgeW: Int = 0

    init {
        imageWidth = 356
        imageHeight = 244
    }

    override fun onClose() {
        flushPendingStrokeIfAny()
        super.onClose()
    }

    override fun removed() {
        flushPendingStrokeIfAny()
        releaseCanvasTexture()
        super.removed()
    }

    private fun releaseCanvasTexture() {
        canvasTexId?.let { id ->
            runCatching { Minecraft.getInstance().textureManager.release(id) }
        }
        runCatching { canvasTexture?.close() }
        canvasTexId = null
        canvasTexture = null
    }

    private fun ensureCanvasTexture(): ResourceLocation {
        canvasTexId?.let { return it }
        val img = NativeImage(CANVAS_TEX_SIZE, CANVAS_TEX_SIZE, false)
        val dyn = DynamicTexture(img)
        dyn.setFilter(false, false)
        val id = Minecraft.getInstance().textureManager.register("miehex_keystone_paint_canvas", dyn)
        canvasTexture = dyn
        canvasTexId = id
        canvasTexDirty = true
        return id
    }

    private fun enterPaintChannel(be: RealmKeystoneBlockEntity, channel: NoiseChannel) {
        flushPendingStrokeIfAny()
        editingChannel = channel
        paintUndoStack.clear()
        pendingPaintPayload = null
        pendingPaintChannel = null
        syncWorkingGridFromBlueprint(be, channel, force = true)
    }

    private fun exitPaintMode() {
        flushPendingStrokeIfAny()
        editingChannel = null
        activePaintMode = 0
        paintUndoStack.clear()
        pendingPaintPayload = null
        pendingPaintChannel = null
    }

    private fun syncWorkingGridFromBlueprint(be: RealmKeystoneBlockEntity, channel: NoiseChannel, force: Boolean = false) {
        val map = be.blueprint.channels[channel] ?: return
        val r = be.targetRadius.coerceIn(0, 8)
        val minB = -r * 16
        val spanB = (2 * r + 1) * 16
        val metaSig = "${channel.key}:$minB:$spanB:${map.seed}:${map.wavelength}:${map.octaves}:${be.blueprint.seaLevel}:${be.blueprint.biomeScale.key}"
        val sig = "$metaSig:${map.cacheKey()}"

        if (!force) {
            if (activePaintMode != 0) return
            if (metaSig != paintMetaSig) {
                // Non-paint property changed (wavelength, radius, sea level, biome scale, re-imprinted seed)
                canvasTexDirty = true
            }
            val expected = pendingPaintPayload
            val nowMs = System.currentTimeMillis()
            if (expected != null && pendingPaintChannel == channel && nowMs < pendingPaintDeadlineMs) {
                val serverLayer = map.paintLayer
                val serverMatches = if (expected.isEmpty()) {
                    serverLayer == null || serverLayer.isEmpty()
                } else {
                    serverLayer != null &&
                        serverLayer.minBlock == paintMinBlock &&
                        serverLayer.spanBlocks == paintSpanBlocks &&
                        serverLayer.deltas.contentEquals(expected)
                }
                if (serverMatches) {
                    pendingPaintPayload = null
                    pendingPaintChannel = null
                    paintSyncSig = sig
                    paintMetaSig = metaSig
                    return
                }
                // Wait for server ack instead of overwriting our fresh local stroke/undo/clear with stale S2C data
                if (minB == paintMinBlock && spanB == paintSpanBlocks) {
                    paintMetaSig = metaSig
                    return
                }
            } else if (expected != null && nowMs >= pendingPaintDeadlineMs) {
                pendingPaintPayload = null
                pendingPaintChannel = null
            }
            if (sig == paintSyncSig) return
        }
        paintSyncSig = sig
        paintMetaSig = metaSig
        paintMinBlock = minB
        paintSpanBlocks = spanB
        val existing = map.paintLayer
        val next = ByteArray(PAINT_GRID_CELLS)
        if (existing != null && !existing.isEmpty()) {
            val g = NoisePaintLayer.DEFAULT_GRID_SIZE
            if (existing.gridSize == g && existing.minBlock == minB && existing.spanBlocks == spanB) {
                existing.deltas.copyInto(next)
            } else {
                for (gz in 0 until g) {
                    val wz = minB + (gz.toDouble() / (g - 1)) * spanB
                    for (gx in 0 until g) {
                        val wx = minB + (gx.toDouble() / (g - 1)) * spanB
                        val d = existing.sampleDelta(wx, wz)
                        val b = ((d / NoisePaintLayer.MAX_DELTA) * 127.0).roundToInt().coerceIn(-127, 127)
                        next[gz * g + gx] = b.toByte()
                    }
                }
            }
        }
        paintDeltas = next
        canvasTexDirty = true
    }

    private fun workingNoiseMap(be: RealmKeystoneBlockEntity, channel: NoiseChannel): NoiseMap? {
        val base = be.blueprint.channels[channel] ?: return null
        val layer = NoisePaintLayer(NoisePaintLayer.DEFAULT_GRID_SIZE, paintMinBlock, paintSpanBlocks, paintDeltas)
        return base.withPaintLayer(layer)
    }

    private fun pushUndoSnapshot() {
        if (paintUndoStack.size >= 24) {
            paintUndoStack.removeFirst()
        }
        paintUndoStack.addLast(paintDeltas.copyOf())
    }

    private fun applyBrushDab(u: Double, v: Double, mode: Int, strength: Double = 2.8): Boolean {
        val g = NoisePaintLayer.DEFAULT_GRID_SIZE
        val cx = u.coerceIn(0.0, 1.0) * (g - 1)
        val cz = v.coerceIn(0.0, 1.0) * (g - 1)
        val rad = brushRadiusCells.toDouble()
        val x0 = floor(cx - rad).toInt().coerceIn(0, g - 1)
        val x1 = kotlin.math.ceil(cx + rad).toInt().coerceIn(0, g - 1)
        val z0 = floor(cz - rad).toInt().coerceIn(0, g - 1)
        val z1 = kotlin.math.ceil(cz + rad).toInt().coerceIn(0, g - 1)
        var changed = false
        for (gz in z0..z1) {
            val dz = gz - cz
            for (gx in x0..x1) {
                val dx = gx - cx
                val dist = hypot(dx, dz)
                if (dist >= rad) continue
                val t = 1.0 - dist / rad
                val w = t * t * (3.0 - 2.0 * t)
                val idx = gz * g + gx
                val cur = paintDeltas[idx].toInt()
                val next = when (mode) {
                    1 -> {
                        val headroom = if (cur > 0) 1.0 - 0.55 * (cur / 127.0) else 1.0
                        val delta = (strength * w * headroom).roundToInt().coerceAtLeast(if (w > 0.35) 1 else 0)
                        (cur + delta).coerceIn(-127, 127)
                    }
                    -1 -> {
                        val headroom = if (cur < 0) 1.0 - 0.55 * (-cur / 127.0) else 1.0
                        val delta = (strength * w * headroom).roundToInt().coerceAtLeast(if (w > 0.35) 1 else 0)
                        (cur - delta).coerceIn(-127, 127)
                    }
                    else -> {
                        val pull = (cur * (1.0 - 0.35 * w)).roundToInt()
                        if (kotlin.math.abs(pull) <= 1) 0 else pull
                    }
                }
                if (next != cur) {
                    paintDeltas[idx] = next.toByte()
                    changed = true
                }
            }
        }
        if (changed) {
            strokeMutated = true
            canvasTexDirty = true
        }
        return changed
    }

    private fun paintStrokeLine(u0: Double, v0: Double, u1: Double, v1: Double, mode: Int) {
        val g = NoisePaintLayer.DEFAULT_GRID_SIZE
        val distCells = hypot((u1 - u0) * (g - 1), (v1 - v0) * (g - 1))
        val steps = (distCells / (brushRadiusCells * 0.30).coerceAtLeast(0.5)).roundToInt().coerceIn(1, 32)
        for (s in 1..steps) {
            val t = s.toDouble() / steps.toDouble()
            applyBrushDab(u0 + (u1 - u0) * t, v0 + (v1 - v0) * t, mode, strength = 2.8)
        }
    }

    private fun flushPendingStrokeIfAny() {
        val ch = editingChannel ?: return
        val be = menu.blockEntity ?: return
        if (!strokeMutated || be.isCreated) {
            strokeMutated = false
            return
        }
        strokeMutated = false
        sendPaintToServer(be, ch)
    }

    private fun sendPaintToServer(be: RealmKeystoneBlockEntity, channel: NoiseChannel) {
        val payload = if (paintDeltas.all { it == 0.toByte() }) ByteArray(0) else paintDeltas.copyOf()
        pendingPaintPayload = payload.copyOf()
        pendingPaintChannel = channel
        pendingPaintDeadlineMs = System.currentTimeMillis() + 1500L
        MsgKeystonePaintC2S(
            pos = be.blockPos,
            slot = channel.slot,
            gridSize = NoisePaintLayer.DEFAULT_GRID_SIZE,
            minBlock = paintMinBlock,
            spanBlocks = paintSpanBlocks,
            deltas = payload,
        ).sendToServer()
    }

    private fun playClickSound() {
        minecraft?.soundManager?.play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.0f))
    }

    private fun checkInventorySupply(be: RealmKeystoneBlockEntity, req: RealmKeystoneCost.KeystoneRequirement): InventorySupplyState {
        if (req.isEmpty || be.phase != KeystonePhase.CONFIGURING) return InventorySupplyState.NONE
        val player = minecraft?.player ?: return InventorySupplyState.NONE
        val carried = menu.carried
        if (!carried.isEmpty && carried.item is InfiniteMatterItem) {
            return InventorySupplyState.HAS_INFINITE
        }
        var hasMatching = false
        for (list in listOf(player.inventory.items, player.inventory.offhand)) {
            for (stack in list) {
                if (stack.isEmpty) continue
                if (stack.item is InfiniteMatterItem) return InventorySupplyState.HAS_INFINITE
                if (!hasMatching && be.canAcceptForQuickDeposit(stack)) {
                    hasMatching = true
                }
            }
        }
        return if (hasMatching) InventorySupplyState.HAS_MATERIALS else InventorySupplyState.NONE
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
        guiGraphics.fill(x0 + 6, y0 + 18, x0 + imageWidth - 6, y0 + 19, 0xFF342C52.toInt())
        guiGraphics.fill(x0 + 148, y0 + 19, x0 + 149, y0 + imageHeight - 6, 0xFF342C52.toInt())

        guiGraphics.drawString(font, title, x0 + 10, y0 + 6, 0xF2E8FF, false)

        if (be == null) return
        val bp = be.blueprint
        val req = be.currentRequirement()
        val targetR = be.targetRadius.coerceIn(0, 8)
        val builtR = be.builtRadius

        // Exit paint/inspect mode automatically only if the channel was cleared
        val activeEditCh = editingChannel
        if (activeEditCh != null && !bp.channels.containsKey(activeEditCh)) {
            editingChannel = null
            activePaintMode = 0
        }
        val paintCh = editingChannel
        if (paintCh != null) {
            syncWorkingGridFromBlueprint(be, paintCh)
        }

        // Top-right dual status badges: [Sanctum Boost / Guide Toggle] + [Actual Keystone Phase]
        val isExpanding = be.isCreated && be.targetRadius > be.builtRadius
        val phaseKey = if (isExpanding && be.phase == KeystonePhase.CONFIGURING) {
            "miehex_revolution.keystone.phase.expanding"
        } else {
            "miehex_revolution.keystone.phase.${be.phase.name.lowercase()}"
        }
        val phaseComp = Component.translatable(phaseKey)
        val phaseCol = when (be.phase) {
            KeystonePhase.CONFIGURING -> if (isExpanding) 0x7CE8FF else 0xD8A8FF
            KeystonePhase.INCUBATING -> 0xFFE27A
            KeystonePhase.READY -> 0x7CF59A
            KeystonePhase.OPENING -> 0x90F4FF
            KeystonePhase.OPEN -> 0x62E6FF
        }
        val phaseW = font.width(phaseComp) + 10
        val phaseX = x0 + imageWidth - 8 - phaseW
        lastPhaseBadgeX = phaseX
        lastPhaseBadgeW = phaseW
        guiGraphics.fill(phaseX, y0 + 4, phaseX + phaseW, y0 + 16, 0xFF26203A.toInt())
        guiGraphics.fill(phaseX, y0 + 4, phaseX + 2, y0 + 16, (0xFF shl 24) or phaseCol)
        guiGraphics.drawString(font, phaseComp, phaseX + 5, y0 + 6, phaseCol, false)

        val guideActive = RealmSanctumStructure.isClientVisualizing()
        val sanctumComp = when {
            be.isStructureFormed -> Component.translatable("miehex_revolution.keystone.ui.sanctum_boost")
            guideActive -> Component.translatable("miehex_revolution.keystone.preview.guide_on_short")
            be.matchedStructureCount > 0 -> Component.translatable(
                "miehex_revolution.astrolabe.badge.unformed",
                be.matchedStructureCount,
                RealmSanctumStructure.STRUCTURAL_TOTAL,
            )
            else -> Component.translatable("miehex_revolution.keystone.preview.guide_off_short")
        }
        val sanctumCol = when {
            be.isStructureFormed -> 0xFFE082
            guideActive -> 0x7CE8FF
            be.matchedStructureCount > 0 -> 0xFFB86C
            else -> 0xB8A8DF
        }
        val sanctumW = font.width(sanctumComp) + 10
        val sanctumX = phaseX - 4 - sanctumW
        lastSanctumBadgeX = sanctumX
        lastSanctumBadgeW = sanctumW
        val sanctumHover = !be.isStructureFormed && mouseX in sanctumX until (sanctumX + sanctumW) && mouseY in (y0 + 4) until (y0 + 16)
        guiGraphics.fill(sanctumX, y0 + 4, sanctumX + sanctumW, y0 + 16, if (sanctumHover) 0xFF3E325C.toInt() else 0xFF241E38.toInt())
        guiGraphics.fill(sanctumX, y0 + 4, sanctumX + 2, y0 + 16, (0xFF shl 24) or sanctumCol)
        guiGraphics.drawString(font, sanctumComp, sanctumX + 5, y0 + 6, sanctumCol, false)

        // === Left Column: Cartography Map (or NoiseMap Paint Canvas) + Scale + Sea Level + Sky ===
        drawMapTabs(guiGraphics, x0, y0, be, paintCh, mouseX, mouseY)

        val mapX = x0 + MAP_REL_X
        val mapY = y0 + MAP_REL_Y
        if (paintCh != null) {
            drawPaintBezel(guiGraphics, mapX - 3, mapY - 3, MAP_SIZE + 6, MAP_SIZE + 6, RealmChannelGlyphs.channelAccentRgb(paintCh))
        } else {
            drawMapBezel(guiGraphics, mapX - 3, mapY - 3, MAP_SIZE + 6, MAP_SIZE + 6)
        }

        val drawSize: Int
        val offsetX: Double
        val offsetY: Double
        if (paintCh != null) {
            val working = workingNoiseMap(be, paintCh)
            val texId = ensureCanvasTexture()
            if (working != null && canvasTexDirty) {
                val dyn = canvasTexture
                if (dyn != null && dyn.pixels != null) {
                    NoisePreviewTextureCache.writeNoiseCanvasInto(dyn.pixels!!, bp, paintCh, working, targetR)
                    dyn.upload()
                    canvasTexDirty = false
                }
            }
            drawSize = MAP_SIZE
            offsetX = 0.0
            offsetY = 0.0
            RenderSystem.enableBlend()
            RenderSystem.setShaderColor(1f, 1f, 1f, 1f)
            guiGraphics.blit(texId, mapX, mapY, MAP_SIZE, MAP_SIZE, 0f, 0f, CANVAS_TEX_SIZE, CANVAS_TEX_SIZE, CANVAS_TEX_SIZE, CANVAS_TEX_SIZE)

            // Live brush radius ring under cursor (only when editable)
            if (!be.isCreated && mouseX in mapX until (mapX + MAP_SIZE) && mouseY in mapY until (mapY + MAP_SIZE)) {
                val rPx = (brushRadiusCells / (NoisePaintLayer.DEFAULT_GRID_SIZE - 1).toFloat()) * MAP_SIZE
                guiGraphics.enableScissor(mapX, mapY, mapX + MAP_SIZE, mapY + MAP_SIZE)
                drawBrushRing(guiGraphics, mouseX, mouseY, rPx, activePaintMode)
                guiGraphics.disableScissor()
            }
        } else {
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
            drawSize = MAP_SIZE * zoomLevel
            offsetX = (MAP_SIZE - drawSize) * 0.5 - panX * (drawSize - MAP_SIZE) * 0.5
            offsetY = (MAP_SIZE - drawSize) * 0.5 - panZ * (drawSize - MAP_SIZE) * 0.5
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

            val zoomLabel = "${zoomLevel}×"
            val zw = font.width(zoomLabel) + 6
            guiGraphics.fill(mapX + MAP_SIZE - zw - 2, mapY + 2, mapX + MAP_SIZE - 2, mapY + 13, 0xCC161322.toInt())
            guiGraphics.drawString(font, zoomLabel, mapX + MAP_SIZE - zw + 1, mapY + 4, 0xE6D8FF, false)

            // Cold-start Void mode prompt banner: one-click generates Height terrain so sealed spirits are never wasted by accident
            if (bp.isVoid && !be.isCreated) {
                val hintY = mapY + MAP_SIZE - 14
                val hintHovered = mouseX in (mapX + 3) until (mapX + MAP_SIZE - 3) && mouseY in hintY until (mapY + MAP_SIZE - 2)
                guiGraphics.fill(
                    mapX + 3,
                    hintY,
                    mapX + MAP_SIZE - 3,
                    mapY + MAP_SIZE - 2,
                    if (hintHovered) 0xEE352958.toInt() else 0xCC171326.toInt(),
                )
                val hintStr = font.plainSubstrByWidth(
                    Component.translatable("miehex_revolution.keystone.ui.void_generate_hint").string,
                    MAP_SIZE - 10,
                )
                val hw = font.width(hintStr)
                guiGraphics.drawString(
                    font,
                    hintStr,
                    mapX + (MAP_SIZE - hw) / 2,
                    hintY + 2,
                    if (hintHovered) 0xFFF29A else 0xD8C8FF,
                    false,
                )
            }
        }

        drawMapStatusStrip(guiGraphics, x0, y0, be, bp, paintCh, offsetX, offsetY, drawSize, mouseX, mouseY)
        drawLeftParameterControls(guiGraphics, x0, y0, be, bp, mouseX, mouseY)

        // === Right Column: Virtual Noise Imprint Slots, Biome Spirits, Supply & Genesis, Player Inv ===
        val noiseLabel = Component.translatable("miehex_revolution.astrolabe.ui.noise_slots")
        guiGraphics.drawString(font, noiseLabel, x0 + 158, y0 + 20, 0xD8B4FE, false)
        val boundCount = bp.mountedCount()
        val boundText = "$boundCount/6"
        val boundX = x0 + 266 - font.width(boundText)
        if (be.isCreated) {
            RealmChannelGlyphs.drawLockIcon(guiGraphics, boundX - 10, y0 + 21)
        }
        guiGraphics.drawString(font, boundText, boundX, y0 + 20, 0x9C90BC, false)

        val carryingNoise = !be.isCreated && RealmItemHelpers.extractNoiseMap(menu.carried) != null
        for (i in 0 until 6) {
            val sx = x0 + 160 + i * 18
            val sy = y0 + 30
            val channel = NoiseChannel.fromSlot(i) ?: continue
            val bound = bp.channels.containsKey(channel)
            val isEditing = paintCh == channel
            val hovered = mouseX in sx until (sx + 16) && mouseY in sy until (sy + 16)
            drawSlotFrame(
                guiGraphics,
                sx,
                sy,
                locked = be.isCreated,
                highlight = isEditing || (hovered && carryingNoise),
                accentRgb = if (bound) RealmChannelGlyphs.channelAccentRgb(channel) else null,
            )
            if (isEditing) {
                guiGraphics.fill(sx, sy, sx + 16, sy + 16, 0x28FFE699)
            }
            RealmChannelGlyphs.drawChannelIcon(guiGraphics, channel, sx + 3, sy + 3, active = bound)
            if (bound && bp.channels[channel]?.paintLayer != null) {
                guiGraphics.fill(sx + 12, sy + 1, sx + 15, sy + 4, 0xFFFFE078.toInt())
            }
            if (!be.isCreated && hovered) {
                guiGraphics.fill(sx, sy, sx + 16, sy + 16, 0x26FFFFFF)
            }
        }

        drawBiomeScaleSelector(guiGraphics, x0 + 272, y0 + 30, be, bp, mouseX, mouseY)

        // 2. Biome Spirit Slots (menu 0..5)
        val biomeLabel = Component.translatable("miehex_revolution.astrolabe.ui.biome_slots")
        guiGraphics.drawString(font, biomeLabel, x0 + 158, y0 + 50, 0x9CE8A6, false)
        val biomeCountText = if (be.isCreated) {
            "${bp.biomes.size}"
        } else {
            val slotted = be.slottedBiomeCount()
            val extra = be.extraBiomeCount()
            if (extra > 0) "$slotted/6+$extra" else "$slotted/6"
        }
        val biomeCountX = x0 + 266 - font.width(biomeCountText)
        if (be.isCreated) {
            RealmChannelGlyphs.drawLockIcon(guiGraphics, biomeCountX - 10, y0 + 51)
        }
        guiGraphics.drawString(font, biomeCountText, biomeCountX, y0 + 50, 0x8CB896, false)

        for (i in 0 until 6) {
            val sx = x0 + 160 + i * 18
            val sy = y0 + 60
            val sealedEntry = if (be.isCreated) bp.biomes.getOrNull(i) else null
            val accent = sealedEntry?.let { BiomeSpiritClientVisuals.resolveColors(it.spirit).surfaceRgb }
            drawSlotFrame(guiGraphics, sx, sy, locked = be.isCreated && sealedEntry == null, accentRgb = accent)
            if (be.isCreated && menu.getSlot(RealmKeystoneMenu.MENU_BIOME_START + i).item.isEmpty) {
                if (sealedEntry != null) {
                    guiGraphics.renderItem(BiomeSpiritItem.createStackFromSpec(sealedEntry.spirit), sx, sy)
                } else {
                    RealmChannelGlyphs.drawLockIcon(guiGraphics, sx + 4, sy + 4, dimmed = true)
                }
            }
        }

        drawBiomeSummaryPill(guiGraphics, x0 + 272, y0 + 59, 76, 18, bp)

        // 3. Unified Supply & Genesis Panel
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

    private fun drawMapTabs(
        guiGraphics: GuiGraphics,
        x0: Int,
        y0: Int,
        be: RealmKeystoneBlockEntity,
        paintCh: NoiseChannel?,
        mouseX: Int,
        mouseY: Int,
    ) {
        val ty = y0 + 21
        val rightEdge = x0 + MAP_REL_X + MAP_SIZE + 3
        if (paintCh != null) {
            // Dedicated Noise Canvas header: [←] [Channel Badge] ... [🎲] [~] [Undo] [×] (zero overlap in any locale)
            drawIconToggleBtn(guiGraphics, x0 + 10, ty, 14, 11, mouseX, mouseY, enabled = true, active = false) { ix, iy ->
                RealmChannelGlyphs.drawBackIcon(guiGraphics, ix + 3, iy + 2, enabled = true)
            }
            val accent = RealmChannelGlyphs.channelAccentRgb(paintCh)
            val chLabel = RealmChannelGlyphs.shortName(paintCh)
            val chipX = x0 + 25
            val btnW = 13
            val b4X = rightEdge - btnW
            val b3X = b4X - btnW - 1
            val b2X = b3X - btnW - 1
            val b1X = b2X - btnW - 1
            val chipMaxW = (b1X - chipX - 2).coerceAtLeast(22)
            val clipped = font.plainSubstrByWidth(chLabel.string, chipMaxW - 6)
            val chipW = (font.width(clipped) + 6).coerceAtMost(chipMaxW)
            guiGraphics.fill(chipX, ty, chipX + chipW, ty + 11, (0xFF shl 24) or accent)
            guiGraphics.fill(chipX + 1, ty + 1, chipX + chipW - 1, ty + 10, 0xFF221C36.toInt())
            guiGraphics.drawString(font, clipped, chipX + 3, ty + 2, accent, false)

            val canUndo = !be.isCreated && paintUndoStack.isNotEmpty()
            val canClear = !be.isCreated && paintDeltas.any { it != 0.toByte() }
            drawIconToggleBtn(guiGraphics, b1X, ty, btnW, 11, mouseX, mouseY, enabled = !be.isCreated, active = false) { ix, iy ->
                RealmChannelGlyphs.drawDiceIcon(guiGraphics, ix + 3, iy + 2, enabled = !be.isCreated)
            }
            drawIconToggleBtn(guiGraphics, b2X, ty, btnW, 11, mouseX, mouseY, enabled = !be.isCreated, active = false) { ix, iy ->
                RealmChannelGlyphs.drawWaveIcon(guiGraphics, ix + 3, iy + 2, enabled = !be.isCreated)
            }
            drawIconToggleBtn(guiGraphics, b3X, ty, btnW, 11, mouseX, mouseY, enabled = canUndo, active = false) { ix, iy ->
                RealmChannelGlyphs.drawUndoIcon(guiGraphics, ix + 3, iy + 2, enabled = canUndo)
            }
            drawIconToggleBtn(guiGraphics, b4X, ty, btnW, 11, mouseX, mouseY, enabled = canClear, active = false) { ix, iy ->
                RealmChannelGlyphs.drawClearCanvasIcon(guiGraphics, ix + 3, iy + 2, enabled = canClear)
            }
            return
        }

        val tabs = listOf(
            PreviewLayerMode.TERRAIN_BIOME to "miehex_revolution.keystone.preview.tab.terrain",
            PreviewLayerMode.ELEVATION to "miehex_revolution.keystone.preview.tab.elevation",
            PreviewLayerMode.BIOME_ZONES to "miehex_revolution.keystone.preview.tab.biomes",
        )
        var tx = x0 + 10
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

        val resetW = 16
        val stepW = 13
        val resetX = rightEdge - resetW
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
        paintCh: NoiseChannel?,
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
        if (paintCh != null) {
            val chName = RealmChannelGlyphs.shortName(paintCh).string
            val working = workingNoiseMap(be, paintCh)
            val text = if (working != null && mouseX in mapX until (mapX + MAP_SIZE) && mouseY in mapY until (mapY + MAP_SIZE)) {
                val u = ((mouseX - mapX) / MAP_SIZE.toDouble()).coerceIn(0.0, 0.9999)
                val v = ((mouseY - mapY) / MAP_SIZE.toDouble()).coerceIn(0.0, 0.9999)
                val wx = floor(paintMinBlock + u * paintSpanBlocks).toInt()
                val wz = floor(paintMinBlock + v * paintSpanBlocks).toInt()
                if (paintCh == NoiseChannel.HEIGHT) {
                    val y = working.sampleForChannel(wx.toDouble(), wz.toDouble(), NoiseChannel.HEIGHT).roundToInt()
                    "$chName ($wx,$wz) Y=$y"
                } else {
                    val wlScale = bp.climateWavelengthScaleFor(working)
                    val nv = working.sampleNormalized(wx.toDouble(), wz.toDouble(), paintCh, wlScale)
                    String.format(Locale.ROOT, "%s (%d,%d) %+.2f", chName, wx, wz, nv)
                }
            } else if (!be.isCreated) {
                Component.translatable("miehex_revolution.keystone.paint.hint").string
            } else {
                val wl = working?.wavelength?.roundToInt() ?: paintCh.defaultWavelength.roundToInt()
                "$chName λ$wl"
            }
            val clipped = font.plainSubstrByWidth(text, sw - 4)
            guiGraphics.drawString(font, clipped, sx + 2, sy + 2, RealmChannelGlyphs.channelAccentRgb(paintCh), false)
            return
        }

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
            val idleKey = if (zoomLevel > 1) {
                "miehex_revolution.keystone.map.pan_hint"
            } else {
                "miehex_revolution.keystone.map.scroll_hint"
            }
            val clipped = font.plainSubstrByWidth(Component.translatable(idleKey).string, sw - 4)
            guiGraphics.drawString(font, clipped, sx + 2, sy + 2, 0x7E769A, false)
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

        // Row 1 (y0 + 182): Scale [-] [ N 区块 (S×S) ] [+]
        val rY = y0 + 182
        drawActionBtn(guiGraphics, x0 + 10, rY, 14, 12, "-", mouseX, mouseY, enabled = canAdjustRadius && be.targetRadius > minR)
        val rText = Component.translatable("miehex_revolution.astrolabe.ui.radius_val", chunks, side, side)
        val rTw = font.width(rText)
        guiGraphics.fill(x0 + 25, rY, x0 + 127, rY + 12, 0xFF141120.toInt())
        guiGraphics.drawString(font, rText, x0 + 25 + (102 - rTw) / 2, rY + 2, 0x9AD8FF, false)
        drawActionBtn(guiGraphics, x0 + 128, rY, 14, 12, "+", mouseX, mouseY, enabled = canAdjustRadius && be.targetRadius < maxR)

        // Row 2 (y0 + 197): Sea Level [-8] [-] [ Y=63 / — ] [+] [+8] [water-drop icon]
        val sY = y0 + 197
        val seaUnlocked = !be.isCreated
        val isDry = bp.seaLevel <= -64
        drawActionBtn(guiGraphics, x0 + 10, sY, 16, 12, "-8", mouseX, mouseY, enabled = seaUnlocked && !isDry)
        drawActionBtn(guiGraphics, x0 + 27, sY, 12, 12, "-", mouseX, mouseY, enabled = seaUnlocked && !isDry)
        val seaText = if (isDry) "—" else "Y=${bp.seaLevel}"
        guiGraphics.fill(x0 + 40, sY, x0 + 96, sY + 12, 0xFF141120.toInt())
        if (!seaUnlocked) {
            RealmChannelGlyphs.drawLockIcon(guiGraphics, x0 + 43, sY + 2)
            val tw = font.width(seaText)
            guiGraphics.drawString(font, seaText, x0 + 52 + (42 - tw) / 2, sY + 2, 0x7A7492, false)
        } else {
            val tw = font.width(seaText)
            guiGraphics.drawString(font, seaText, x0 + 40 + (56 - tw) / 2, sY + 2, if (isDry) 0x7E7896 else 0xA8E0FF, false)
        }
        drawActionBtn(guiGraphics, x0 + 97, sY, 12, 12, "+", mouseX, mouseY, enabled = seaUnlocked && bp.seaLevel < 319)
        drawActionBtn(guiGraphics, x0 + 110, sY, 15, 12, "+8", mouseX, mouseY, enabled = seaUnlocked && bp.seaLevel < 319)
        drawIconToggleBtn(
            guiGraphics,
            x0 + 126,
            sY,
            16,
            12,
            mouseX,
            mouseY,
            enabled = seaUnlocked,
            active = !isDry,
        ) { ix, iy ->
            RealmChannelGlyphs.drawSeaToggleIcon(guiGraphics, ix + 4, iy + 2, wet = !isDry, enabled = seaUnlocked)
        }

        // Row 3 (y0 + 212..238): Unified Atmosphere & Time Panel (Swatch + Preset Selector + Chrono & Sky Virtual Slots)
        val aX = x0 + 10
        val aY = y0 + 212
        val aW = 132
        val aH = 26
        guiGraphics.fill(aX, aY, aX + aW, aY + aH, 0xFF342C52.toInt())
        guiGraphics.fill(aX + 1, aY + 1, aX + aW - 1, aY + aH - 1, 0xFF161324.toInt())

        RealmChannelGlyphs.drawSkySwatchBar(
            guiGraphics,
            aX + 3,
            aY + 3,
            86,
            7,
            bp.effectiveSkyColors(),
            be.primaryAccentRgb(),
        )

        val kY = aY + 12
        val skyUnlocked = !be.isCreated
        drawActionBtn(guiGraphics, aX + 3, kY, 12, 12, "<", mouseX, mouseY, enabled = skyUnlocked)
        val skyKey = bp.skyPreset?.key ?: if (bp.isVoid) "twilight" else "day"
        val skyComp = Component.translatable("miehex_revolution.keystone.sky.$skyKey")
        guiGraphics.fill(aX + 16, kY, aX + 76, kY + 12, 0xFF110E1C.toInt())
        if (!skyUnlocked) {
            RealmChannelGlyphs.drawLockIcon(guiGraphics, aX + 18, kY + 2)
            val clippedSky = font.plainSubstrByWidth(skyComp.string, 46)
            val kTw = font.width(clippedSky)
            guiGraphics.drawString(font, clippedSky, aX + 27 + (47 - kTw) / 2, kY + 2, 0x7A7492, false)
        } else {
            val clippedSky = font.plainSubstrByWidth(skyComp.string, 56)
            val kTw = font.width(clippedSky)
            guiGraphics.drawString(font, clippedSky, aX + 16 + (60 - kTw) / 2, kY + 2, 0xE6D8FF, false)
        }
        drawActionBtn(guiGraphics, aX + 77, kY, 12, 12, ">", mouseX, mouseY, enabled = skyUnlocked)

        // Two matching 16×16 virtual imprint slots side-by-side: [Chrono Dial] [Sky Pigment]
        val isFixedSky = bp.skyPreset == RealmSkyPreset.END || bp.skyPreset == RealmSkyPreset.NETHER
        val chronoSlotX = x0 + CHRONO_SLOT_REL_X
        val chronoSlotY = y0 + ATMOS_SLOT_REL_Y
        val chronoUnlocked = !be.isCreated && !isFixedSky
        val carryingChrono = chronoUnlocked && !menu.carried.isEmpty && menu.carried.item is ChronoDialItem
        val chronoHovered = mouseX in chronoSlotX until (chronoSlotX + 16) && mouseY in chronoSlotY until (chronoSlotY + 16)
        val chronoAccent = when {
            isFixedSky -> null
            bp.dayCycleTicks <= 0L -> 0x7B88B4
            bp.dayCycleTicks == RealmBlueprint.DEFAULT_DAY_CYCLE_TICKS -> 0xC89B42
            else -> 0xFFE066
        }
        drawSlotFrame(
            guiGraphics,
            chronoSlotX,
            chronoSlotY,
            locked = be.isCreated || isFixedSky,
            highlight = chronoHovered && carryingChrono,
            accentRgb = chronoAccent,
        )
        RealmChannelGlyphs.drawChronoSlotIcon(guiGraphics, chronoSlotX + 3, chronoSlotY + 3, bp.dayCycleTicks, isFixedSky)
        if (be.isCreated) {
            RealmChannelGlyphs.drawLockIcon(guiGraphics, chronoSlotX + 8, chronoSlotY + 8, dimmed = true)
        } else if (chronoUnlocked && chronoHovered) {
            guiGraphics.fill(chronoSlotX, chronoSlotY, chronoSlotX + 16, chronoSlotY + 16, 0x26FFFFFF)
        }

        val skySlotX = x0 + SKY_SLOT_REL_X
        val skySlotY = y0 + ATMOS_SLOT_REL_Y
        val carryingSky = skyUnlocked && RealmItemHelpers.extractSkyColorsRgb(menu.carried).isNotEmpty()
        val skyHovered = mouseX in skySlotX until (skySlotX + 16) && mouseY in skySlotY until (skySlotY + 16)
        drawSlotFrame(
            guiGraphics,
            skySlotX,
            skySlotY,
            locked = be.isCreated,
            highlight = skyHovered && carryingSky,
            accentRgb = bp.customSkyRgb,
        )
        RealmChannelGlyphs.drawSkySlotIcon(guiGraphics, skySlotX + 3, skySlotY + 3, activeRgb = bp.customSkyRgb)
        if (be.isCreated) {
            RealmChannelGlyphs.drawLockIcon(guiGraphics, skySlotX + 8, skySlotY + 8, dimmed = true)
        } else if (skyHovered) {
            guiGraphics.fill(skySlotX, skySlotY, skySlotX + 16, skySlotY + 16, 0x26FFFFFF)
        }
    }

    private fun drawBiomeScaleSelector(
        guiGraphics: GuiGraphics,
        x: Int,
        y: Int,
        be: RealmKeystoneBlockEntity,
        bp: RealmBlueprint,
        mouseX: Int,
        mouseY: Int,
    ) {
        val enabled = !be.isCreated
        val btnW = 24
        val btnH = 16
        val gap = 2
        for (i in RealmBiomeScale.entries.indices) {
            val scale = RealmBiomeScale.entries[i]
            val bx = x + i * (btnW + gap)
            val active = bp.biomeScale == scale
            drawIconToggleBtn(guiGraphics, bx, y, btnW, btnH, mouseX, mouseY, enabled = enabled, active = active) { ix, iy ->
                RealmChannelGlyphs.drawBiomeScaleIcon(guiGraphics, scale, ix + (btnW - 8) / 2, iy + (btnH - 8) / 2, active, enabled)
            }
        }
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
        if (be.isCreated && req.isEmpty && be.phase == KeystonePhase.OPEN) {
            drawOpenRealmDossier(guiGraphics, x, y, w, h, be, mouseX, mouseY)
            return
        }

        guiGraphics.fill(x, y, x + w, y + h, 0xFF433868.toInt())
        guiGraphics.fill(x + 1, y + 1, x + w - 1, y + h - 1, 0xFF151222.toInt())

        val feederActive = !req.isEmpty && be.phase == KeystonePhase.CONFIGURING
        drawSlotFrame(guiGraphics, x + 5, y + 5, highlight = feederActive)
        if (menu.getSlot(RealmKeystoneMenu.MENU_FEEDER_SLOT).item.isEmpty) {
            RealmChannelGlyphs.drawFeederIcon(guiGraphics, x + 8, y + 8, highlight = feederActive)
        }

        val barX = x + 26
        val barW = w - 31
        val mediaY = y + 4
        if (!req.isEmpty) {
            guiGraphics.pose().pushPose()
            guiGraphics.pose().translate((barX - 1).toFloat(), (mediaY - 1).toFloat(), 0f)
            guiGraphics.pose().scale(0.68f, 0.68f, 1f)
            guiGraphics.renderItem(ItemStack(HexItems.AMETHYST_DUST), 0, 0)
            guiGraphics.pose().popPose()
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

            val progY = y + 15
            val pct = (be.overallProgress(req) * 100f).toInt().coerceIn(0, 100)
            val pctStr = "$pct%"
            val pctW = font.width(pctStr)
            val trackW = (barW - pctW - 4).coerceAtLeast(40)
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

        guiGraphics.fill(x + 4, y + 25, x + w - 4, y + 26, 0xFF2D2548.toInt())

        if (!req.isEmpty) {
            val entries = req.materials.entries.toList()
            val needsPager = entries.size > 8
            val pageSize = if (needsPager) 7 else 8
            val totalPages = if (needsPager) ((entries.size + pageSize - 1) / pageSize).coerceAtLeast(1) else 1
            materialPage = materialPage.coerceIn(0, totalPages - 1)
            val startIdx = materialPage * pageSize
            val endIdx = (startIdx + pageSize).coerceAtMost(entries.size)
            for (slotIdx in 0 until (endIdx - startIdx)) {
                val (blockId, needed) = entries[startIdx + slotIdx]
                val col = slotIdx % 4
                val row = slotIdx / 4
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

            if (needsPager) {
                val cellX = x + 5 + 3 * 46
                val pY = y + 45
                val pageText = "${materialPage + 1}/$totalPages"
                val ptW = font.width(pageText)
                val prevX = cellX
                val nextX = cellX + 34
                val textX = prevX + 10 + ((nextX - (prevX + 10)) - ptW) / 2
                drawActionBtn(guiGraphics, prevX, pY, 10, 10, "<", mouseX, mouseY, enabled = materialPage > 0)
                guiGraphics.drawString(font, pageText, textX, pY + 1, 0xB8A8DF, false)
                drawActionBtn(guiGraphics, nextX, pY, 10, 10, ">", mouseX, mouseY, enabled = materialPage < totalPages - 1)
            }
        }

        // Bottom Primary Status / Deposit Bar (diegetic only — no metagame Genesis button)
        val bX = x + 4
        val bY = y + 59
        val bW = w - 8
        val bH = 14
        val hovered = mouseX in bX until (bX + bW) && mouseY in bY until (bY + bH)
        when {
            be.phase == KeystonePhase.READY -> {
                val label = Component.translatable("miehex_revolution.keystone.ui.btn_ready_cast")
                val border = if (hovered) 0xFFFFE680.toInt() else 0xFFB89238.toInt()
                val bg = if (hovered) 0xFF3A2F4F.toInt() else 0xFF28213A.toInt()
                guiGraphics.fill(bX, bY, bX + bW, bY + bH, border)
                guiGraphics.fill(bX + 1, bY + 1, bX + bW - 1, bY + bH - 1, bg)
                val clipped = font.plainSubstrByWidth(label.string, bW - 6)
                val tw = font.width(clipped)
                guiGraphics.drawString(font, clipped, bX + (bW - tw) / 2, bY + 3, 0xFFE680, false)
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
                guiGraphics.fill(bX, bY, bX + bW, bY + bH, 0xFF131926.toInt())
                val tw = font.width(label)
                guiGraphics.drawString(font, label, bX + (bW - tw) / 2, bY + 3, 0x62C8DF, false)
            }
            else -> {
                when (checkInventorySupply(be, req)) {
                    InventorySupplyState.HAS_INFINITE -> {
                        val label = Component.translatable("miehex_revolution.keystone.ui.btn_infinite")
                        val border = if (hovered) 0xFFFFEB99.toInt() else 0xFFD9A640.toInt()
                        val bg = if (hovered) 0xFF533C7A.toInt() else 0xFF382757.toInt()
                        guiGraphics.fill(bX, bY, bX + bW, bY + bH, border)
                        guiGraphics.fill(bX + 1, bY + 1, bX + bW - 1, bY + bH - 1, bg)
                        val tw = font.width(label)
                        guiGraphics.drawString(font, label, bX + (bW - tw) / 2, bY + 3, 0xFFF29A, false)
                    }
                    InventorySupplyState.HAS_MATERIALS -> {
                        val label = Component.translatable("miehex_revolution.keystone.ui.btn_deposit")
                        val border = if (hovered) 0xFFC8A6FF.toInt() else 0xFF7D5EC2.toInt()
                        val bg = if (hovered) 0xFF42336B.toInt() else 0xFF2B224A.toInt()
                        guiGraphics.fill(bX, bY, bX + bW, bY + bH, border)
                        guiGraphics.fill(bX + 1, bY + 1, bX + bW - 1, bY + bH - 1, bg)
                        val tw = font.width(label)
                        guiGraphics.drawString(font, label, bX + (bW - tw) / 2, bY + 3, 0xEFE4FF, false)
                    }
                    InventorySupplyState.NONE -> {
                        val label = Component.translatable("miehex_revolution.astrolabe.ui.btn_supplying")
                        guiGraphics.fill(bX, bY, bX + bW, bY + bH, 0xFF141120.toInt())
                        val tw = font.width(label)
                        guiGraphics.drawString(font, label, bX + (bW - tw) / 2, bY + 3, 0x6F6888, false)
                    }
                }
            }
        }
    }

    private fun renderCustomTooltips(guiGraphics: GuiGraphics, mouseX: Int, mouseY: Int) {
        val be = menu.blockEntity ?: return
        val x0 = leftPos
        val y0 = topPos
        val bp = be.blueprint
        val req = be.currentRequirement()

        val carryingItem = !menu.carried.isEmpty

        // 0. Top-right Sanctum & Phase Badges
        if (!carryingItem && mouseY in (y0 + 4) until (y0 + 16)) {
            if (mouseX in lastSanctumBadgeX until (lastSanctumBadgeX + lastSanctumBadgeW)) {
                val lines = ArrayList<Component>(3)
                if (be.isStructureFormed) {
                    lines.add(Component.translatable("miehex_revolution.keystone.lens.sanctum_formed").withStyle(ChatFormatting.GOLD))
                } else {
                    val level = minecraft?.level
                    val res = if (level != null) RealmSanctumStructure.validate(level, be.blockPos) else null
                    if (res != null && res.matchedStructuralCount > 0) {
                        lines.add(
                            Component.translatable(
                                "miehex_revolution.astrolabe.incomplete",
                                res.matchedStructuralCount,
                                res.totalStructuralCount,
                                res.firstMissingName ?: Component.empty(),
                            ).withStyle(ChatFormatting.YELLOW),
                        )
                    } else {
                        lines.add(Component.translatable("miehex_revolution.keystone.tip.sanctum_optional").withStyle(ChatFormatting.LIGHT_PURPLE))
                    }
                    lines.add(Component.translatable("miehex_revolution.keystone.tip.sanctum_formed").withStyle(ChatFormatting.GRAY))
                    if (dev.architectury.platform.Platform.isModLoaded("patchouli")) {
                        lines.add(Component.translatable("miehex_revolution.keystone.tip.toggle_guide").withStyle(ChatFormatting.AQUA))
                    }
                }
                guiGraphics.renderComponentTooltip(font, lines, mouseX, mouseY)
                return
            }
        }

        // 1. Virtual Noise Channel Imprint / Generate / Paint Slot Tooltips
        val carryingNoise = !be.isCreated && RealmItemHelpers.extractNoiseMap(menu.carried) != null
        for (i in 0 until 6) {
            val sx = x0 + 160 + i * 18
            val sy = y0 + 30
            if (mouseX in sx until (sx + 16) && mouseY in sy until (sy + 16)) {
                val channel = NoiseChannel.fromSlot(i) ?: break
                val map = bp.channels[channel]
                val header = if (map != null) {
                    RealmChannelGlyphs.shortName(channel).copy()
                        .append(Component.literal(" · λ${map.wavelength.roundToInt()}").withStyle(ChatFormatting.GRAY))
                } else {
                    RealmChannelGlyphs.shortName(channel).copy()
                }
                val actionLine = when {
                    be.isCreated && map != null ->
                        Component.translatable("miehex_revolution.keystone.tip.noise_inspect_locked").withStyle(ChatFormatting.DARK_GRAY)
                    be.isCreated ->
                        Component.translatable("miehex_revolution.keystone.tip.locked").withStyle(ChatFormatting.DARK_GRAY)
                    carryingNoise ->
                        Component.translatable("miehex_revolution.keystone.tip.imprint_noise").withStyle(ChatFormatting.GOLD)
                    map != null ->
                        Component.translatable("miehex_revolution.keystone.tip.noise_paint_or_clear").withStyle(ChatFormatting.AQUA)
                    else ->
                        Component.translatable("miehex_revolution.keystone.tip.noise_generate_or_imprint").withStyle(ChatFormatting.GRAY)
                }
                guiGraphics.renderComponentTooltip(font, listOf(header, actionLine), mouseX, mouseY)
                return
            }
        }

        // 2. Virtual Chrono Cycle & Sky Color Imprint Slot Tooltips
        val chronoSlotX = x0 + CHRONO_SLOT_REL_X
        val chronoSlotY = y0 + ATMOS_SLOT_REL_Y
        if (mouseX in chronoSlotX until (chronoSlotX + 16) && mouseY in chronoSlotY until (chronoSlotY + 16)) {
            val isFixedSky = bp.skyPreset == RealmSkyPreset.END || bp.skyPreset == RealmSkyPreset.NETHER
            val primary = if (isFixedSky) {
                Component.translatable("miehex_revolution.chrono.frozen")
            } else {
                ChronoDialItem.formatCycleLabel(bp.dayCycleTicks)
            }
            val lines = if (!be.isCreated && !isFixedSky) {
                listOf(
                    primary,
                    Component.translatable("miehex_revolution.keystone.tip.chrono_hint").withStyle(ChatFormatting.GRAY),
                )
            } else {
                listOf(primary)
            }
            guiGraphics.renderComponentTooltip(font, lines, mouseX, mouseY)
            return
        }

        val skySlotX = x0 + SKY_SLOT_REL_X
        val skySlotY = y0 + ATMOS_SLOT_REL_Y
        if (mouseX in skySlotX until (skySlotX + 16) && mouseY in skySlotY until (skySlotY + 16)) {
            val cols = bp.effectiveSkyColors()
            val primary: Component = if (cols.isNotEmpty()) {
                Component.translatable(
                    "miehex_revolution.astrolabe.tip.sky_rgb",
                    cols.joinToString(" ") { String.format("#%06X", it and 0xFFFFFF) },
                )
            } else {
                Component.translatable("miehex_revolution.astrolabe.ui.sky_slot")
            }
            val lines = if (!be.isCreated) {
                listOf(
                    primary,
                    Component.translatable("miehex_revolution.keystone.tip.sky_hint").withStyle(ChatFormatting.GRAY),
                )
            } else {
                listOf(primary)
            }
            guiGraphics.renderComponentTooltip(font, lines, mouseX, mouseY)
            return
        }

        if (carryingItem) return

        // 3. Map Header Toolbar & Paint Canvas Toolbar Tooltips (Map itself uses dedicated bottom strip — zero occlusion!)
        val ty = y0 + 21
        if (mouseY in ty until (ty + 11)) {
            val rightEdge = x0 + MAP_REL_X + MAP_SIZE + 3
            val activeCh = editingChannel
            if (activeCh != null) {
                if (mouseX in (x0 + 10) until (x0 + 24)) {
                    guiGraphics.renderTooltip(font, Component.translatable("miehex_revolution.keystone.tip.canvas_back"), mouseX, mouseY)
                    return
                }
                val btnW = 13
                val b4X = rightEdge - btnW
                val b3X = b4X - btnW - 1
                val b2X = b3X - btnW - 1
                val b1X = b2X - btnW - 1
                val tipKey = when (mouseX) {
                    in b1X until (b1X + btnW) -> "miehex_revolution.keystone.tip.canvas_reroll"
                    in b2X until (b2X + btnW) -> "miehex_revolution.keystone.tip.canvas_wavelength"
                    in b3X until (b3X + btnW) -> "miehex_revolution.keystone.tip.canvas_undo"
                    in b4X until (b4X + btnW) -> "miehex_revolution.keystone.tip.canvas_clear"
                    else -> null
                }
                if (tipKey != null) {
                    guiGraphics.renderTooltip(font, Component.translatable(tipKey), mouseX, mouseY)
                    return
                }
            } else {
                val resetW = 16
                val stepW = 13
                val resetX = rightEdge - resetW
                val plusX = resetX - stepW - 1
                val minusX = plusX - stepW - 1
                val tipKey = when (mouseX) {
                    in minusX until (minusX + stepW) -> "miehex_revolution.keystone.tip.zoom_out"
                    in plusX until (plusX + stepW) -> "miehex_revolution.keystone.tip.zoom_in"
                    in resetX until (resetX + resetW) -> "miehex_revolution.keystone.tip.zoom_reset"
                    else -> null
                }
                if (tipKey != null) {
                    guiGraphics.renderTooltip(font, Component.translatable(tipKey), mouseX, mouseY)
                    return
                }
            }
        }

        // 3B. Left Parameter Controls Tooltips (Scale, Sea Level, Ocean Toggle)
        if (mouseX in (x0 + 10) until (x0 + 142)) {
            if (mouseY in (y0 + 182) until (y0 + 194)) {
                val blocksAcross = (2 * be.targetRadius + 1) * 16
                val lines = ArrayList<Component>(2)
                lines.add(Component.translatable("miehex_revolution.keystone.tip.radius_blocks", blocksAcross, blocksAcross))
                if (!be.isStructureFormed) {
                    lines.add(Component.translatable("miehex_revolution.keystone.tip.radius_sanctum_cap").withStyle(ChatFormatting.GRAY))
                }
                guiGraphics.renderComponentTooltip(font, lines, mouseX, mouseY)
                return
            }
            if (!be.isCreated && mouseY in (y0 + 197) until (y0 + 209)) {
                if (mouseX in (x0 + 126) until (x0 + 142)) {
                    guiGraphics.renderTooltip(font, Component.translatable("miehex_revolution.keystone.tip.sea_toggle"), mouseX, mouseY)
                    return
                }
                if (mouseX in (x0 + 40) until (x0 + 96)) {
                    guiGraphics.renderTooltip(font, Component.translatable("miehex_revolution.keystone.tip.sea_scroll"), mouseX, mouseY)
                    return
                }
            }
        }

        // 4. Biome Scale Selector Tooltips
        if (!be.isCreated && mouseY in (y0 + 30) until (y0 + 46)) {
            for (i in RealmBiomeScale.entries.indices) {
                val bx = x0 + 272 + i * 26
                if (mouseX in bx until (bx + 24)) {
                    val scale = RealmBiomeScale.entries[i]
                    val scaleWord = Component.translatable("miehex_revolution.keystone.biome_scale.${scale.key}")
                    guiGraphics.renderTooltip(
                        font,
                        Component.translatable("miehex_revolution.keystone.tip.biome_scale", scaleWord),
                        mouseX,
                        mouseY,
                    )
                    return
                }
            }
        }

        // 5. Empty Physical Slot Tooltips (single-word name only; silent when locked)
        val hoveredSlot = hoveredSlot
        if (hoveredSlot != null && !hoveredSlot.hasItem() && hoveredSlot.index < RealmKeystoneMenu.MENU_CONTAINER_SLOTS) {
            val tip: Component? = when (hoveredSlot.index) {
                in RealmKeystoneMenu.MENU_BIOME_START..RealmKeystoneMenu.MENU_BIOME_END ->
                    if (be.isCreated) null else Component.translatable("miehex_revolution.astrolabe.tip.biome_spirit")
                RealmKeystoneMenu.MENU_FEEDER_SLOT ->
                    Component.translatable("miehex_revolution.astrolabe.tip.feeder")
                else -> null
            }
            if (tip != null) {
                guiGraphics.renderTooltip(font, tip, mouseX, mouseY)
                return
            }
        }

        // 6. Material Ledger Entry Tooltip (respects 7-per-page pagination)
        val supplyX = x0 + 156
        val supplyY = y0 + 81
        val entries = req.materials.entries.toList()
        val needsPager = entries.size > 8
        val pageSize = if (needsPager) 7 else 8
        val totalPages = if (needsPager) ((entries.size + pageSize - 1) / pageSize).coerceAtLeast(1) else 1
        val safePage = materialPage.coerceIn(0, totalPages - 1)
        val startIdx = safePage * pageSize
        val endIdx = (startIdx + pageSize).coerceAtMost(entries.size)
        for (slotIdx in 0 until (endIdx - startIdx)) {
            val col = slotIdx % 4
            val row = slotIdx / 4
            val cx = supplyX + 5 + col * 46
            val cy = supplyY + 28 + row * 15
            if (mouseX in cx until (cx + 44) && mouseY in cy until (cy + 14)) {
                val (blockId, needed) = entries[startIdx + slotIdx]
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

        // 7. Progress Breakdown Tooltip
        if (!req.isEmpty && mouseX in (supplyX + 26) until (supplyX + 188) && mouseY in (supplyY + 3) until (supplyY + 24)) {
            val matPct = (be.materialProgress(req) * 100f).toInt().coerceIn(0, 100)
            val mediaPct = (be.mediaProgress(req) * 100f).toInt().coerceIn(0, 100)
            guiGraphics.renderTooltip(
                font,
                Component.translatable("miehex_revolution.keystone.tip.progress_breakdown", matPct, mediaPct)
                    .withStyle(ChatFormatting.LIGHT_PURPLE),
                mouseX,
                mouseY,
            )
            return
        }

        // 7B. Ready Ritual Bar & Open Dossier Gate Access Pill Tooltips
        if (be.phase == KeystonePhase.READY && mouseX in (supplyX + 4) until (supplyX + 188) && mouseY in (supplyY + 59) until (supplyY + 73)) {
            guiGraphics.renderTooltip(
                font,
                Component.translatable("miehex_revolution.keystone.tip.ready_cast").withStyle(ChatFormatting.GOLD),
                mouseX,
                mouseY,
            )
            return
        }
        if (be.isCreated && req.isEmpty && be.phase == KeystonePhase.OPEN) {
            val pillX = supplyX + 192 - 46
            val pillY = supplyY + 44
            if (mouseX in pillX until (pillX + 40) && mouseY in pillY until (pillY + 12)) {
                val tipKey = if (be.isGatePublic) {
                    "miehex_revolution.keystone.tip.access_public"
                } else {
                    "miehex_revolution.keystone.tip.access_private"
                }
                guiGraphics.renderTooltip(font, Component.translatable(tipKey), mouseX, mouseY)
                return
            }
        }

        // 8. Biome Summary Pill Tooltip (cached!)
        if (mouseX in (x0 + 272) until (x0 + 348) && mouseY in (y0 + 59) until (y0 + 77) && bp.biomes.isNotEmpty()) {
            val breakdown = NoisePreviewTextureCache.getOrComputeBiomeBreakdown(bp, be.builtRadius, be.targetRadius)
            val lines = breakdown.map { (entry, pct) ->
                val name = BiomeSpiritItem.pureBiomeName(entry.spirit)
                name.copy().append(Component.literal(" (${pct.roundToInt()}%)").withStyle(ChatFormatting.GRAY))
            }
            guiGraphics.renderComponentTooltip(font, lines, mouseX, mouseY)
            return
        }

        // 9. Sky Swatch Bar Tooltip
        val swX = x0 + 13
        val swY = y0 + 215
        if (mouseX in swX until (swX + 86) && mouseY in swY until (swY + 8)) {
            val cols = bp.effectiveSkyColors()
            if (cols.isNotEmpty()) {
                val hexList = cols.joinToString(" · ") { String.format("#%06X", it and 0xFFFFFF) }
                guiGraphics.renderTooltip(font, Component.literal(hexList), mouseX, mouseY)
            }
            return
        }

        // 10. Locked sealed biome icon tooltips
        if (be.isCreated) {
            for (i in 0 until 6) {
                val sx = x0 + 160 + i * 18
                val sy = y0 + 60
                val entry = bp.biomes.getOrNull(i) ?: continue
                if (mouseX in sx until (sx + 16) && mouseY in sy until (sy + 16)) {
                    guiGraphics.renderTooltip(font, BiomeSpiritItem.pureBiomeName(entry.spirit), mouseX, mouseY)
                    return
                }
            }
        }
    }

    override fun mouseClicked(mouseX: Double, mouseY: Double, button: Int): Boolean {
        val be = menu.blockEntity
        val x0 = leftPos
        val y0 = topPos
        val mx = mouseX.toInt()
        val my = mouseY.toInt()

        // Virtual click-to-imprint / click-to-paint (or click-to-inspect when locked) noise slots
        if (be != null && (button == 0 || button == 1)) {
            for (i in 0 until 6) {
                val sx = x0 + 160 + i * 18
                val sy = y0 + 30
                if (mx in sx until (sx + 16) && my in sy until (sy + 16)) {
                    val channel = NoiseChannel.fromSlot(i)
                    if (button == 0 && !be.isCreated && RealmItemHelpers.extractNoiseMap(menu.carried) != null) {
                        playClickSound()
                        pendingPaintPayload = null
                        pendingPaintChannel = null
                        MsgKeystoneActionC2S(be.blockPos, Action.IMPRINT_NOISE_CHANNEL, i).sendToServer()
                    } else if (button == 0 && channel != null && be.blueprint.channels.containsKey(channel)) {
                        playClickSound()
                        if (editingChannel == channel) {
                            exitPaintMode()
                        } else {
                            enterPaintChannel(be, channel)
                        }
                    } else if (button == 0 && !be.isCreated && channel != null && menu.carried.isEmpty) {
                        playClickSound()
                        pendingPaintPayload = null
                        pendingPaintChannel = null
                        MsgKeystoneActionC2S(be.blockPos, Action.GENERATE_NOISE_CHANNEL, i).sendToServer()
                    } else if (button == 1 && !be.isCreated && channel != null && be.blueprint.channels.containsKey(channel)) {
                        playClickSound()
                        if (editingChannel == channel) {
                            exitPaintMode()
                        }
                        MsgKeystoneActionC2S(be.blockPos, Action.CLEAR_NOISE_CHANNEL, i).sendToServer()
                    }
                    return true
                }
            }

            // Virtual Chrono Dial slot (Left w/ ChronoDial = imprint, Left otherwise = cycle preset, Right = reset 1x)
            val chronoSlotX = x0 + CHRONO_SLOT_REL_X
            val chronoSlotY = y0 + ATMOS_SLOT_REL_Y
            if (!be.isCreated && mx in chronoSlotX until (chronoSlotX + 16) && my in chronoSlotY until (chronoSlotY + 16)) {
                val isFixedSky = be.blueprint.skyPreset == RealmSkyPreset.END || be.blueprint.skyPreset == RealmSkyPreset.NETHER
                if (!isFixedSky) {
                    if (button == 0 && !menu.carried.isEmpty && menu.carried.item is ChronoDialItem) {
                        playClickSound()
                        MsgKeystoneActionC2S(be.blockPos, Action.IMPRINT_DAY_CYCLE, 0).sendToServer()
                    } else if (button == 0) {
                        playClickSound()
                        val next = nextCyclePreset(be.blueprint.dayCycleTicks, +1)
                        MsgKeystoneActionC2S(be.blockPos, Action.SET_DAY_CYCLE, next.toInt()).sendToServer()
                    } else if (button == 1) {
                        playClickSound()
                        MsgKeystoneActionC2S(be.blockPos, Action.SET_DAY_CYCLE, RealmBlueprint.DEFAULT_DAY_CYCLE_TICKS.toInt()).sendToServer()
                    }
                }
                return true
            }

            val skySlotX = x0 + SKY_SLOT_REL_X
            val skySlotY = y0 + ATMOS_SLOT_REL_Y
            if (mx in skySlotX until (skySlotX + 16) && my in skySlotY until (skySlotY + 16)) {
                if (!be.isCreated) {
                    if (button == 0 && RealmItemHelpers.extractSkyColorsRgb(menu.carried).isNotEmpty()) {
                        playClickSound()
                        MsgKeystoneActionC2S(be.blockPos, Action.IMPRINT_SKY_COLOR, 0).sendToServer()
                    } else if (button == 1 && be.blueprint.effectiveSkyColors().isNotEmpty()) {
                        playClickSound()
                        MsgKeystoneActionC2S(be.blockPos, Action.CLEAR_SKY_COLOR, 0).sendToServer()
                    }
                }
                return true
            }
        }

        // NoiseMap canvas direct painting (Left = +, Right = -, Middle or Shift+Left = erase)
        val activeCh = editingChannel
        if (be != null && activeCh != null && !be.isCreated && (button == 0 || button == 1 || button == 2)) {
            val mapX = x0 + MAP_REL_X
            val mapY = y0 + MAP_REL_Y
            if (mx in mapX until (mapX + MAP_SIZE) && my in mapY until (mapY + MAP_SIZE)) {
                val mode = when {
                    button == 2 || (button == 0 && hasShiftDown()) -> 2
                    button == 0 -> 1
                    else -> -1
                }
                pushUndoSnapshot()
                activePaintMode = mode
                val u = ((mouseX - mapX) / MAP_SIZE.toDouble()).coerceIn(0.0, 1.0)
                val v = ((mouseY - mapY) / MAP_SIZE.toDouble()).coerceIn(0.0, 1.0)
                lastPaintU = u
                lastPaintV = v
                applyBrushDab(u, v, mode, strength = 6.0)
                return true
            }
        }

        if (button == 0) {
            val ty = y0 + 21
            if (my in ty until (ty + 11)) {
                val rightEdge = x0 + MAP_REL_X + MAP_SIZE + 3
                if (activeCh != null && be != null) {
                    if (mx in (x0 + 10) until (x0 + 24)) {
                        exitPaintMode()
                        playClickSound()
                        return true
                    }
                    val btnW = 13
                    val b4X = rightEdge - btnW
                    val b3X = b4X - btnW - 1
                    val b2X = b3X - btnW - 1
                    val b1X = b2X - btnW - 1
                    if (mx in b1X until (b1X + btnW) && !be.isCreated) {
                        flushPendingStrokeIfAny()
                        paintUndoStack.clear()
                        pendingPaintPayload = null
                        pendingPaintChannel = null
                        playClickSound()
                        MsgKeystoneActionC2S(be.blockPos, Action.GENERATE_NOISE_CHANNEL, activeCh.slot).sendToServer()
                        return true
                    }
                    if (mx in b2X until (b2X + btnW) && !be.isCreated) {
                        flushPendingStrokeIfAny()
                        playClickSound()
                        MsgKeystoneActionC2S(be.blockPos, Action.CYCLE_NOISE_WAVELENGTH, activeCh.slot).sendToServer()
                        return true
                    }
                    if (mx in b3X until (b3X + btnW) && !be.isCreated && paintUndoStack.isNotEmpty()) {
                        paintDeltas = paintUndoStack.removeLast()
                        canvasTexDirty = true
                        strokeMutated = false
                        playClickSound()
                        sendPaintToServer(be, activeCh)
                        return true
                    }
                    if (mx in b4X until (b4X + btnW) && !be.isCreated && paintDeltas.any { it != 0.toByte() }) {
                        pushUndoSnapshot()
                        paintDeltas = ByteArray(PAINT_GRID_CELLS)
                        canvasTexDirty = true
                        strokeMutated = false
                        playClickSound()
                        pendingPaintPayload = ByteArray(0)
                        pendingPaintChannel = activeCh
                        pendingPaintDeadlineMs = System.currentTimeMillis() + 1500L
                        MsgKeystonePaintC2S.clear(be.blockPos, activeCh.slot).sendToServer()
                        return true
                    }
                    return true
                }
                val tabs = listOf(
                    PreviewLayerMode.TERRAIN_BIOME to "miehex_revolution.keystone.preview.tab.terrain",
                    PreviewLayerMode.ELEVATION to "miehex_revolution.keystone.preview.tab.elevation",
                    PreviewLayerMode.BIOME_ZONES to "miehex_revolution.keystone.preview.tab.biomes",
                )
                var tx = x0 + 10
                for ((mode, key) in tabs) {
                    val w = font.width(Component.translatable(key)) + 7
                    if (mx in tx until (tx + w)) {
                        if (layerMode != mode) {
                            layerMode = mode
                            playClickSound()
                        }
                        return true
                    }
                    tx += w + 2
                }
                val resetW = 16
                val stepW = 13
                val resetX = rightEdge - resetW
                val plusX = resetX - stepW - 1
                val minusX = plusX - stepW - 1
                if (mx in minusX until (minusX + stepW)) {
                    if (zoomLevel > 1) {
                        zoomLevel = (zoomLevel - 1).coerceAtLeast(1)
                        clampPan()
                        playClickSound()
                    }
                    return true
                }
                if (mx in plusX until (plusX + stepW)) {
                    if (zoomLevel < 4) {
                        zoomLevel = (zoomLevel + 1).coerceAtMost(4)
                        clampPan()
                        playClickSound()
                    }
                    return true
                }
                if (mx in resetX until (resetX + resetW)) {
                    zoomLevel = 1; panX = 0.0; panZ = 0.0
                    playClickSound()
                    return true
                }
            }

            val mapX = x0 + MAP_REL_X
            val mapY = y0 + MAP_REL_Y
            if (activeCh == null && mx in mapX until (mapX + MAP_SIZE) && my in mapY until (mapY + MAP_SIZE)) {
                if (be != null && be.blueprint.isVoid && !be.isCreated &&
                    mx in (mapX + 3) until (mapX + MAP_SIZE - 3) &&
                    my in (mapY + MAP_SIZE - 14) until (mapY + MAP_SIZE - 2)
                ) {
                    playClickSound()
                    MsgKeystoneActionC2S(be.blockPos, Action.GENERATE_NOISE_CHANNEL, NoiseChannel.HEIGHT.slot).sendToServer()
                    return true
                }
                draggingMap = true
                lastMouseX = mouseX
                lastMouseY = mouseY
                return true
            }

            if (be != null) {
                val bp = be.blueprint
                val req = be.currentRequirement()
                val maxR = be.effectiveMaxChunkRadius()
                val minR = if (be.isCreated) be.builtRadius.coerceAtLeast(0) else 0

                val rY = y0 + 182
                if (be.phase != KeystonePhase.OPENING && my in rY until (rY + 12)) {
                    if (mx in (x0 + 10) until (x0 + 24) && be.targetRadius > minR) {
                        flushPendingStrokeIfAny()
                        playClickSound()
                        MsgKeystoneActionC2S(be.blockPos, Action.SET_RADIUS, be.targetRadius - 1).sendToServer()
                        return true
                    }
                    if (mx in (x0 + 128) until (x0 + 142) && be.targetRadius < maxR) {
                        flushPendingStrokeIfAny()
                        playClickSound()
                        MsgKeystoneActionC2S(be.blockPos, Action.SET_RADIUS, be.targetRadius + 1).sendToServer()
                        return true
                    }
                }

                val sY = y0 + 197
                if (!be.isCreated && my in sY until (sY + 12)) {
                    when {
                        mx in (x0 + 10) until (x0 + 26) && bp.seaLevel > -64 -> {
                            playClickSound()
                            MsgKeystoneActionC2S(be.blockPos, Action.SET_SEA_LEVEL, (bp.seaLevel - 8).coerceAtLeast(-64)).sendToServer()
                            return true
                        }
                        mx in (x0 + 27) until (x0 + 39) && bp.seaLevel > -64 -> {
                            playClickSound()
                            MsgKeystoneActionC2S(be.blockPos, Action.SET_SEA_LEVEL, (bp.seaLevel - 1).coerceAtLeast(-64)).sendToServer()
                            return true
                        }
                        mx in (x0 + 97) until (x0 + 109) && bp.seaLevel < 319 -> {
                            playClickSound()
                            MsgKeystoneActionC2S(be.blockPos, Action.SET_SEA_LEVEL, (bp.seaLevel + 1).coerceAtMost(319)).sendToServer()
                            return true
                        }
                        mx in (x0 + 110) until (x0 + 125) && bp.seaLevel < 319 -> {
                            playClickSound()
                            MsgKeystoneActionC2S(be.blockPos, Action.SET_SEA_LEVEL, (bp.seaLevel + 8).coerceAtMost(319)).sendToServer()
                            return true
                        }
                        mx in (x0 + 126) until (x0 + 142) -> {
                            playClickSound()
                            val nextSea = if (bp.seaLevel <= -64) RealmBlueprint.DEFAULT_SEA_LEVEL else -64
                            MsgKeystoneActionC2S(be.blockPos, Action.SET_SEA_LEVEL, nextSea).sendToServer()
                            return true
                        }
                    }
                }

                // Biome scale 3-segment toggle (Compact / Normal / Large)
                if (!be.isCreated && my in (y0 + 30) until (y0 + 46)) {
                    for (i in RealmBiomeScale.entries.indices) {
                        val bx = x0 + 272 + i * 26
                        if (mx in bx until (bx + 24)) {
                            val scale = RealmBiomeScale.entries[i]
                            if (bp.biomeScale != scale) {
                                playClickSound()
                                MsgKeystoneActionC2S(be.blockPos, Action.SET_BIOME_SCALE, scale.index).sendToServer()
                            }
                            return true
                        }
                    }
                }

                val kY = y0 + 224
                if (!be.isCreated && my in kY until (kY + 12)) {
                    val curIdx = bp.skyPreset?.index ?: if (bp.isVoid) 1 else 0
                    val count = RealmSkyPreset.entries.size
                    if (mx in (x0 + 13) until (x0 + 25)) {
                        playClickSound()
                        val prev = (curIdx - 1 + count) % count
                        MsgKeystoneActionC2S(be.blockPos, Action.SET_SKY_PRESET, prev).sendToServer()
                        return true
                    }
                    if (mx in (x0 + 87) until (x0 + 99)) {
                        playClickSound()
                        val next = (curIdx + 1) % count
                        MsgKeystoneActionC2S(be.blockPos, Action.SET_SKY_PRESET, next).sendToServer()
                        return true
                    }
                }

                val needsPager = req.materials.size > 8
                val totalPages = if (needsPager) ((req.materials.size + 6) / 7).coerceAtLeast(1) else 1
                if (needsPager) {
                    val supplyX = x0 + 156
                    val supplyY = y0 + 81
                    val cellX = supplyX + 5 + 3 * 46
                    val pY = supplyY + 45
                    val prevX = cellX
                    val nextX = cellX + 34
                    if (my in pY until (pY + 10)) {
                        if (mx in prevX until (prevX + 10) && materialPage > 0) {
                            materialPage--
                            playClickSound()
                            return true
                        }
                        if (mx in nextX until (nextX + 10) && materialPage < totalPages - 1) {
                            materialPage++
                            playClickSound()
                            return true
                        }
                    }
                }

                // Top-right unformed Sanctum badge toggles Sanctum build projection
                if (!be.isStructureFormed &&
                    my in (y0 + 4) until (y0 + 16) &&
                    mx in lastSanctumBadgeX until (lastSanctumBadgeX + lastSanctumBadgeW)
                ) {
                    playClickSound()
                    val nowOn = RealmSanctumStructure.toggleClientVisualize(be.blockPos)
                    minecraft?.player?.displayClientMessage(
                        Component.translatable(if (nowOn) "miehex_revolution.astrolabe.guide_on" else "miehex_revolution.astrolabe.guide_off")
                            .withStyle(if (nowOn) ChatFormatting.AQUA else ChatFormatting.GRAY),
                        true,
                    )
                    if (nowOn) onClose()
                    return true
                }

                // Open Realm Dossier: [Private / Public] gate access toggle pill
                if (be.isCreated && req.isEmpty && be.phase == KeystonePhase.OPEN) {
                    val pillX = x0 + 156 + 192 - 46
                    val pillY = y0 + 81 + 44
                    if (mx in pillX until (pillX + 40) && my in pillY until (pillY + 12)) {
                        playClickSound()
                        MsgKeystoneActionC2S(be.blockPos, Action.TOGGLE_GATE_ACCESS, 0).sendToServer()
                        return true
                    }
                }

                val bX = x0 + 160
                val bY = y0 + 140
                if (mx in bX until (bX + 184) && my in bY until (bY + 14)) {
                    if (be.phase == KeystonePhase.CONFIGURING && checkInventorySupply(be, req) != InventorySupplyState.NONE) {
                        playClickSound()
                        MsgKeystoneActionC2S(be.blockPos, Action.DEPOSIT_FROM_INVENTORY, 0).sendToServer()
                        return true
                    }
                    if (be.phase == KeystonePhase.READY) {
                        minecraft?.soundManager?.play(SimpleSoundInstance.forUI(SoundEvents.AMETHYST_BLOCK_RESONATE, 1.15f))
                        minecraft?.player?.displayClientMessage(
                            Component.translatable("miehex_revolution.keystone.tip.ready_cast")
                                .withStyle(ChatFormatting.GOLD),
                            true,
                        )
                        onClose()
                        return true
                    }
                }
            }
        }
        return super.mouseClicked(mouseX, mouseY, button)
    }

    override fun mouseDragged(mouseX: Double, mouseY: Double, button: Int, dragX: Double, dragY: Double): Boolean {
        if (editingChannel != null && activePaintMode != 0) {
            val mapX = leftPos + MAP_REL_X
            val mapY = topPos + MAP_REL_Y
            val u = ((mouseX - mapX) / MAP_SIZE.toDouble()).coerceIn(0.0, 1.0)
            val v = ((mouseY - mapY) / MAP_SIZE.toDouble()).coerceIn(0.0, 1.0)
            if (lastPaintU >= 0.0 && lastPaintV >= 0.0) {
                paintStrokeLine(lastPaintU, lastPaintV, u, v, activePaintMode)
            } else {
                applyBrushDab(u, v, activePaintMode)
            }
            lastPaintU = u
            lastPaintV = v
            return true
        }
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
        if (activePaintMode != 0) {
            activePaintMode = 0
            lastPaintU = -1.0
            lastPaintV = -1.0
            flushPendingStrokeIfAny()
            return true
        }
        if (button == 0) {
            draggingMap = false
        }
        return super.mouseReleased(mouseX, mouseY, button)
    }

    override fun mouseScrolled(mouseX: Double, mouseY: Double, delta: Double): Boolean {
        val mapX = leftPos + MAP_REL_X
        val mapY = topPos + MAP_REL_Y
        if (mouseX >= mapX && mouseX < mapX + MAP_SIZE && mouseY >= mapY && mouseY < mapY + MAP_SIZE) {
            if (editingChannel != null) {
                brushRadiusCells = (brushRadiusCells + if (delta > 0) 0.5f else -0.5f).coerceIn(1.5f, 8.0f)
                return true
            }
            zoomLevel = if (delta > 0) (zoomLevel + 1).coerceAtMost(4) else (zoomLevel - 1).coerceAtLeast(1)
            clampPan()
            return true
        }

        val be = menu.blockEntity
        if (be != null) {
            val mx = mouseX.toInt()
            val my = mouseY.toInt()
            if (!be.isCreated && mx in (leftPos + 10) until (leftPos + 142) && my in (topPos + 197) until (topPos + 209)) {
                val step = if (hasShiftDown()) 8 else 1
                val cur = be.blueprint.seaLevel
                val next = (cur + if (delta > 0) step else -step).coerceIn(-64, 319)
                if (next != cur) {
                    playClickSound()
                    MsgKeystoneActionC2S(be.blockPos, Action.SET_SEA_LEVEL, next).sendToServer()
                }
                return true
            }

            // Mouse wheel over Chrono Dial virtual slot steps cleanly through cycle speeds
            val chronoSlotX = leftPos + CHRONO_SLOT_REL_X
            val chronoSlotY = topPos + ATMOS_SLOT_REL_Y
            if (!be.isCreated && mx in chronoSlotX until (chronoSlotX + 16) && my in chronoSlotY until (chronoSlotY + 16)) {
                val isFixedSky = be.blueprint.skyPreset == RealmSkyPreset.END || be.blueprint.skyPreset == RealmSkyPreset.NETHER
                if (!isFixedSky) {
                    val next = nextCyclePreset(be.blueprint.dayCycleTicks, if (delta > 0) +1 else -1)
                    if (next != be.blueprint.dayCycleTicks) {
                        playClickSound()
                        MsgKeystoneActionC2S(be.blockPos, Action.SET_DAY_CYCLE, next.toInt()).sendToServer()
                    }
                }
                return true
            }

            val supplyX = leftPos + 156
            val supplyY = topPos + 81
            val matCount = be.currentRequirement().materials.size
            val totalPages = if (matCount > 8) ((matCount + 6) / 7).coerceAtLeast(1) else 1
            if (totalPages > 1 && mx in supplyX until (supplyX + 192) && my in (supplyY + 26) until (supplyY + 58)) {
                val next = (materialPage + if (delta > 0) -1 else 1).coerceIn(0, totalPages - 1)
                if (next != materialPage) {
                    materialPage = next
                    playClickSound()
                }
                return true
            }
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
        val ty = y + ((h - 8) / 2).coerceAtLeast(0)
        guiGraphics.drawString(font, text, x + (w - tw) / 2, ty, txtCol, false)
    }

    private fun drawIconToggleBtn(
        guiGraphics: GuiGraphics,
        x: Int,
        y: Int,
        w: Int,
        h: Int,
        mx: Int,
        my: Int,
        enabled: Boolean,
        active: Boolean,
        drawIcon: (Int, Int) -> Unit,
    ) {
        val hovered = enabled && mx in x until (x + w) && my in y until (y + h)
        val border = when {
            !enabled && active -> 0xFF645538.toInt()
            !enabled -> 0xFF28233A.toInt()
            active -> 0xFFD9A640.toInt()
            hovered -> 0xFFB896FF.toInt()
            else -> 0xFF423764.toInt()
        }
        val bg = when {
            !enabled -> 0xFF171422.toInt()
            active -> 0xFF3E3122.toInt()
            hovered -> 0xFF362C58.toInt()
            else -> 0xFF201B32.toInt()
        }
        guiGraphics.fill(x, y, x + w, y + h, border)
        guiGraphics.fill(x + 1, y + 1, x + w - 1, y + h - 1, bg)
        drawIcon(x, y)
    }

    private fun drawOpenRealmDossier(
        guiGraphics: GuiGraphics,
        x: Int,
        y: Int,
        w: Int,
        h: Int,
        be: RealmKeystoneBlockEntity,
        mouseX: Int,
        mouseY: Int,
    ) {
        val bp = be.blueprint
        val stats = NoisePreviewTextureCache.getOrComputeDossierStats(bp, -1, be.builtRadius.coerceAtLeast(0))
        val breakdown = stats.breakdown
        guiGraphics.fill(x, y, x + w, y + h, 0xFF3E4B6C.toInt())
        guiGraphics.fill(x + 1, y + 1, x + w - 1, y + h - 1, 0xFF131424.toInt())

        // Row 1: Proportional stacked biome distribution bar (cached!)
        val barX = x + 6
        val barY = y + 6
        val barW = w - 12
        val barH = 8
        guiGraphics.fill(barX - 1, barY - 1, barX + barW + 1, barY + barH + 1, 0xFF2D3350.toInt())
        if (breakdown.isEmpty()) {
            guiGraphics.fill(barX, barY, barX + barW, barY + barH, 0xFF2E2846.toInt())
        } else {
            var curX = barX
            breakdown.forEachIndexed { idx, (entry, pct) ->
                val segW = if (idx == breakdown.lastIndex) (barX + barW - curX) else ((barW * pct) / 100f).roundToInt()
                if (segW > 0) {
                    val col = BiomeSpiritClientVisuals.resolveColors(entry.spirit).surfaceRgb
                    guiGraphics.fill(curX, barY, (curX + segW).coerceAtMost(barX + barW), barY + barH, (0xFF shl 24) or col)
                    curX += segW
                }
            }
        }

        // Row 2: Top 3 biome percentage chips
        var chipX = x + 6
        val chipY = y + 18
        for ((entry, pct) in breakdown.take(3)) {
            if (pct < 1f) continue
            val col = BiomeSpiritClientVisuals.resolveColors(entry.spirit).surfaceRgb
            val name = font.plainSubstrByWidth(BiomeSpiritItem.pureBiomeName(entry.spirit).string, 34)
            val txt = "$name ${pct.roundToInt()}%"
            val needed = 8 + font.width(txt) + 6
            if (chipX + needed > x + w - 4) break
            guiGraphics.fill(chipX, chipY + 1, chipX + 5, chipY + 7, (0xFF shl 24) or col)
            guiGraphics.drawString(font, txt, chipX + 7, chipY, 0xD8E2F4, false)
            chipX += needed
        }

        guiGraphics.fill(x + 5, y + 29, x + w - 5, y + 30, 0xFF282E48.toInt())

        // Row 3: Cached Elevation min..max, Sea level, Biome scale
        val elevStr = if (bp.heightMap == null || bp.isVoid) {
            Component.translatable("miehex_revolution.keystone.preview.default_biome").string
        } else {
            "Y ${stats.minElevation}..${stats.maxElevation}"
        }
        val seaStr = if (bp.seaLevel <= -64) "—" else "Y=${bp.seaLevel}"
        val scaleStr = Component.translatable("miehex_revolution.keystone.biome_scale.${bp.biomeScale.key}").string
        guiGraphics.drawString(font, "$elevStr  ·  $seaStr  ·  $scaleStr", x + 6, y + 33, 0x9AD8FF, false)

        // Row 4: Sky mood & Day-Night Cycle speed + interactive [Private / Public] Gate Access toggle pill
        val skyKey = bp.skyPreset?.key ?: if (bp.isVoid) "twilight" else "day"
        val skyStr = Component.translatable("miehex_revolution.keystone.sky.$skyKey").string
        val isFixedSky = bp.skyPreset == RealmSkyPreset.END || bp.skyPreset == RealmSkyPreset.NETHER
        val cycleStr = if (isFixedSky) "—" else ChronoDialItem.formatCycleShort(bp.dayCycleTicks)
        val pillW = 40
        val pillX = x + w - 6 - pillW
        val pillY = y + 44
        val dimShort = be.linkedDimId?.path?.removePrefix("hex_")?.take(10) ?: ""
        val row4 = font.plainSubstrByWidth("$skyStr · $cycleStr · $dimShort", (pillX - (x + 6) - 4).coerceAtLeast(36))
        guiGraphics.drawString(font, row4, x + 6, y + 46, 0xC8BEE2, false)

        val accessLabel = Component.translatable(
            if (be.isGatePublic) "miehex_revolution.keystone.ui.access_public" else "miehex_revolution.keystone.ui.access_private",
        )
        val pillHovered = mouseX in pillX until (pillX + pillW) && mouseY in pillY until (pillY + 12)
        val pillBorder = when {
            pillHovered -> 0xFFB896FF.toInt()
            be.isGatePublic -> 0xFF4CC68A.toInt()
            else -> 0xFF8C6B42.toInt()
        }
        val pillBg = when {
            pillHovered -> 0xFF332A52.toInt()
            be.isGatePublic -> 0xFF162C24.toInt()
            else -> 0xFF261D22.toInt()
        }
        val pillTextCol = if (be.isGatePublic) 0x7CF5B0 else 0xFFD494
        guiGraphics.fill(pillX, pillY, pillX + pillW, pillY + 12, pillBorder)
        guiGraphics.fill(pillX + 1, pillY + 1, pillX + pillW - 1, pillY + 11, pillBg)
        val aw = font.width(accessLabel)
        guiGraphics.drawString(font, accessLabel, pillX + (pillW - aw) / 2, pillY + 2, pillTextCol, false)

        // Bottom illuminated status bar (actionable guidance instead of duplicate "界门已开")
        val bX = x + 4
        val bY = y + 59
        val bW = w - 8
        val bH = 14
        guiGraphics.fill(bX, bY, bX + bW, bY + bH, 0xFF2B6A82.toInt())
        guiGraphics.fill(bX + 1, bY + 1, bX + bW - 1, bY + bH - 1, 0xFF122332.toInt())
        val canExpandMore = be.builtRadius < be.effectiveMaxChunkRadius()
        val bottomKey = if (canExpandMore) {
            "miehex_revolution.keystone.ui.open_can_expand"
        } else {
            "miehex_revolution.keystone.preview.walk_to_enter"
        }
        val openLabel = font.plainSubstrByWidth(Component.translatable(bottomKey).string, bW - 6)
        val tw = font.width(openLabel)
        guiGraphics.drawString(font, openLabel, bX + (bW - tw) / 2, bY + 3, 0x7CF0FF, false)
    }

    private fun drawPaintBezel(guiGraphics: GuiGraphics, x: Int, y: Int, w: Int, h: Int, accentRgb: Int) {
        val col = (0xFF shl 24) or (accentRgb and 0xFFFFFF)
        guiGraphics.fill(x, y, x + w, y + h, 0xFF1A1626.toInt())
        guiGraphics.fill(x + 1, y + 1, x + w - 1, y + h - 1, col)
        guiGraphics.fill(x + 2, y + 2, x + w - 2, y + h - 2, 0xFF221D34.toInt())
        guiGraphics.fill(x + 3, y + 3, x + w - 3, y + h - 3, 0xFF141220.toInt())
    }

    private fun drawBrushRing(guiGraphics: GuiGraphics, cx: Int, cy: Int, radiusPx: Float, mode: Int) {
        val ringCol = when (mode) {
            1 -> 0xE6FFE88A.toInt()
            -1 -> 0xE678C8FF.toInt()
            2 -> 0xE6F09090.toInt()
            else -> 0xCCFFFFFF.toInt()
        }
        val steps = (radiusPx * 5f).roundToInt().coerceIn(16, 64)
        for (i in 0 until steps) {
            val a = i * (2.0 * Math.PI / steps)
            val px = (cx + cos(a) * radiusPx).roundToInt()
            val py = (cy + sin(a) * radiusPx).roundToInt()
            guiGraphics.fill(px, py, px + 1, py + 1, ringCol)
        }
        guiGraphics.fill(cx, cy, cx + 1, cy + 1, ringCol)
    }

    private fun nextCyclePreset(currentTicks: Long, dir: Int): Long {
        val presets = CYCLE_PRESETS
        val idx = presets.indexOfFirst { it == currentTicks }
        if (idx < 0) return RealmBlueprint.DEFAULT_DAY_CYCLE_TICKS
        return presets[(idx + dir + presets.size) % presets.size]
    }

    companion object {
        private const val MAP_REL_X = 13
        private const val MAP_REL_Y = 37
        private const val MAP_SIZE = 126
        private const val CANVAS_TEX_SIZE = 128
        private const val CHRONO_SLOT_REL_X = 103
        private const val SKY_SLOT_REL_X = 122
        private const val ATMOS_SLOT_REL_Y = 216
        private const val PAINT_GRID_CELLS = NoisePaintLayer.DEFAULT_GRID_SIZE * NoisePaintLayer.DEFAULT_GRID_SIZE
        private val CYCLE_PRESETS = longArrayOf(0L, 48000L, 24000L, 12000L, 6000L)
    }
}

package cn.xm1221.MieHexRevolution.client.ideawork

import cn.xm1221.MieHexRevolution.api.client.BiomeSpiritDioramaContext
import cn.xm1221.MieHexRevolution.api.client.BiomeSpiritRenderRegistry
import cn.xm1221.MieHexRevolution.ideawork.noise.NoiseChannel
import cn.xm1221.MieHexRevolution.ideawork.noise.RealmSkyPreset
import cn.xm1221.MieHexRevolution.ideawork.tooltip.BiomeSpiritTooltipData
import cn.xm1221.MieHexRevolution.ideawork.tooltip.NoiseMapTooltipData
import cn.xm1221.MieHexRevolution.ideawork.tooltip.RealmBlueprintTooltipData
import cn.xm1221.MieHexRevolution.ideawork.tooltip.RealmTooltipData
import cn.xm1221.MieHexRevolution.item.BiomeSpiritSpec
import cn.xm1221.ideawork.api.biome.BiomeVegetationPreset
import com.mojang.blaze3d.systems.RenderSystem
import net.minecraft.Util
import net.minecraft.client.gui.Font
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.gui.screens.inventory.tooltip.ClientTooltipComponent
import net.minecraft.network.chat.Component
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

class NoiseMapTooltipComponent(
    private val data: NoiseMapTooltipData,
) : ClientTooltipComponent {

    override fun getHeight(): Int = 102

    override fun getWidth(font: Font): Int = 100

    override fun renderImage(font: Font, x: Int, y: Int, guiGraphics: GuiGraphics) {
        val cached = NoisePreviewTextureCache.getOrCreateNoiseMap(data.map)
        drawBevelFrame(guiGraphics, x + 1, y + 1, 96, 96, 0xFF3E355C.toInt(), 0xFF171625.toInt(), 0xFF7B68A8.toInt())
        RenderSystem.enableBlend()
        RenderSystem.setShaderColor(1f, 1f, 1f, 1f)
        guiGraphics.blit(
            cached.textureId,
            x + 3,
            y + 3,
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

    override fun getHeight(): Int = if (data.blueprint.biomes.isNotEmpty()) 132 else 120

    override fun getWidth(font: Font): Int = 158

    override fun renderImage(font: Font, x: Int, y: Int, guiGraphics: GuiGraphics) {
        val bp = data.blueprint
        val cached = NoisePreviewTextureCache.getOrCreateBlueprint(bp)

        val frameX = x + 1
        val frameY = y + 2
        val mapX = frameX + 4
        val mapY = frameY + 4
        val mapSize = 96

        // Cartographic parchment-and-slate map bezel (Minecraft map vibe fused with Hex slate)
        drawMapFrame(guiGraphics, frameX, frameY, mapSize + 8, mapSize + 8)

        RenderSystem.enableBlend()
        RenderSystem.setShaderColor(1f, 1f, 1f, 1f)
        guiGraphics.blit(
            cached.textureId,
            mapX,
            mapY,
            mapSize,
            mapSize,
            0f,
            0f,
            cached.width,
            cached.height,
            cached.width,
            cached.height,
        )

        // Subtle animated pulse beacon over world origin (0, 0) at map center
        val timeSec = (Util.getMillis() % 60_000L) / 1000.0
        val pulse = 0.5 + 0.5 * sin(timeSec * 3.6)
        val cx = mapX + mapSize / 2
        val cy = mapY + mapSize / 2
        val ringAlpha = ((0.20 + 0.45 * pulse) * 255).roundToInt().coerceIn(0, 255)
        val ringColor = (ringAlpha shl 24) or 0x62E6B8
        guiGraphics.fill(cx - 3, cy - 3, cx + 4, cy - 2, ringColor)
        guiGraphics.fill(cx - 3, cy + 3, cx + 4, cy + 4, ringColor)
        guiGraphics.fill(cx - 3, cy - 2, cx - 2, cy + 3, ringColor)
        guiGraphics.fill(cx + 3, cy - 2, cx + 4, cy + 3, ringColor)

        // North compass pill at top center of map bezel
        val northX = frameX + (mapSize + 8) / 2 - 5
        guiGraphics.fill(northX, frameY - 1, northX + 10, frameY + 8, 0xEE231F32.toInt())
        guiGraphics.fill(northX + 1, frameY, northX + 9, frameY + 7, 0xFF3A3252.toInt())
        guiGraphics.drawString(font, "N", northX + 2, frameY, 0xF8E39A, false)

        // Chunk scale caption beneath map
        val scaleLabel = Component.translatable(
            "miehex_revolution.tooltip.realm_blueprint.chunks",
            NoisePreviewTextureCache.BLUEPRINT_CHUNKS_ACROSS,
            NoisePreviewTextureCache.BLUEPRINT_CHUNKS_ACROSS,
        )
        guiGraphics.drawString(font, scaleLabel, frameX + 2, frameY + mapSize + 10, 0xC8BFA8, false)

        // Right-hand telemetry column: 6 channel slots + sky preset chip
        val badgeX = frameX + mapSize + 13
        val badgeW = 44
        for (channel in NoiseChannel.entries) {
            val mounted = bp.channels[channel] != null
            val rowY = frameY + channel.slot * 14
            val bg = if (mounted) 0xD4233344.toInt() else 0xB0161824.toInt()
            val accent = if (mounted) channelAccentArgb(channel) else 0xFF454C5E.toInt()
            guiGraphics.fill(badgeX, rowY, badgeX + badgeW, rowY + 12, bg)
            guiGraphics.fill(badgeX, rowY, badgeX + 2, rowY + 12, accent)
            val label = "${channel.shortCode} ${if (mounted) "✓" else "·"}"
            val textColor = if (mounted) 0xECFFF8 else 0x7A8396
            guiGraphics.drawString(font, label, badgeX + 5, rowY + 2, textColor, false)
        }

        // Sky preset mini pill under channel slots
        val skyY = frameY + 6 * 14 + 2
        val skyPreset = bp.skyPreset
        val skyDot = skyPresetColor(skyPreset)
        guiGraphics.fill(badgeX, skyY, badgeX + badgeW, skyY + 16, 0xCC1B192B.toInt())
        guiGraphics.fill(badgeX + 3, skyY + 4, badgeX + 9, skyY + 10, (0xFF shl 24) or skyDot)
        val skyShort = (skyPreset?.key ?: "auto").uppercase().take(4)
        guiGraphics.drawString(font, skyShort, badgeX + 12, skyY + 4, 0xDCD5F2, false)

        // Sealed biomes dual-swatch strip at bottom
        if (bp.biomes.isNotEmpty()) {
            val stripY = frameY + mapSize + 21
            val maxDots = bp.biomes.size.coerceAtMost(11)
            for (i in 0 until maxDots) {
                val colors = BiomeSpiritClientVisuals.resolveColors(bp.biomes[i].spirit)
                val sx = frameX + 2 + i * 11
                guiGraphics.fill(sx - 1, stripY - 1, sx + 9, stripY + 9, 0xFF2B283A.toInt())
                guiGraphics.fill(sx, stripY, sx + 8, stripY + 4, (0xFF shl 24) or colors.skyRgb)
                guiGraphics.fill(sx, stripY + 4, sx + 8, stripY + 8, (0xFF shl 24) or colors.surfaceRgb)
            }
            val countText = "${bp.biomes.size}✦"
            guiGraphics.drawString(font, countText, badgeX + 2, stripY, 0xD8B4FE, false)
        }
    }

    private fun channelAccentArgb(channel: NoiseChannel): Int = when (channel) {
        NoiseChannel.HEIGHT -> 0xFF62E6B8.toInt()
        NoiseChannel.TEMPERATURE -> 0xFFFF8C66.toInt()
        NoiseChannel.HUMIDITY -> 0xFF5AD2F4.toInt()
        NoiseChannel.CONTINENTS -> 0xFFF5C969.toInt()
        NoiseChannel.EROSION -> 0xFF8EA8FF.toInt()
        NoiseChannel.WEIRDNESS -> 0xFFD48CFF.toInt()
    }
}

class BiomeSpiritTooltipComponent(
    private val data: BiomeSpiritTooltipData,
) : ClientTooltipComponent {

    override fun getHeight(): Int = 66

    override fun getWidth(font: Font): Int = 154

    override fun renderImage(font: Font, x: Int, y: Int, guiGraphics: GuiGraphics) {
        val spec = data.spec
        val visuals = BiomeSpiritClientVisuals.resolveIslandVisuals(spec)
        val colors = visuals.colors
        val timeSec = (Util.getMillis() % 60_000L) / 1000.0
        val temp = visuals.temperature
        val downfall = visuals.downfall
        val precip = visuals.hasPrecipitation

        val boxX = x + 2
        val boxY = y + 2
        val boxSize = 58

        // Framed 58x58 animated pixel Biome Diorama
        drawBevelFrame(guiGraphics, boxX - 1, boxY - 1, boxSize + 2, boxSize + 2, 0xFF453B66.toInt(), 0xFF151422.toInt(), 0xFF8A75BA.toInt())

        val underRgb = BiomeSpiritSpec.resolveBlockSurfaceRgb(visuals.underBlockId) ?: darkenRgb(colors.surfaceRgb, 0.65f)

        // Allow registered developer extension renderers to override the 58x58 tooltip diorama
        val dioramaCtx = BiomeSpiritDioramaContext(
            spec = spec,
            colors = colors,
            biomeId = spec.referenceBiomeId(),
            guiGraphics = guiGraphics,
            boxX = boxX,
            boxY = boxY,
            boxSize = boxSize,
            timeSeconds = timeSec,
        )
        val customDioramaHandled = BiomeSpiritRenderRegistry.findMatching(spec)
            .any { it.renderTooltipDiorama(dioramaCtx) }

        if (!customDioramaHandled) {
            // 1. Sky -> Fog vertical gradient skybox (2px crisp bands)
            for (py in 0 until boxSize step 2) {
                val t = py.toFloat() / (boxSize - 1)
                val argb = (0xFF shl 24) or lerpRgb(colors.skyRgb, colors.fogRgb, t)
                guiGraphics.fill(boxX, boxY + py, boxX + boxSize, (boxY + py + 2).coerceAtMost(boxY + boxSize), argb)
            }

            // 2. Drifting pixel clouds (bright sky) or twinkling stars (dark sky)
            val skyLuma = luma(colors.skyRgb)
            if (skyLuma < 82) {
                for (i in 0 until 7) {
                    val sx = boxX + 4 + ((i * 19 + 5) % (boxSize - 8))
                    val sy = boxY + 4 + ((i * 11 + 3) % 22)
                    val twinkle = 0.45 + 0.55 * sin(timeSec * 3.0 + i * 1.4)
                    val a = (twinkle * 220).roundToInt().coerceIn(40, 240)
                    guiGraphics.fill(sx, sy, sx + 2, sy + 2, (a shl 24) or 0xF5EEFF)
                }
            } else {
                val cloudColor = (0xBB shl 24) or brightenRgb(colors.fogRgb, 0.55f)
                val c1x = boxX + (((timeSec * 5.0).toInt()) % (boxSize + 14)) - 14
                val c2x = boxX + (((timeSec * 3.5 + 28).toInt()) % (boxSize + 12)) - 12
                drawClippedRect(guiGraphics, c1x, boxY + 6, 14, 4, boxX, boxY, boxSize, boxSize, cloudColor)
                drawClippedRect(guiGraphics, c1x + 3, boxY + 4, 8, 2, boxX, boxY, boxSize, boxSize, cloudColor)
                drawClippedRect(guiGraphics, c2x, boxY + 13, 11, 3, boxX, boxY, boxSize, boxSize, cloudColor)
            }

            // 3. Gently bobbing miniature floating island cross-section
            val bobY = (sin(timeSec * 2.5) * 1.6).roundToInt()
            val islX = boxX + 11
            val islY = boxY + 34 + bobY
            val islW = 36

            val surfaceArgb = (0xFF shl 24) or colors.surfaceRgb
            val grassArgb = (0xFF shl 24) or colors.grassRgb
            val underArgb = (0xFF shl 24) or underRgb
            val deepArgb = (0xFF shl 24) or darkenRgb(underRgb, 0.55f)
            val waterArgb = (0xFF shl 24) or colors.waterRgb
            val waterShine = (0xDD shl 24) or brightenRgb(colors.waterRgb, 0.45f)
            val refPath = spec.referenceBiomeId()?.path
            val isOcean = visuals.isOcean

            // Tapered rocky underside
            guiGraphics.fill(islX + 4, islY + 7, islX + islW - 4, islY + 11, underArgb)
            guiGraphics.fill(islX + 9, islY + 11, islX + islW - 9, islY + 14, deepArgb)
            guiGraphics.fill(islX + 14, islY + 14, islX + islW - 14, islY + 17, deepArgb)

            if (isOcean) {
                // Floating ocean basin cross-section
                guiGraphics.fill(islX + 2, islY + 4, islX + islW - 2, islY + 8, underArgb)
                guiGraphics.fill(islX, islY - 1, islX + islW, islY + 5, waterArgb)
                val rippleOff = ((timeSec * 6.0).toInt()) % 22
                guiGraphics.fill(islX + 3 + rippleOff, islY, islX + 9 + rippleOff, islY + 1, waterShine)
                when {
                    refPath?.contains("warm") == true -> {
                        guiGraphics.fill(islX + 5, islY - 3, islX + 9, islY + 3, 0xFFE866A8.toInt())
                        guiGraphics.fill(islX + 14, islY - 2, islX + 18, islY + 3, 0xFF3E78F2.toInt())
                        guiGraphics.fill(islX + 24, islY - 4, islX + 28, islY + 3, 0xFFF29C38.toInt())
                    }
                    refPath?.contains("frozen") == true -> {
                        guiGraphics.fill(islX + 5, islY - 9, islX + 15, islY + 1, 0xFFA5D8FF.toInt())
                        guiGraphics.fill(islX + 8, islY - 12, islX + 13, islY - 8, 0xFFEEF7FF.toInt())
                        guiGraphics.fill(islX + 22, islY - 5, islX + 30, islY + 1, 0xFF8CC4F8.toInt())
                    }
                    else -> {
                        guiGraphics.fill(islX + 8, islY - 4, islX + 10, islY + 4, 0xFF2E8B57.toInt())
                        guiGraphics.fill(islX + 17, islY - 2, islX + 19, islY + 4, 0xFF3CA36B.toInt())
                        guiGraphics.fill(islX + 26, islY - 3, islX + 28, islY + 4, 0xFF2E8B57.toInt())
                    }
                }
            } else {
                // Surface & subsurface deck
                guiGraphics.fill(islX, islY, islX + islW, islY + 4, surfaceArgb)
                guiGraphics.fill(islX + 2, islY + 4, islX + islW - 2, islY + 8, underArgb)
                guiGraphics.fill(islX + 2, islY + 3, islX + 7, islY + 5, grassArgb)
                guiGraphics.fill(islX + 11, islY + 3, islX + 16, islY + 5, grassArgb)

                if (!visuals.isDry) {
                    guiGraphics.fill(islX + 21, islY + 1, islX + 33, islY + 5, waterArgb)
                    val rippleOff = ((timeSec * 6.0).toInt()) % 8
                    guiGraphics.fill(islX + 22 + rippleOff, islY + 1, islX + 25 + rippleOff, islY + 2, waterShine)
                }

                // 4. Pixel silhouette of biome vegetation on left side of island
                val veg = visuals.vegetationPreset
                if (refPath == "lush_caves") {
                    guiGraphics.fill(islX + 4, islY - 6, islX + 12, islY, 0xFF569E3B.toInt())
                    guiGraphics.fill(islX + 6, islY - 5, islX + 8, islY - 3, 0xFFCC78D8.toInt())
                    guiGraphics.fill(islX + 15, islY - 8, islX + 16, islY, 0xFF4C8F38.toInt())
                    guiGraphics.fill(islX + 14, islY - 6, islX + 17, islY - 4, 0xFFFFD866.toInt())
                } else {
                    drawDioramaVegetation(guiGraphics, veg, colors, islX + 9, islY)
                }
                if (veg == BiomeVegetationPreset.CHERRY_GROVE) {
                    guiGraphics.fill(islX + 2, islY, islX + 4, islY + 1, 0xFFFFB8DA.toInt())
                    guiGraphics.fill(islX + 13, islY, islX + 16, islY + 1, 0xFFFFD4EA.toInt())
                    guiGraphics.fill(islX + 17, islY + 1, islX + 19, islY + 2, 0xFFFFA8D2.toInt())
                }
            }

            // 5. Animated climate weather particles (cherry petals / snow / rain / embers)
            val isCherry = !isOcean && visuals.vegetationPreset == BiomeVegetationPreset.CHERRY_GROVE
            val isSnow = !isCherry && precip && temp < 0.15f
            val isRain = !isCherry && precip && !isSnow && downfall >= 0.7f
            val isHot = !isCherry && !precip && temp >= 1.5f
            if (isCherry || isSnow || isRain || isHot) {
                for (i in 0 until 6) {
                    val speed = when {
                        isRain -> 30.0
                        isCherry -> 9.5
                        else -> 12.0
                    }
                    val progress = ((timeSec * speed + i * 11.0) % (boxSize - 8)).toInt()
                    val sway = if (isCherry) (sin(timeSec * 3.0 + i * 1.9) * 3.0).roundToInt() else 0
                    val px = (boxX + 5 + ((i * 9 + 3) % (boxSize - 10)) + sway).coerceIn(boxX + 1, boxX + boxSize - 3)
                    val py = if (isHot) (boxY + boxSize - 6 - progress) else (boxY + 3 + progress)
                    when {
                        isCherry -> guiGraphics.fill(px, py, px + 2, py + 2, if (i % 2 == 0) 0xEEFFA8D2.toInt() else 0xEEFFD6EA.toInt())
                        isSnow -> guiGraphics.fill(px, py, px + 2, py + 2, 0xEEFFFFFF.toInt())
                        isRain -> guiGraphics.fill(px, py, px + 1, py + 4, (0xCC shl 24) or brightenRgb(colors.waterRgb, 0.35f))
                        isHot -> guiGraphics.fill(px, py, px + 2, py + 2, 0xEEFF9A3C.toInt())
                    }
                }
            }
        }

        // Right side: 4 dual-tone color chips + labels + temperature gauge
        val infoX = boxX + boxSize + 6
        val rows = listOf(
            Triple("miehex_revolution.tooltip.biome_spirit.swatch_sky", colors.skyRgb, colors.fogRgb),
            Triple("miehex_revolution.tooltip.biome_spirit.swatch_water", colors.waterRgb, spec.effectiveWaterFogColor),
            Triple("miehex_revolution.tooltip.biome_spirit.swatch_flora", colors.grassRgb, colors.foliageRgb),
            Triple("miehex_revolution.tooltip.biome_spirit.swatch_strata", colors.surfaceRgb, underRgb),
        )
        for ((idx, row) in rows.withIndex()) {
            val ry = boxY + idx * 12
            guiGraphics.fill(infoX, ry + 1, infoX + 12, ry + 11, 0xFF2B283A.toInt())
            guiGraphics.fill(infoX + 1, ry + 2, infoX + 6, ry + 10, (0xFF shl 24) or row.second)
            guiGraphics.fill(infoX + 6, ry + 2, infoX + 11, ry + 10, (0xFF shl 24) or row.third)
            guiGraphics.drawString(font, Component.translatable(row.first), infoX + 15, ry + 2, 0xD8DCE8, false)
        }

        // Compact temperature gauge bar at bottom right
        val barY = boxY + 51
        val barW = 80
        guiGraphics.fill(infoX - 1, barY - 1, infoX + barW + 1, barY + 6, 0xFF2B283A.toInt())
        for (px in 0 until barW step 2) {
            val u = px.toFloat() / (barW - 1)
            val c = if (u < 0.5f) {
                lerpRgb(0x55A8FF, 0x62D87C, u * 2f)
            } else {
                lerpRgb(0x62D87C, 0xFF7B38, (u - 0.5f) * 2f)
            }
            guiGraphics.fill(infoX + px, barY, (infoX + px + 2).coerceAtMost(infoX + barW), barY + 5, (0xFF shl 24) or c)
        }
        val markerT = ((temp + 1.0f) / 3.0f).coerceIn(0f, 1f)
        val markerX = infoX + (markerT * (barW - 3)).roundToInt()
        guiGraphics.fill(markerX, barY - 1, markerX + 3, barY + 6, 0xFFFFFFFF.toInt())
    }

    private fun drawDioramaVegetation(
        gui: GuiGraphics,
        veg: BiomeVegetationPreset,
        colors: BiomeSpiritSpec.DisplayColors,
        cx: Int,
        groundY: Int,
    ) {
        val foliage = (0xFF shl 24) or colors.foliageRgb
        val foliageDark = (0xFF shl 24) or darkenRgb(colors.foliageRgb, 0.76f)
        val trunk = 0xFF6B4C32.toInt()

        when (veg) {
            BiomeVegetationPreset.NONE -> Unit
            BiomeVegetationPreset.OAK_FOREST, BiomeVegetationPreset.INHERIT, BiomeVegetationPreset.JUNGLE -> {
                val h = if (veg == BiomeVegetationPreset.JUNGLE) 13 else 10
                gui.fill(cx - 1, groundY - h, cx + 2, groundY, trunk)
                gui.fill(cx - 6, groundY - h - 5, cx + 7, groundY - h + 1, foliageDark)
                gui.fill(cx - 4, groundY - h - 8, cx + 5, groundY - h - 3, foliage)
            }
            BiomeVegetationPreset.BIRCH_FOREST -> {
                gui.fill(cx - 1, groundY - 11, cx + 2, groundY, 0xFFE6E2D8.toInt())
                gui.fill(cx - 1, groundY - 8, cx + 1, groundY - 7, 0xFF333338.toInt())
                gui.fill(cx - 5, groundY - 15, cx + 6, groundY - 9, (0xFF shl 24) or brightenRgb(colors.foliageRgb, 0.14f))
            }
            BiomeVegetationPreset.SPRUCE_TAIGA -> {
                gui.fill(cx - 1, groundY - 9, cx + 2, groundY, 0xFF4F3824.toInt())
                gui.fill(cx - 6, groundY - 9, cx + 7, groundY - 5, foliageDark)
                gui.fill(cx - 4, groundY - 13, cx + 5, groundY - 9, foliage)
                gui.fill(cx - 2, groundY - 16, cx + 3, groundY - 13, foliage)
            }
            BiomeVegetationPreset.CHERRY_GROVE -> {
                gui.fill(cx - 1, groundY - 9, cx + 2, groundY, 0xFF472A35.toInt())
                gui.fill(cx - 7, groundY - 14, cx + 7, groundY - 8, 0xFFF2A4C6.toInt())
                gui.fill(cx - 4, groundY - 17, cx + 5, groundY - 13, 0xFFFFCFE4.toInt())
            }
            BiomeVegetationPreset.MUSHROOM_ISLAND -> {
                gui.fill(cx - 1, groundY - 8, cx + 2, groundY, 0xFFD9CFC2.toInt())
                gui.fill(cx - 6, groundY - 13, cx + 7, groundY - 8, 0xFFC73636.toInt())
                gui.fill(cx - 4, groundY - 12, cx - 2, groundY - 10, 0xFFF2ECE4.toInt())
                gui.fill(cx + 2, groundY - 11, cx + 4, groundY - 9, 0xFFF2ECE4.toInt())
            }
            BiomeVegetationPreset.AMETHYST_CRYSTALS -> {
                gui.fill(cx - 2, groundY - 11, cx + 2, groundY, 0xFF9E68E8.toInt())
                gui.fill(cx - 1, groundY - 14, cx + 1, groundY - 9, 0xFFE3C8FF.toInt())
                gui.fill(cx + 3, groundY - 7, cx + 6, groundY, 0xFFB884F8.toInt())
            }
            BiomeVegetationPreset.DESERT_CACTUS -> {
                gui.fill(cx - 2, groundY - 13, cx + 2, groundY, 0xFF3F8A42.toInt())
                gui.fill(cx + 2, groundY - 9, cx + 5, groundY - 7, 0xFF3F8A42.toInt())
                gui.fill(cx + 4, groundY - 12, cx + 6, groundY - 7, 0xFF4EA24F.toInt())
            }
            BiomeVegetationPreset.BAMBOO -> {
                gui.fill(cx - 3, groundY - 15, cx - 1, groundY, 0xFF6BB536.toInt())
                gui.fill(cx + 1, groundY - 12, cx + 3, groundY, 0xFF7DC942.toInt())
                gui.fill(cx - 5, groundY - 14, cx + 2, groundY - 12, foliage)
            }
            BiomeVegetationPreset.SWAMP_REEDS -> {
                gui.fill(cx - 1, groundY - 8, cx + 2, groundY, 0xFF4A3A2A.toInt())
                gui.fill(cx - 6, groundY - 13, cx + 6, groundY - 7, foliageDark)
                gui.fill(cx - 6, groundY - 7, cx - 5, groundY - 3, foliage)
                gui.fill(cx + 5, groundY - 7, cx + 6, groundY - 3, foliage)
            }
            BiomeVegetationPreset.FLOWER_MEADOW -> {
                gui.fill(cx - 4, groundY - 5, cx - 3, groundY, 0xFF4CA64C.toInt())
                gui.fill(cx - 5, groundY - 7, cx - 2, groundY - 5, 0xFFFF7AA2.toInt())
                gui.fill(cx + 1, groundY - 6, cx + 2, groundY, 0xFF4CA64C.toInt())
                gui.fill(cx, groundY - 8, cx + 3, groundY - 6, 0xFFF7D154.toInt())
                gui.fill(cx + 6, groundY - 4, cx + 7, groundY, 0xFF4CA64C.toInt())
                gui.fill(cx + 5, groundY - 6, cx + 8, groundY - 4, 0xFF70B5FF.toInt())
            }
            BiomeVegetationPreset.CRIMSON_FUNGUS -> {
                gui.fill(cx - 1, groundY - 9, cx + 2, groundY, 0xFF7A2438.toInt())
                gui.fill(cx - 6, groundY - 14, cx + 7, groundY - 9, 0xFFA61C2C.toInt())
                gui.fill(cx + 2, groundY - 9, cx + 5, groundY - 7, 0xFFFFCA68.toInt())
            }
            BiomeVegetationPreset.WARPED_FUNGUS -> {
                gui.fill(cx - 1, groundY - 9, cx + 2, groundY, 0xFF1F6B6B.toInt())
                gui.fill(cx - 6, groundY - 14, cx + 7, groundY - 9, 0xFF139485.toInt())
                gui.fill(cx - 5, groundY - 9, cx - 2, groundY - 7, 0xFFFFCA68.toInt())
            }
        }
    }
}

class RealmTooltipComponent(
    private val data: RealmTooltipData,
) : ClientTooltipComponent {

    override fun getHeight(): Int = 66

    override fun getWidth(font: Font): Int {
        val realm = data.realm
        if (realm.biomeCount <= 0) return 168
        val biomeText = Component.translatable("miehex_revolution.tooltip.realm_blueprint.biomes", realm.biomeCount)
        val needed = 68 + font.width(biomeText) + 6 + realm.accentColors.size * 7
        return maxOf(168, needed)
    }

    override fun renderImage(font: Font, x: Int, y: Int, guiGraphics: GuiGraphics) {
        val realm = data.realm
        val timeSec = (Util.getMillis() % 60_000L) / 1000.0

        val boxX = x + 2
        val boxY = y + 2
        val boxSize = 58
        val cx = boxX + boxSize / 2
        val cy = boxY + boxSize / 2

        drawBevelFrame(guiGraphics, boxX - 1, boxY - 1, boxSize + 2, boxSize + 2, 0xFF4C3C7A.toInt(), 0xFF0E101E.toInt(), (0xFF shl 24) or realm.colorRgb)

        // Sky backdrop inside portal frame
        val skyPreset = realm.skyPresetKey?.let { RealmSkyPreset.fromKey(it) }
        val bgTop = darkenRgb(skyPresetColor(skyPreset), 0.36f)
        val bgBot = darkenRgb(realm.colorRgb, 0.24f)
        for (py in 0 until boxSize step 2) {
            val t = py.toFloat() / (boxSize - 1)
            val argb = (0xFF shl 24) or lerpRgb(bgTop, bgBot, t)
            guiGraphics.fill(boxX, boxY + py, boxX + boxSize, (boxY + py + 2).coerceAtMost(boxY + boxSize), argb)
        }

        // Animated swirling hexagonal rift points
        val outerR = 21.0
        val innerR = 13.0
        for (i in 0 until 12) {
            val a = timeSec * 1.1 + i * (2.0 * PI / 12.0)
            val px = cx + (cos(a) * outerR).roundToInt()
            val py = cy + (sin(a) * outerR).roundToInt()
            val c = if (i % 2 == 0) realm.colorRgb else brightenRgb(realm.colorRgb, 0.45f)
            guiGraphics.fill(px - 1, py - 1, px + 2, py + 2, (0xCC shl 24) or c)
        }
        for (i in 0 until 6) {
            val a = -timeSec * 1.7 + i * (2.0 * PI / 6.0)
            val px = cx + (cos(a) * innerR).roundToInt()
            val py = cy + (sin(a) * innerR).roundToInt()
            val accent = realm.accentColors.getOrNull(i % realm.accentColors.size.coerceAtLeast(1)) ?: 0xE2C4FF
            guiGraphics.fill(px - 1, py - 1, px + 2, py + 2, (0xEE shl 24) or accent)
        }

        // Core emblem: mini floating island for infinite terrain realms, or arcane diamond star for void realms
        val bob = (sin(timeSec * 2.8) * 1.5).roundToInt()
        if (realm.infinite) {
            val topCol = realm.accentColors.firstOrNull() ?: 0x62B85A
            guiGraphics.fill(cx - 7, cy - 2 + bob, cx + 7, cy + 1 + bob, (0xFF shl 24) or topCol)
            guiGraphics.fill(cx - 5, cy + 1 + bob, cx + 5, cy + 4 + bob, (0xFF shl 24) or darkenRgb(topCol, 0.62f))
            guiGraphics.fill(cx - 2, cy + 4 + bob, cx + 2, cy + 7 + bob, 0xFF565E6E.toInt())
        } else {
            val coreColor = (0xFF shl 24) or brightenRgb(realm.colorRgb, 0.50f)
            guiGraphics.fill(cx - 4, cy - 1 + bob, cx + 5, cy + 2 + bob, coreColor)
            guiGraphics.fill(cx - 1, cy - 4 + bob, cx + 2, cy + 5 + bob, coreColor)
            guiGraphics.fill(cx - 2, cy - 2 + bob, cx + 3, cy + 3 + bob, 0xFFFFFFFF.toInt())
        }

        // Right-hand info badges
        val infoX = boxX + boxSize + 6
        val lifeKey = if (realm.ephemeral) "miehex_revolution.tooltip.realm.ephemeral" else "miehex_revolution.tooltip.realm.persistent"
        val lifeAccent = if (realm.ephemeral) 0xFFFFB74D.toInt() else 0xFF62E6B8.toInt()
        drawInfoPill(guiGraphics, font, infoX, boxY + 1, 96, Component.translatable(lifeKey), lifeAccent)

        val modeKey = if (realm.infinite) "miehex_revolution.tooltip.realm.mode_infinite" else "miehex_revolution.tooltip.realm.mode_void"
        drawInfoPill(guiGraphics, font, infoX, boxY + 16, 96, Component.translatable(modeKey), (0xFF shl 24) or realm.colorRgb)

        val skyText = Component.translatable(
            "miehex_revolution.tooltip.realm.sky",
            realm.skyPresetKey ?: "auto",
        )
        guiGraphics.drawString(font, skyText, infoX + 2, boxY + 33, 0xB8C2D8, false)

        if (realm.biomeCount > 0) {
            val biomeText = Component.translatable("miehex_revolution.tooltip.realm_blueprint.biomes", realm.biomeCount)
            guiGraphics.drawString(font, biomeText, infoX + 2, boxY + 45, 0xD8B4FE, false)
            val dotsStartX = infoX + 2 + font.width(biomeText) + 5
            for (i in realm.accentColors.indices) {
                val sx = dotsStartX + i * 7
                guiGraphics.fill(sx, boxY + 46, sx + 5, boxY + 52, (0xFF shl 24) or realm.accentColors[i])
            }
        }
    }

    private fun drawInfoPill(gui: GuiGraphics, font: Font, x: Int, y: Int, w: Int, label: Component, accentArgb: Int) {
        gui.fill(x, y, x + w, y + 12, 0xCC1B1E2E.toInt())
        gui.fill(x, y, x + 2, y + 12, accentArgb)
        gui.drawString(font, label, x + 5, y + 2, 0xEAF2FF, false)
    }
}

private fun drawMapFrame(gui: GuiGraphics, x: Int, y: Int, w: Int, h: Int) {
    // Classic warm parchment-bronze outer rim + dark slate inner bevel (native MC cartography + Hex tone)
    gui.fill(x, y, x + w, y + h, 0xFF221D2E.toInt())
    gui.fill(x + 1, y + 1, x + w - 1, y + h - 1, 0xFF9C8458.toInt())
    gui.fill(x + 2, y + 2, x + w - 2, y + h - 2, 0xFFCFB888.toInt())
    gui.fill(x + 3, y + 3, x + w - 3, y + h - 3, 0xFF4C3E30.toInt())
    // Corner rivets
    val rivet = 0xFFEFE0B8.toInt()
    gui.fill(x + 1, y + 1, x + 3, y + 3, rivet)
    gui.fill(x + w - 3, y + 1, x + w - 1, y + 3, rivet)
    gui.fill(x + 1, y + h - 3, x + 3, y + h - 1, rivet)
    gui.fill(x + w - 3, y + h - 3, x + w - 1, y + h - 1, rivet)
}

private fun drawBevelFrame(
    gui: GuiGraphics,
    x: Int,
    y: Int,
    w: Int,
    h: Int,
    border: Int,
    inner: Int,
    highlight: Int,
) {
    gui.fill(x, y, x + w, y + h, border)
    gui.fill(x, y, x + w, y + 1, highlight)
    gui.fill(x, y, x + 1, y + h, highlight)
    gui.fill(x + 1, y + 1, x + w - 1, y + h - 1, inner)
}

private fun drawClippedRect(
    gui: GuiGraphics,
    rx: Int,
    ry: Int,
    rw: Int,
    rh: Int,
    clipX: Int,
    clipY: Int,
    clipW: Int,
    clipH: Int,
    argb: Int,
) {
    val x0 = rx.coerceAtLeast(clipX)
    val y0 = ry.coerceAtLeast(clipY)
    val x1 = (rx + rw).coerceAtMost(clipX + clipW)
    val y1 = (ry + rh).coerceAtMost(clipY + clipH)
    if (x1 > x0 && y1 > y0) {
        gui.fill(x0, y0, x1, y1, argb)
    }
}

private fun skyPresetColor(preset: RealmSkyPreset?): Int = when (preset) {
    RealmSkyPreset.DAY -> 0x78B6FF
    RealmSkyPreset.TWILIGHT, null -> 0x6F6AD8
    RealmSkyPreset.NIGHT -> 0x263464
    RealmSkyPreset.END -> 0xA86BF5
    RealmSkyPreset.NETHER -> 0xC84638
}

private fun luma(rgb: Int): Int {
    val r = (rgb ushr 16) and 0xFF
    val g = (rgb ushr 8) and 0xFF
    val b = rgb and 0xFF
    return ((0.299 * r) + (0.587 * g) + (0.114 * b)).roundToInt()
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

private fun brightenRgb(rgb: Int, towardWhite: Float): Int = lerpRgb(rgb, 0xFFFFFF, towardWhite)

private fun darkenRgb(rgb: Int, factor: Float): Int {
    val r = (((rgb ushr 16) and 0xFF) * factor).toInt().coerceIn(0, 255)
    val g = (((rgb ushr 8) and 0xFF) * factor).toInt().coerceIn(0, 255)
    val b = ((rgb and 0xFF) * factor).toInt().coerceIn(0, 255)
    return (r shl 16) or (g shl 8) or b
}

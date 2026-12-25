package cn.xm1221.MieHexRevolution.client.ideawork

import cn.xm1221.MieHexRevolution.ideawork.noise.NoiseChannel
import cn.xm1221.MieHexRevolution.ideawork.noise.RealmBiomeScale
import cn.xm1221.MieHexRevolution.ideawork.noise.RealmBlueprint
import cn.xm1221.MieHexRevolution.ideawork.noise.RealmSkyPreset
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.network.chat.Component

/**
 * Crisp integer-pixel visual glyphs and localized helpers for the 6 [NoiseChannel]s,
 * sky swatches, and feeder slots (replacing raw single-letter H/T/M/C/E/W codes).
 */
object RealmChannelGlyphs {

    fun channelAccentRgb(channel: NoiseChannel): Int = when (channel) {
        NoiseChannel.HEIGHT -> 0x9AD8FF
        NoiseChannel.TEMPERATURE -> 0xFF8866
        NoiseChannel.HUMIDITY -> 0x56C8FF
        NoiseChannel.CONTINENTS -> 0x82D87A
        NoiseChannel.EROSION -> 0xE2AF6C
        NoiseChannel.WEIRDNESS -> 0xCE90FF
    }

    fun shortName(channel: NoiseChannel): Component =
        Component.translatable("miehex_revolution.channel.${channel.key}.short")

    fun fullTooltip(channel: NoiseChannel): Component = shortName(channel)

    fun boundSummaryComponent(bp: RealmBlueprint): Component {
        if (bp.channels.isEmpty()) {
            return Component.translatable("miehex_revolution.channel.summary.void_none")
        }
        val names = Component.empty()
        var first = true
        for (ch in NoiseChannel.entries) {
            if (!bp.channels.containsKey(ch)) continue
            if (!first) names.append(Component.literal(" · "))
            names.append(shortName(ch))
            first = false
        }
        return if (bp.isVoid) {
            Component.translatable("miehex_revolution.channel.summary.void_with", names)
        } else {
            names
        }
    }

    /**
     * Draws a crisp 10×10 pixel-art glyph for [channel] at integer top-left `(x, y)`.
     * [active] selects illuminated vs muted empty-slot ink.
     */
    fun drawChannelIcon(gui: GuiGraphics, channel: NoiseChannel, x: Int, y: Int, active: Boolean) {
        val main = color(channelAccentRgb(channel), active, 1.0f)
        val light = color(mixWhite(channelAccentRgb(channel), 0.45f), active, 1.0f)
        val dark = color(scaleRgb(channelAccentRgb(channel), 0.58f), active, 1.0f)

        when (channel) {
            NoiseChannel.HEIGHT -> {
                gui.fill(x + 4, y + 1, x + 6, y + 2, light)
                gui.fill(x + 3, y + 2, x + 7, y + 3, light)
                gui.fill(x + 2, y + 3, x + 8, y + 5, main)
                gui.fill(x + 1, y + 5, x + 9, y + 7, main)
                gui.fill(x + 0, y + 7, x + 10, y + 9, dark)
                gui.fill(x + 7, y + 4, x + 9, y + 5, light)
            }
            NoiseChannel.TEMPERATURE -> {
                gui.fill(x + 4, y + 0, x + 6, y + 6, color(0xB8B0D0, active, 0.85f))
                gui.fill(x + 4, y + 2, x + 6, y + 6, main)
                gui.fill(x + 3, y + 6, x + 7, y + 9, main)
                gui.fill(x + 4, y + 7, x + 6, y + 8, light)
                gui.fill(x + 7, y + 1, x + 9, y + 2, dark)
                gui.fill(x + 7, y + 3, x + 8, y + 4, dark)
                gui.fill(x + 7, y + 5, x + 9, y + 6, dark)
            }
            NoiseChannel.HUMIDITY -> {
                gui.fill(x + 4, y + 1, x + 6, y + 2, main)
                gui.fill(x + 3, y + 2, x + 7, y + 4, main)
                gui.fill(x + 2, y + 4, x + 8, y + 7, main)
                gui.fill(x + 3, y + 7, x + 7, y + 9, dark)
                gui.fill(x + 3, y + 4, x + 4, y + 6, light)
            }
            NoiseChannel.CONTINENTS -> {
                val sea = color(0x4688E2, active, 0.9f)
                gui.fill(x + 0, y + 6, x + 10, y + 9, sea)
                gui.fill(x + 1, y + 7, x + 4, y + 8, light)
                gui.fill(x + 6, y + 7, x + 9, y + 8, light)
                gui.fill(x + 2, y + 3, x + 8, y + 6, main)
                gui.fill(x + 3, y + 2, x + 7, y + 3, light)
                gui.fill(x + 1, y + 5, x + 9, y + 6, dark)
            }
            NoiseChannel.EROSION -> {
                gui.fill(x + 0, y + 2, x + 4, y + 4, light)
                gui.fill(x + 6, y + 2, x + 10, y + 4, light)
                gui.fill(x + 0, y + 4, x + 3, y + 7, main)
                gui.fill(x + 7, y + 4, x + 10, y + 7, main)
                gui.fill(x + 0, y + 7, x + 10, y + 9, dark)
                gui.fill(x + 3, y + 6, x + 7, y + 7, main)
            }
            NoiseChannel.WEIRDNESS -> {
                gui.fill(x + 4, y + 1, x + 6, y + 9, main)
                gui.fill(x + 1, y + 4, x + 9, y + 6, main)
                gui.fill(x + 3, y + 3, x + 7, y + 7, light)
                gui.fill(x + 1, y + 1, x + 3, y + 3, dark)
                gui.fill(x + 7, y + 7, x + 9, y + 9, dark)
                gui.fill(x + 7, y + 1, x + 9, y + 2, dark)
                gui.fill(x + 1, y + 8, x + 3, y + 9, dark)
            }
        }
    }

    /** Draws a sky/pigment droplet icon inside the Sky Color imprint slot. */
    fun drawSkySlotIcon(gui: GuiGraphics, x: Int, y: Int, activeRgb: Int? = null) {
        val base = activeRgb ?: 0x70A8E8
        val active = activeRgb != null
        val rim = color(scaleRgb(base, 0.62f), active, 1.0f)
        val fill = color(base, active, 1.0f)
        val star = color(mixWhite(base, 0.55f), active, 1.0f)
        gui.fill(x + 3, y + 2, x + 7, y + 3, rim)
        gui.fill(x + 2, y + 3, x + 8, y + 7, fill)
        gui.fill(x + 3, y + 7, x + 7, y + 8, rim)
        gui.fill(x + 4, y + 4, x + 6, y + 6, star)
    }

    /**
     * Draws a crisp 10×10 pixel-art dial/clock icon inside the Chrono Cycle imprint slot:
     * - Fixed sky (End/Nether): dimmed slate dial
     * - Frozen (`dayCycleTicks <= 0`): cool indigo dial with pause bars
     * - Active cycling: warm gilded dial with hands indicating speed
     */
    fun drawChronoSlotIcon(gui: GuiGraphics, x: Int, y: Int, dayCycleTicks: Long, fixedSky: Boolean) {
        val cycling = !fixedSky && dayCycleTicks > 0L
        val rimRgb = when {
            fixedSky -> 0x625B78
            !cycling -> 0x8490B8
            dayCycleTicks == 24000L -> 0xD9A640
            dayCycleTicks < 24000L -> 0xFFE066
            else -> 0x76C8E8
        }
        val rim = color(rimRgb, !fixedSky, 1.0f)
        val face = color(if (cycling) 0x26203A else 0x1B182A, true, 1.0f)
        val hand = color(if (cycling) 0xFFF4C2 else 0xA8B4DC, !fixedSky, 1.0f)

        // Octagonal 10×10 dial bezel
        gui.fill(x + 3, y + 0, x + 7, y + 1, rim)
        gui.fill(x + 1, y + 1, x + 9, y + 2, rim)
        gui.fill(x + 0, y + 3, x + 10, y + 7, rim)
        gui.fill(x + 1, y + 2, x + 9, y + 8, rim)
        gui.fill(x + 1, y + 8, x + 9, y + 9, rim)
        gui.fill(x + 3, y + 9, x + 7, y + 10, rim)

        // Inner dial face
        gui.fill(x + 3, y + 1, x + 7, y + 9, face)
        gui.fill(x + 1, y + 3, x + 9, y + 7, face)
        gui.fill(x + 2, y + 2, x + 8, y + 8, face)

        if (fixedSky || !cycling) {
            // Pause glyph (||) inside frozen dial
            gui.fill(x + 3, y + 3, x + 4, y + 7, hand)
            gui.fill(x + 6, y + 3, x + 7, y + 7, hand)
        } else {
            // Pivot + hour/minute hands angled by relative speed
            gui.fill(x + 4, y + 4, x + 6, y + 6, hand)
            gui.fill(x + 4, y + 2, x + 5, y + 5, hand)
            when {
                dayCycleTicks < 24000L -> {
                    // Faster cycle: forward tilted hand + glint
                    gui.fill(x + 5, y + 3, x + 8, y + 4, hand)
                    gui.fill(x + 7, y + 2, x + 8, y + 3, rim)
                }
                dayCycleTicks > 24000L -> {
                    // Slower cycle: relaxed downward hand
                    gui.fill(x + 5, y + 5, x + 7, y + 7, hand)
                }
                else -> {
                    // Standard 1× cycle: crisp right hand
                    gui.fill(x + 5, y + 4, x + 8, y + 5, hand)
                }
            }
        }
    }

    /** Draws a crisp 7×7 left-arrow icon for returning from Noise Canvas to Cartography Map. */
    fun drawBackIcon(gui: GuiGraphics, x: Int, y: Int, enabled: Boolean) {
        val col = color(0xE8DCFF, enabled, 1.0f)
        gui.fill(x + 1, y + 3, x + 6, y + 4, col)
        gui.fill(x + 2, y + 2, x + 3, y + 5, col)
        gui.fill(x + 3, y + 1, x + 4, y + 2, col)
        gui.fill(x + 3, y + 5, x + 4, y + 6, col)
    }

    /** Draws a crisp 8×8 biome patch density icon (3×3 compact / 2×2 normal / 1×1 large). */
    fun drawBiomeScaleIcon(gui: GuiGraphics, scale: RealmBiomeScale, x: Int, y: Int, active: Boolean, enabled: Boolean) {
        val alphaScale = when {
            !enabled -> 0.40f
            active -> 1.0f
            else -> 0.65f
        }
        fun c(rgb: Int): Int {
            val r = (((rgb ushr 16) and 0xFF) * alphaScale).toInt().coerceIn(0, 255)
            val g = (((rgb ushr 8) and 0xFF) * alphaScale).toInt().coerceIn(0, 255)
            val b = ((rgb and 0xFF) * alphaScale).toInt().coerceIn(0, 255)
            return (0xFF shl 24) or (r shl 16) or (g shl 8) or b
        }
        val palette = intArrayOf(
            0x78C868, 0xE6C468, 0x64B8F0,
            0xE892C4, 0x62B870, 0xD88258,
            0x70D8C8, 0xB894F0, 0x9AD86A,
        )
        when (scale) {
            RealmBiomeScale.COMPACT -> {
                for (row in 0 until 3) {
                    for (col in 0 until 3) {
                        val px = x + col * 3
                        val py = y + row * 3
                        gui.fill(px, py, px + 2, py + 2, c(palette[row * 3 + col]))
                    }
                }
            }
            RealmBiomeScale.NORMAL -> {
                gui.fill(x + 0, y + 0, x + 3, y + 3, c(palette[0]))
                gui.fill(x + 5, y + 0, x + 8, y + 3, c(palette[1]))
                gui.fill(x + 0, y + 5, x + 3, y + 8, c(palette[2]))
                gui.fill(x + 5, y + 5, x + 8, y + 8, c(palette[3]))
            }
            RealmBiomeScale.LARGE -> {
                gui.fill(x + 0, y + 0, x + 8, y + 8, c(0x4E8E56))
                gui.fill(x + 1, y + 1, x + 7, y + 7, c(palette[0]))
                gui.fill(x + 1, y + 1, x + 4, y + 3, c(0xA4E896))
            }
        }
    }

    /** Draws an 8×8 water-droplet icon (blue when wet, crossed out when dry). */
    fun drawSeaToggleIcon(gui: GuiGraphics, x: Int, y: Int, wet: Boolean, enabled: Boolean) {
        val main = color(if (wet) 0x56B8FF else 0x8E88A4, enabled, if (wet) 1.0f else 0.72f)
        val light = color(if (wet) 0xB8E6FF else 0xB0AABF, enabled, if (wet) 1.0f else 0.72f)
        gui.fill(x + 3, y + 0, x + 5, y + 2, main)
        gui.fill(x + 2, y + 2, x + 6, y + 4, main)
        gui.fill(x + 1, y + 4, x + 7, y + 7, main)
        gui.fill(x + 2, y + 7, x + 6, y + 8, main)
        gui.fill(x + 2, y + 4, x + 3, y + 6, light)
        if (!wet) {
            val slash = color(0xE07A7A, enabled, 0.95f)
            for (i in 0 until 8) {
                gui.fill(x + i, y + i, x + i + 1, y + i + 1, slash)
            }
        }
    }

    /** Draws a crisp 7×8 padlock icon indicating a parameter locked after Genesis. */
    fun drawLockIcon(gui: GuiGraphics, x: Int, y: Int, dimmed: Boolean = false) {
        val shackle = if (dimmed) 0xFF6B6380.toInt() else 0xFFB8AEC8.toInt()
        val body = if (dimmed) 0xFF564F6C.toInt() else 0xFFD9A640.toInt()
        val bodyDark = if (dimmed) 0xFF3A354A.toInt() else 0xFF8C6622.toInt()
        val keyhole = 0xFF1A1628.toInt()
        gui.fill(x + 2, y + 0, x + 5, y + 1, shackle)
        gui.fill(x + 1, y + 1, x + 2, y + 3, shackle)
        gui.fill(x + 5, y + 1, x + 6, y + 3, shackle)
        gui.fill(x + 0, y + 3, x + 7, y + 8, bodyDark)
        gui.fill(x + 1, y + 4, x + 6, y + 7, body)
        gui.fill(x + 3, y + 5, x + 4, y + 7, keyhole)
    }

    /** Draws a crisp 7×7 pixel-art icon for each [RealmSkyPreset] (Cycle / Day / Twilight / Night / End / Nether). */
    fun drawSkyPresetIcon(gui: GuiGraphics, preset: RealmSkyPreset, x: Int, y: Int, active: Boolean, enabled: Boolean) {
        val lit = active || enabled
        val dim = if (!enabled && !active) 0.42f else if (active) 1.0f else 0.74f
        fun c(rgb: Int): Int = color(rgb, lit, dim)
        when (preset) {
            RealmSkyPreset.CYCLE -> {
                // Split sun (left/gold) + moon (right/silver-blue) representing active day-night cycle
                val sun = c(0xFFE066)
                val moon = c(0x9AC4FF)
                val ring = c(0xD8C4FF)
                gui.fill(x + 2, y + 0, x + 5, y + 1, ring)
                gui.fill(x + 2, y + 6, x + 5, y + 7, ring)
                gui.fill(x + 1, y + 1, x + 4, y + 6, sun)
                gui.fill(x + 0, y + 2, x + 1, y + 5, sun)
                gui.fill(x + 4, y + 1, x + 6, y + 6, moon)
                gui.fill(x + 6, y + 2, x + 7, y + 5, moon)
                gui.fill(x + 4, y + 2, x + 5, y + 5, c(0x28223C))
            }
            RealmSkyPreset.DAY -> {
                val sun = c(0xFFE066)
                val ray = c(0xFFF6B8)
                gui.fill(x + 2, y + 2, x + 5, y + 5, sun)
                gui.fill(x + 3, y + 0, x + 4, y + 1, ray)
                gui.fill(x + 3, y + 6, x + 4, y + 7, ray)
                gui.fill(x + 0, y + 3, x + 1, y + 4, ray)
                gui.fill(x + 6, y + 3, x + 7, y + 4, ray)
                gui.fill(x + 1, y + 1, x + 2, y + 2, ray)
                gui.fill(x + 5, y + 1, x + 6, y + 2, ray)
                gui.fill(x + 1, y + 5, x + 2, y + 6, ray)
                gui.fill(x + 5, y + 5, x + 6, y + 6, ray)
            }
            RealmSkyPreset.TWILIGHT -> {
                val sun = c(0xFF9E58)
                val glow = c(0xC878D8)
                val horizon = c(0x5A4678)
                gui.fill(x + 2, y + 1, x + 5, y + 4, sun)
                gui.fill(x + 1, y + 3, x + 6, y + 4, glow)
                gui.fill(x + 0, y + 4, x + 7, y + 5, glow)
                gui.fill(x + 0, y + 5, x + 7, y + 7, horizon)
            }
            RealmSkyPreset.NIGHT -> {
                val moon = c(0xB8D4FF)
                val star = c(0xEEF4FF)
                gui.fill(x + 2, y + 1, x + 5, y + 2, moon)
                gui.fill(x + 1, y + 2, x + 3, y + 5, moon)
                gui.fill(x + 2, y + 5, x + 5, y + 6, moon)
                gui.fill(x + 5, y + 1, x + 6, y + 2, star)
                gui.fill(x + 5, y + 3, x + 6, y + 4, star)
            }
            RealmSkyPreset.END -> {
                val outer = c(0xA86AE8)
                val core = c(0xF0D8FF)
                gui.fill(x + 3, y + 0, x + 4, y + 7, outer)
                gui.fill(x + 0, y + 3, x + 7, y + 4, outer)
                gui.fill(x + 2, y + 2, x + 5, y + 5, outer)
                gui.fill(x + 3, y + 3, x + 4, y + 4, core)
            }
            RealmSkyPreset.NETHER -> {
                val flame = c(0xE84C3D)
                val hot = c(0xFFAE42)
                gui.fill(x + 3, y + 0, x + 4, y + 2, flame)
                gui.fill(x + 2, y + 1, x + 5, y + 4, flame)
                gui.fill(x + 1, y + 3, x + 6, y + 6, flame)
                gui.fill(x + 2, y + 6, x + 5, y + 7, flame)
                gui.fill(x + 3, y + 3, x + 4, y + 6, hot)
            }
        }
    }

    /** Draws a compact 8×6 blueprint/eye icon for toggling the Sanctum multiblock projection. */
    fun drawGuideIcon(gui: GuiGraphics, x: Int, y: Int, active: Boolean) {
        val col = color(if (active) 0x7CE8FF else 0xB8A8DF, true, 1.0f)
        val core = color(if (active) 0xE8FAFF else 0x8A7BB4, true, 1.0f)
        gui.fill(x + 2, y + 0, x + 6, y + 1, col)
        gui.fill(x + 1, y + 1, x + 7, y + 2, col)
        gui.fill(x + 0, y + 2, x + 8, y + 4, col)
        gui.fill(x + 1, y + 4, x + 7, y + 5, col)
        gui.fill(x + 2, y + 5, x + 6, y + 6, col)
        gui.fill(x + 3, y + 2, x + 5, y + 4, core)
    }

    /** Draws a crisp 7×7 dice icon for generating or rerolling a channel's procedural noise seed. */
    fun drawDiceIcon(gui: GuiGraphics, x: Int, y: Int, enabled: Boolean) {
        val frame = color(0xD8B4FE, enabled, 1.0f)
        val pip = color(0xFFF6D6, enabled, 1.0f)
        gui.fill(x + 0, y + 0, x + 7, y + 1, frame)
        gui.fill(x + 0, y + 6, x + 7, y + 7, frame)
        gui.fill(x + 0, y + 1, x + 1, y + 6, frame)
        gui.fill(x + 6, y + 1, x + 7, y + 6, frame)
        gui.fill(x + 1, y + 1, x + 2, y + 2, pip)
        gui.fill(x + 3, y + 3, x + 4, y + 4, pip)
        gui.fill(x + 5, y + 5, x + 6, y + 6, pip)
    }

    /** Draws a crisp 7×7 wave icon for cycling noise wavelength. */
    fun drawWaveIcon(gui: GuiGraphics, x: Int, y: Int, enabled: Boolean) {
        val col = color(0xB8E6FF, enabled, 1.0f)
        gui.fill(x + 0, y + 3, x + 1, y + 4, col)
        gui.fill(x + 1, y + 2, x + 3, y + 3, col)
        gui.fill(x + 3, y + 3, x + 4, y + 4, col)
        gui.fill(x + 4, y + 4, x + 6, y + 5, col)
        gui.fill(x + 6, y + 3, x + 7, y + 4, col)
    }

    /** Draws a crisp 7×7 undo-arrow icon for the noise canvas. */
    fun drawUndoIcon(gui: GuiGraphics, x: Int, y: Int, enabled: Boolean) {
        val col = color(0xFFE699, enabled, 1.0f)
        gui.fill(x + 1, y + 2, x + 2, y + 3, col)
        gui.fill(x + 2, y + 1, x + 3, y + 4, col)
        gui.fill(x + 3, y + 2, x + 6, y + 3, col)
        gui.fill(x + 5, y + 3, x + 6, y + 5, col)
        gui.fill(x + 2, y + 5, x + 6, y + 6, col)
    }

    /** Draws a crisp 7×7 clear-strokes `×` icon for the noise canvas. */
    fun drawClearCanvasIcon(gui: GuiGraphics, x: Int, y: Int, enabled: Boolean) {
        val col = color(0xF08A8A, enabled, 1.0f)
        for (i in 0 until 5) {
            gui.fill(x + 1 + i, y + 1 + i, x + 2 + i, y + 2 + i, col)
            gui.fill(x + 5 - i, y + 1 + i, x + 6 - i, y + 2 + i, col)
        }
    }

    /** Draws a crisp inward funnel / deposit icon inside an empty Feeder slot. */
    fun drawFeederIcon(gui: GuiGraphics, x: Int, y: Int, highlight: Boolean) {
        val main = if (highlight) 0xFFE2BE62.toInt() else 0xFF7D6E52.toInt()
        val bright = if (highlight) 0xFFFFE699.toInt() else 0xFFA29274.toInt()
        gui.fill(x + 4, y + 1, x + 6, y + 5, bright)
        gui.fill(x + 2, y + 4, x + 8, y + 5, main)
        gui.fill(x + 3, y + 5, x + 7, y + 6, main)
        gui.fill(x + 4, y + 6, x + 6, y + 7, bright)
        gui.fill(x + 1, y + 8, x + 9, y + 9, main)
    }

    /**
     * Draws a crisp multi-stop horizontal sky swatch bar (supports single dye or multi-color Hex Pigment).
     */
    fun drawSkySwatchBar(gui: GuiGraphics, x: Int, y: Int, w: Int, h: Int, colors: List<Int>, fallbackRgb: Int) {
        gui.fill(x, y, x + w, y + h, 0xFF3D345C.toInt())
        val innerX = x + 1
        val innerY = y + 1
        val innerW = (w - 2).coerceAtLeast(1)
        val innerH = (h - 2).coerceAtLeast(1)
        val palette = if (colors.isNotEmpty()) colors else listOf(fallbackRgb)
        val count = palette.size
        for (i in 0 until count) {
            val sx0 = innerX + (innerW * i) / count
            val sx1 = innerX + (innerW * (i + 1)) / count
            if (sx1 > sx0) {
                gui.fill(sx0, innerY, sx1, innerY + innerH, (0xFF shl 24) or (palette[i] and 0xFFFFFF))
            }
        }
    }

    private fun color(rgb: Int, active: Boolean, mult: Float): Int {
        val scale = (if (active) 1.0f else 0.44f) * mult
        val r = (((rgb ushr 16) and 0xFF) * scale).toInt().coerceIn(0, 255)
        val g = (((rgb ushr 8) and 0xFF) * scale).toInt().coerceIn(0, 255)
        val b = ((rgb and 0xFF) * scale).toInt().coerceIn(0, 255)
        return (0xFF shl 24) or (r shl 16) or (g shl 8) or b
    }

    private fun mixWhite(rgb: Int, t: Float): Int {
        val r = (((rgb ushr 16) and 0xFF) + (255 - ((rgb ushr 16) and 0xFF)) * t).toInt().coerceIn(0, 255)
        val g = (((rgb ushr 8) and 0xFF) + (255 - ((rgb ushr 8) and 0xFF)) * t).toInt().coerceIn(0, 255)
        val b = ((rgb and 0xFF) + (255 - (rgb and 0xFF)) * t).toInt().coerceIn(0, 255)
        return (r shl 16) or (g shl 8) or b
    }

    private fun scaleRgb(rgb: Int, s: Float): Int {
        val r = (((rgb ushr 16) and 0xFF) * s).toInt().coerceIn(0, 255)
        val g = (((rgb ushr 8) and 0xFF) * s).toInt().coerceIn(0, 255)
        val b = ((rgb and 0xFF) * s).toInt().coerceIn(0, 255)
        return (r shl 16) or (g shl 8) or b
    }
}

package cn.xm1221.MieHexRevolution.client.ideawork

import cn.xm1221.MieHexRevolution.Miehex_revolution
import cn.xm1221.ideawork.api.vfx.BuiltinVfxPresets
import cn.xm1221.ideawork.api.vfx.VfxClientContext
import cn.xm1221.ideawork.api.vfx.VfxRenderer
import net.minecraft.resources.ResourceLocation
import net.minecraft.sounds.SoundEvents
import net.minecraft.sounds.SoundSource
import kotlin.math.roundToInt

/**
 * Client VFX director routing IdeaWork cues directly to directed 3D spatial staging in
 * [GenesisWorldVfxRenderer] and tactile camera impulses in [RealmCinematicDirector] —
 * zero particle spam, zero generic glowing ribbon rings.
 */
object HexGenesisVfxRenderer : VfxRenderer {
    override val id: ResourceLocation = Miehex_revolution.id("hex_genesis_vfx")
    override val priority: Int = 100

    private const val FALLBACK_RGB = 0xB388FF
    private val supportedPresets = BuiltinVfxPresets.ALL.toSet()

    override fun supports(presetId: ResourceLocation): Boolean = supportedPresets.contains(presetId)

    override fun isAvailable(): Boolean = true

    override fun renderTick(context: VfxClientContext) {
        val rgb = if (context.hasCustomColor) context.colorRgb and 0xFFFFFF else FALLBACK_RGB
        val accentRgb = brightenRgb(rgb, 0.42f)
        val level = context.level
        val a = context.anchor

        GenesisWorldVfxRenderer.submit(
            instanceId = context.instanceId,
            presetId = context.presetId,
            dimensionId = level.dimension().location(),
            anchor = a,
            radius = context.radius,
            durationTicks = context.durationTicks,
            seed = context.seed,
            primaryRgb = rgb,
            accentRgb = accentRgb,
            elapsedTicks = context.elapsedTicks,
        )

        if (context.elapsedTicks == 0) {
            when (context.presetId) {
                BuiltinVfxPresets.GENESIS_RIFT -> {
                    level.playLocalSound(a.x, a.y, a.z, SoundEvents.GLASS_BREAK, SoundSource.AMBIENT, 0.72f, 0.56f, false)
                    RealmCinematicDirector.triggerCameraTremor(0.80f, 380L, a, maxDist = 18.0)
                }
                BuiltinVfxPresets.GENESIS_BLOOM ->
                    level.playLocalSound(a.x, a.y, a.z, SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.AMBIENT, 0.75f, 1.22f, false)
                BuiltinVfxPresets.DIMENSIONAL_COLLAPSE -> {
                    level.playLocalSound(a.x, a.y, a.z, SoundEvents.RESPAWN_ANCHOR_DEPLETE.value(), SoundSource.AMBIENT, 0.85f, 0.55f, false)
                    RealmCinematicDirector.triggerCameraTremor(1.10f, 520L, a, maxDist = 24.0)
                }
                else -> {}
            }
        }
    }

    private fun brightenRgb(rgb: Int, towardWhite: Float): Int {
        val r = (((rgb ushr 16) and 0xFF) + (255 - ((rgb ushr 16) and 0xFF)) * towardWhite).roundToInt().coerceIn(0, 255)
        val g = (((rgb ushr 8) and 0xFF) + (255 - ((rgb ushr 8) and 0xFF)) * towardWhite).roundToInt().coerceIn(0, 255)
        val b = ((rgb and 0xFF) + (255 - (rgb and 0xFF)) * towardWhite).roundToInt().coerceIn(0, 255)
        return (r shl 16) or (g shl 8) or b
    }
}

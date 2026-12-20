package cn.xm1221.MieHexRevolution.client.ideawork

import at.petrak.hexcasting.common.particles.ConjureParticleOptions
import cn.xm1221.MieHexRevolution.Miehex_revolution
import cn.xm1221.ideawork.api.vfx.BuiltinVfxPresets
import cn.xm1221.ideawork.api.vfx.VfxClientContext
import cn.xm1221.ideawork.api.vfx.VfxRenderer
import net.minecraft.resources.ResourceLocation
import net.minecraft.sounds.SoundEvents
import net.minecraft.sounds.SoundSource
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * High-priority client VFX renderer routing IdeaWork's 5 genesis presets directly to
 * [GenesisWorldVfxRenderer] for unrestrained additive 3D world-space geometry, paired with
 * ambient audio cues and minimal accent Conjure wisps.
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
        val accentRgb = brightenRgb(rgb, 0.45f)

        // Submit to the unrestrained 3D additive world renderer
        GenesisWorldVfxRenderer.submit(
            instanceId = context.instanceId,
            presetId = context.presetId,
            dimensionId = context.level.dimension().location(),
            anchor = context.anchor,
            radius = context.radius,
            durationTicks = context.durationTicks,
            seed = context.seed,
            primaryRgb = rgb,
            accentRgb = accentRgb,
            elapsedTicks = context.elapsedTicks,
        )

        val level = context.level
        val a = context.anchor
        if (context.elapsedTicks == 0) {
            when (context.presetId) {
                BuiltinVfxPresets.GENESIS_RIFT ->
                    level.playLocalSound(a.x, a.y, a.z, SoundEvents.PORTAL_TRIGGER, SoundSource.AMBIENT, 0.75f, 1.0f, false)
                BuiltinVfxPresets.GENESIS_BLOOM ->
                    level.playLocalSound(a.x, a.y, a.z, SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.AMBIENT, 0.85f, 1.15f, false)
                BuiltinVfxPresets.DIMENSIONAL_COLLAPSE ->
                    level.playLocalSound(a.x, a.y, a.z, SoundEvents.ENDERMAN_TELEPORT, SoundSource.AMBIENT, 0.8f, 0.72f, false)
                else -> {}
            }
        }
        if (context.presetId == BuiltinVfxPresets.TERRA_PULSE && context.elapsedTicks % 16 == 0) {
            level.playLocalSound(a.x, a.y, a.z, SoundEvents.AMETHYST_BLOCK_PLACE, SoundSource.AMBIENT, 0.45f, 1.05f, false)
        }

        // Light accent wisps strictly as atmospheric complement to the 3D geometry
        if (context.elapsedTicks % 3 == 0) {
            val conjure = ConjureParticleOptions((0xFF shl 24) or accentRgb)
            val ang = context.elapsedTicks * 0.25
            val r = (context.radius * 0.45).coerceAtLeast(0.8)
            level.addParticle(
                conjure,
                a.x + cos(ang) * r,
                a.y + 0.6 + (context.elapsedTicks % 12) * 0.14,
                a.z + sin(ang) * r,
                0.0,
                0.04,
                0.0,
            )
            if (context.presetId == BuiltinVfxPresets.GENESIS_RIFT) {
                level.addParticle(
                    conjure,
                    a.x + cos(ang + PI) * r * 0.7,
                    a.y + 1.2 + (context.elapsedTicks % 15) * 0.22,
                    a.z + sin(ang + PI) * r * 0.7,
                    0.0,
                    0.09,
                    0.0,
                )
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

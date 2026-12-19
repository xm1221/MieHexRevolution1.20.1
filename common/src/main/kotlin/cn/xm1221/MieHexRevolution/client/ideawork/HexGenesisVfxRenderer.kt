package cn.xm1221.MieHexRevolution.client.ideawork

import at.petrak.hexcasting.common.particles.ConjureParticleOptions
import cn.xm1221.MieHexRevolution.Miehex_revolution
import cn.xm1221.ideawork.api.vfx.BuiltinVfxPresets
import cn.xm1221.ideawork.api.vfx.VfxClientContext
import cn.xm1221.ideawork.api.vfx.VfxRenderer
import net.minecraft.core.particles.ParticleOptions
import net.minecraft.core.particles.ParticleTypes
import net.minecraft.resources.ResourceLocation
import net.minecraft.sounds.SoundEvents
import net.minecraft.sounds.SoundSource
import java.util.Random
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * High-priority client VFX renderer bridging IdeaWork's 5 genesis presets to Hex Casting
 * Conjure particles arranged in hexagonal arcane geometry tinted with the caster's Pigment RGB.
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
        val conjure = ConjureParticleOptions((0xFF shl 24) or rgb)
        val accentRgb = brightenRgb(rgb, 0.45f)
        val conjureAccent = ConjureParticleOptions((0xFF shl 24) or accentRgb)
        val scale = (context.tier.densityScale * context.intensity).coerceIn(0.25f, 4.0f)
        val random = Random(context.seed xor (context.elapsedTicks.toLong() * 0x9E3779B97F4A7C15UL.toLong()))

        when (context.presetId) {
            BuiltinVfxPresets.GENESIS_RIFT -> renderRift(context, conjure, conjureAccent, scale, random)
            BuiltinVfxPresets.TERRA_PULSE -> renderPulse(context, conjure, conjureAccent, scale, random)
            BuiltinVfxPresets.REALM_SHIMMER -> renderShimmer(context, conjure, conjureAccent, scale, random)
            BuiltinVfxPresets.GENESIS_BLOOM -> renderBloom(context, conjure, conjureAccent, scale, random)
            BuiltinVfxPresets.DIMENSIONAL_COLLAPSE -> renderCollapse(context, conjure, conjureAccent, scale, random)
        }
    }

    private fun renderRift(
        ctx: VfxClientContext,
        conjure: ParticleOptions,
        accent: ParticleOptions,
        scale: Float,
        random: Random,
    ) {
        val level = ctx.level
        val a = ctx.anchor
        val t = ctx.easedProgress
        val outerR = (ctx.radius * (1.0 - t * 0.45)).coerceAtLeast(0.8)
        val spin = ctx.elapsedTicks * 0.16

        // Double counter-rotating hexagonal arcane sigil rings
        emitHexPerimeter(level, conjure, a.x, a.y + 0.15, a.z, outerR, spin, (2 * scale).roundToInt().coerceAtLeast(1))
        emitHexPerimeter(level, accent, a.x, a.y + 0.85 + t * 1.1, a.z, outerR * 0.62, -spin * 1.45, (2 * scale).roundToInt().coerceAtLeast(1))

        // Rising central dimensional rift helix
        val count = (12 * scale).roundToInt().coerceAtLeast(4)
        for (i in 0 until count) {
            val angle = spin * 1.8 + (i.toDouble() / count) * 2.0 * PI
            val r = outerR * (0.25 + 0.55 * random.nextDouble())
            val px = a.x + cos(angle) * r
            val pz = a.z + sin(angle) * r
            val py = a.y + random.nextDouble() * (1.8 + t * 1.8)
            level.addParticle(conjure, px, py, pz, (a.x - px) * 0.055, 0.09, (a.z - pz) * 0.055)
            if (i % 3 == 0) {
                level.addParticle(ParticleTypes.END_ROD, px, py + 0.25, pz, 0.0, 0.07, 0.0)
            }
        }
        if (ctx.elapsedTicks == 0) {
            level.playLocalSound(a.x, a.y, a.z, SoundEvents.PORTAL_TRIGGER, SoundSource.AMBIENT, 0.65f, 1.05f, false)
        }
    }

    private fun renderPulse(
        ctx: VfxClientContext,
        conjure: ParticleOptions,
        accent: ParticleOptions,
        scale: Float,
        random: Random,
    ) {
        val level = ctx.level
        val a = ctx.anchor
        val ringR = (ctx.radius * ctx.easedProgress).coerceAtLeast(0.5f).toDouble()
        val spin = ctx.elapsedTicks * 0.05
        emitHexPerimeter(level, conjure, a.x, a.y + 0.25, a.z, ringR, spin, (3 * scale).roundToInt().coerceAtLeast(1))
        for (v in 0 until 6) {
            val ang = spin + v * (PI / 3.0)
            val vx = a.x + cos(ang) * ringR
            val vz = a.z + sin(ang) * ringR
            level.addParticle(accent, vx, a.y + 0.35 + random.nextDouble() * 0.3, vz, cos(ang) * 0.06, 0.05, sin(ang) * 0.06)
        }
        if (ctx.elapsedTicks % 15 == 0) {
            level.playLocalSound(a.x, a.y, a.z, SoundEvents.AMETHYST_CLUSTER_PLACE, SoundSource.AMBIENT, 0.5f, 1.0f, false)
        }
    }

    private fun renderShimmer(
        ctx: VfxClientContext,
        conjure: ParticleOptions,
        accent: ParticleOptions,
        scale: Float,
        random: Random,
    ) {
        val level = ctx.level
        val a = ctx.anchor
        val spin = ctx.elapsedTicks * 0.14
        // Soft helical arrival pillar
        for (s in 0 until 2) {
            val ang = spin + s * PI
            val r = (ctx.radius * 0.32).coerceIn(0.6, 2.2)
            val px = a.x + cos(ang) * r
            val pz = a.z + sin(ang) * r
            val py = a.y + ((ctx.elapsedTicks * 0.14 + s * 1.4) % 2.8)
            level.addParticle(accent, px, py, pz, 0.0, 0.04, 0.0)
        }
        val count = (12 * scale).roundToInt().coerceAtLeast(4)
        for (i in 0 until count) {
            val px = a.x + (random.nextDouble() - 0.5) * ctx.radius * 1.7
            val py = a.y + random.nextDouble() * (ctx.radius * 0.65).coerceAtLeast(2.0)
            val pz = a.z + (random.nextDouble() - 0.5) * ctx.radius * 1.7
            level.addParticle(conjure, px, py, pz, 0.0, 0.045, 0.0)
            if (i % 6 == 0) {
                level.addParticle(ParticleTypes.ENCHANT, px, py + 0.5, pz, 0.0, 0.02, 0.0)
            }
        }
    }

    private fun renderBloom(
        ctx: VfxClientContext,
        conjure: ParticleOptions,
        accent: ParticleOptions,
        scale: Float,
        random: Random,
    ) {
        val level = ctx.level
        val a = ctx.anchor
        val t = ctx.easedProgress
        // Expanding equatorial hex bloom ring
        val ringR = (0.4 + ctx.radius * t * 1.15)
        emitHexPerimeter(level, accent, a.x, a.y + 0.6, a.z, ringR, ctx.elapsedTicks * 0.12, (2 * scale).roundToInt().coerceAtLeast(1))

        val count = (20 * scale).roundToInt().coerceAtLeast(6)
        for (i in 0 until count) {
            val theta = random.nextDouble() * 2.0 * PI
            val phi = (random.nextDouble() - 0.35) * PI * 0.65
            val speed = 0.09 + random.nextDouble() * 0.15
            val vx = cos(theta) * cos(phi) * speed
            val vy = sin(phi) * speed + 0.045
            val vz = sin(theta) * cos(phi) * speed
            level.addParticle(if (i % 3 == 0) accent else conjure, a.x, a.y + 0.5, a.z, vx, vy, vz)
            if (i % 4 == 0) {
                level.addParticle(ParticleTypes.END_ROD, a.x, a.y + 0.5, a.z, vx * 0.72, vy * 0.72, vz * 0.72)
            }
        }
        if (ctx.elapsedTicks == 0) {
            level.playLocalSound(a.x, a.y, a.z, SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.AMBIENT, 0.8f, 1.15f, false)
        }
    }

    private fun renderCollapse(
        ctx: VfxClientContext,
        conjure: ParticleOptions,
        accent: ParticleOptions,
        scale: Float,
        random: Random,
    ) {
        val level = ctx.level
        val a = ctx.anchor
        val inv = (1.0f - ctx.easedProgress).coerceIn(0.05f, 1.0f)
        // Imploding hexagonal fracture ring
        emitHexPerimeter(level, accent, a.x, a.y + 0.5, a.z, ctx.radius * inv.toDouble(), -ctx.elapsedTicks * 0.22, (2 * scale).roundToInt().coerceAtLeast(1))

        val count = (20 * scale).roundToInt().coerceAtLeast(6)
        for (i in 0 until count) {
            val angle = random.nextDouble() * 2.0 * PI
            val r = ctx.radius * inv * (0.5 + 0.5 * random.nextDouble())
            val px = a.x + cos(angle) * r
            val pz = a.z + sin(angle) * r
            val py = a.y + (random.nextDouble() - 0.5) * ctx.radius * inv
            val vx = (a.x - px) * 0.14
            val vy = (a.y - py) * 0.14
            val vz = (a.z - pz) * 0.14
            level.addParticle(conjure, px, py, pz, vx, vy, vz)
            if (i % 3 == 0) {
                level.addParticle(ParticleTypes.REVERSE_PORTAL, px, py, pz, vx, vy, vz)
            }
        }
        if (ctx.elapsedTicks == 0) {
            level.playLocalSound(a.x, a.y, a.z, SoundEvents.ENDERMAN_TELEPORT, SoundSource.AMBIENT, 0.7f, 0.75f, false)
        }
    }

    private fun emitHexPerimeter(
        level: net.minecraft.world.level.Level,
        particle: ParticleOptions,
        cx: Double,
        cy: Double,
        cz: Double,
        radius: Double,
        rotRad: Double,
        pointsPerEdge: Int,
    ) {
        val steps = pointsPerEdge.coerceIn(1, 6)
        for (edge in 0 until 6) {
            val a0 = rotRad + edge * (PI / 3.0)
            val a1 = rotRad + (edge + 1) * (PI / 3.0)
            val x0 = cx + cos(a0) * radius
            val z0 = cz + sin(a0) * radius
            val x1 = cx + cos(a1) * radius
            val z1 = cz + sin(a1) * radius
            for (s in 0 until steps) {
                val u = s.toDouble() / steps
                val px = x0 + (x1 - x0) * u
                val pz = z0 + (z1 - z0) * u
                level.addParticle(particle, px, cy, pz, 0.0, 0.015, 0.0)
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

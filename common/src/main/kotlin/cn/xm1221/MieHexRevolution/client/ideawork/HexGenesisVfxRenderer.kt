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
 * Conjure particles tinted with the caster's Pigment RGB.
 */
object HexGenesisVfxRenderer : VfxRenderer {
    override val id: ResourceLocation = Miehex_revolution.id("hex_genesis_vfx")
    override val priority: Int = 100

    private const val FALLBACK_RGB = 0xB388FF
    private val supportedPresets = BuiltinVfxPresets.ALL.toSet()

    override fun supports(presetId: ResourceLocation): Boolean = supportedPresets.contains(presetId)

    override fun isAvailable(): Boolean = true

    override fun renderTick(context: VfxClientContext) {
        val rgb = if (context.hasCustomColor) context.colorRgb else FALLBACK_RGB
        val conjure = ConjureParticleOptions((0xFF shl 24) or (rgb and 0xFFFFFF))
        val scale = (context.tier.densityScale * context.intensity).coerceIn(0.25f, 4.0f)
        val random = Random(context.seed xor (context.elapsedTicks.toLong() * 0x9E3779B97F4A7C15UL.toLong()))

        when (context.presetId) {
            BuiltinVfxPresets.GENESIS_RIFT -> renderRift(context, conjure, scale, random)
            BuiltinVfxPresets.TERRA_PULSE -> renderPulse(context, conjure, scale, random)
            BuiltinVfxPresets.REALM_SHIMMER -> renderShimmer(context, conjure, scale, random)
            BuiltinVfxPresets.GENESIS_BLOOM -> renderBloom(context, conjure, scale, random)
            BuiltinVfxPresets.DIMENSIONAL_COLLAPSE -> renderCollapse(context, conjure, scale, random)
        }
    }

    private fun renderRift(ctx: VfxClientContext, conjure: ParticleOptions, scale: Float, random: Random) {
        val level = ctx.level
        val a = ctx.anchor
        val t = ctx.easedProgress
        val count = (16 * scale).roundToInt().coerceAtLeast(4)
        val spin = ctx.elapsedTicks * 0.28

        for (i in 0 until count) {
            val angle = spin + (i.toDouble() / count) * 2.0 * PI
            val r = ctx.radius * (1.0 - t * 0.68) * (0.45 + 0.55 * random.nextDouble())
            val px = a.x + cos(angle) * r
            val pz = a.z + sin(angle) * r
            val py = a.y + (random.nextDouble() - 0.3) * 1.6
            level.addParticle(conjure, px, py, pz, (a.x - px) * 0.05, 0.07, (a.z - pz) * 0.05)
            if (i % 4 == 0) {
                level.addParticle(ParticleTypes.END_ROD, px, py + 0.3, pz, 0.0, 0.06, 0.0)
            }
        }
        if (ctx.elapsedTicks == 0) {
            level.playLocalSound(a.x, a.y, a.z, SoundEvents.PORTAL_TRIGGER, SoundSource.AMBIENT, 0.65f, 1.05f, false)
        }
    }

    private fun renderPulse(ctx: VfxClientContext, conjure: ParticleOptions, scale: Float, random: Random) {
        val level = ctx.level
        val a = ctx.anchor
        val ringR = (ctx.radius * ctx.easedProgress).coerceAtLeast(0.5f)
        val count = (22 * scale).roundToInt().coerceAtLeast(6)
        for (i in 0 until count) {
            val angle = (i.toDouble() / count) * 2.0 * PI + ctx.elapsedTicks * 0.05
            val px = a.x + cos(angle) * ringR
            val pz = a.z + sin(angle) * ringR
            val py = a.y + 0.2 + random.nextDouble() * 0.4
            level.addParticle(conjure, px, py, pz, cos(angle) * 0.06, 0.03, sin(angle) * 0.06)
        }
        if (ctx.elapsedTicks % 15 == 0) {
            level.playLocalSound(a.x, a.y, a.z, SoundEvents.AMETHYST_CLUSTER_PLACE, SoundSource.AMBIENT, 0.5f, 1.0f, false)
        }
    }

    private fun renderShimmer(ctx: VfxClientContext, conjure: ParticleOptions, scale: Float, random: Random) {
        val level = ctx.level
        val a = ctx.anchor
        val count = (14 * scale).roundToInt().coerceAtLeast(4)
        for (i in 0 until count) {
            val px = a.x + (random.nextDouble() - 0.5) * ctx.radius * 1.8
            val py = a.y + random.nextDouble() * (ctx.radius * 0.6).coerceAtLeast(2.0)
            val pz = a.z + (random.nextDouble() - 0.5) * ctx.radius * 1.8
            level.addParticle(conjure, px, py, pz, 0.0, 0.04, 0.0)
        }
    }

    private fun renderBloom(ctx: VfxClientContext, conjure: ParticleOptions, scale: Float, random: Random) {
        val level = ctx.level
        val a = ctx.anchor
        val count = (24 * scale).roundToInt().coerceAtLeast(6)
        for (i in 0 until count) {
            val theta = random.nextDouble() * 2.0 * PI
            val phi = (random.nextDouble() - 0.35) * PI * 0.65
            val speed = 0.08 + random.nextDouble() * 0.14
            val vx = cos(theta) * cos(phi) * speed
            val vy = sin(phi) * speed + 0.04
            val vz = sin(theta) * cos(phi) * speed
            level.addParticle(conjure, a.x, a.y + 0.5, a.z, vx, vy, vz)
            if (i % 5 == 0) {
                level.addParticle(ParticleTypes.END_ROD, a.x, a.y + 0.5, a.z, vx * 0.7, vy * 0.7, vz * 0.7)
            }
        }
        if (ctx.elapsedTicks == 0) {
            level.playLocalSound(a.x, a.y, a.z, SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.AMBIENT, 0.8f, 1.15f, false)
        }
    }

    private fun renderCollapse(ctx: VfxClientContext, conjure: ParticleOptions, scale: Float, random: Random) {
        val level = ctx.level
        val a = ctx.anchor
        val inv = (1.0f - ctx.easedProgress).coerceIn(0.05f, 1.0f)
        val count = (22 * scale).roundToInt().coerceAtLeast(6)
        for (i in 0 until count) {
            val angle = random.nextDouble() * 2.0 * PI
            val r = ctx.radius * inv * (0.5 + 0.5 * random.nextDouble())
            val px = a.x + cos(angle) * r
            val pz = a.z + sin(angle) * r
            val py = a.y + (random.nextDouble() - 0.5) * ctx.radius * inv
            val vx = (a.x - px) * 0.12
            val vy = (a.y - py) * 0.12
            val vz = (a.z - pz) * 0.12
            level.addParticle(conjure, px, py, pz, vx, vy, vz)
            if (i % 3 == 0) {
                level.addParticle(ParticleTypes.REVERSE_PORTAL, px, py, pz, vx, vy, vz)
            }
        }
        if (ctx.elapsedTicks == 0) {
            level.playLocalSound(a.x, a.y, a.z, SoundEvents.ENDERMAN_TELEPORT, SoundSource.AMBIENT, 0.7f, 0.75f, false)
        }
    }
}

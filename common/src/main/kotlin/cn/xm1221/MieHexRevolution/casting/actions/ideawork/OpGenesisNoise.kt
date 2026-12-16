package cn.xm1221.MieHexRevolution.casting.actions.ideawork

import at.petrak.hexcasting.api.casting.ParticleSpray
import at.petrak.hexcasting.api.casting.RenderedSpell
import at.petrak.hexcasting.api.casting.castables.SpellAction
import at.petrak.hexcasting.api.casting.eval.CastingEnvironment
import at.petrak.hexcasting.api.casting.getIntBetween
import at.petrak.hexcasting.api.casting.getVec3
import at.petrak.hexcasting.api.casting.iota.Iota
import cn.xm1221.MieHexRevolution.Miehex_revolution
import cn.xm1221.MieHexRevolution.casting.actions.ideawork.RealmActionSupport.getNoiseMap
import cn.xm1221.MieHexRevolution.casting.actions.spells.sky.draws.AbstractDraw
import cn.xm1221.MieHexRevolution.ideawork.RealmPalette
import cn.xm1221.ideawork.IdeaWork
import cn.xm1221.ideawork.api.vfx.BuiltinVfxPresets
import cn.xm1221.ideawork.api.vfx.GenesisTimeline
import cn.xm1221.ideawork.api.worldgen.BlockPlacement
import cn.xm1221.ideawork.api.worldgen.GenerationStage
import cn.xm1221.ideawork.api.worldgen.StageCompileContext
import cn.xm1221.ideawork.api.worldgen.WorldBlueprint
import net.minecraft.core.BlockPos
import net.minecraft.resources.ResourceLocation
import kotlin.math.floor
import kotlin.math.max

/**
 * `[NoiseMap, Vec(origin), Num(radius 3..40)] -> []`
 * Evaluates a [NoiseMap] using absolute world XZ coordinates inside a finite disk and
 * materializes core/subsurface + surface terrain stages.
 */
class OpGenesisNoise : SpellAction {
    override val argc: Int get() = 3

    override fun execute(args: List<Iota>, env: CastingEnvironment): SpellAction.Result {
        val map = args.getNoiseMap(0, argc).map
        val originVec = args.getVec3(1, argc)
        env.assertVecInRange(originVec)
        val radius = args.getIntBetween(2, 3, 40, argc)
        val origin = BlockPos.containing(originVec)

        val palette = RealmPalette.fromEnv(env)
        val rD = radius.toDouble()
        val complexity = 1.0 + map.stamps.size * 0.08
        val cost = AbstractDraw.dustToMedia(
            (8.0 + 0.012 * rD * rD * rD) * complexity + if (palette.seedItemId != null) RealmPalette.SEED_OVERRIDE_LOCAL_DUST else 0.0,
        )

        return SpellAction.Result(
            effect = object : RenderedSpell {
                override fun cast(env: CastingEnvironment) {
                    val rSq = radius * radius
                    val yMin = origin.y - radius
                    val yMax = origin.y + radius

                    val coreStage = object : GenerationStage {
                        override val id: String = "noise_core"
                        override val order: Int = 10
                        override val vfxPresetId: ResourceLocation = BuiltinVfxPresets.TERRA_PULSE
                        override val vfxDurationTicks: Int = 50
                        override val vfxColorRgb: Int = palette.primaryRgb

                        override fun compile(context: StageCompileContext): List<BlockPlacement> {
                            val out = ArrayList<BlockPlacement>()
                            for (dx in -radius..radius) {
                                for (dz in -radius..radius) {
                                    if (dx * dx + dz * dz > rSq) continue
                                    val wx = origin.x + dx
                                    val wz = origin.z + dz
                                    val sampled = map.sample(wx.toDouble(), wz.toDouble(), -64.0, 319.0)
                                    val topY = floor(sampled).toInt().coerceAtMost(yMax)
                                    if (topY <= yMin) continue
                                    val botY = max(yMin, topY - radius)
                                    for (wy in botY until topY) {
                                        val blockState = if (wy >= topY - 2) {
                                            palette.subsurfaceBlock
                                        } else {
                                            palette.coreBlock
                                        }
                                        out.add(BlockPlacement(BlockPos(wx, wy, wz), blockState))
                                    }
                                }
                            }
                            return out
                        }
                    }

                    val surfaceStage = object : GenerationStage {
                        override val id: String = "noise_surface"
                        override val order: Int = 20
                        override val vfxPresetId: ResourceLocation = BuiltinVfxPresets.REALM_SHIMMER
                        override val vfxDurationTicks: Int = 50
                        override val vfxColorRgb: Int = palette.secondaryRgb

                        override fun compile(context: StageCompileContext): List<BlockPlacement> {
                            val out = ArrayList<BlockPlacement>()
                            for (dx in -radius..radius) {
                                for (dz in -radius..radius) {
                                    if (dx * dx + dz * dz > rSq) continue
                                    val wx = origin.x + dx
                                    val wz = origin.z + dz
                                    val sampled = map.sample(wx.toDouble(), wz.toDouble(), -64.0, 319.0)
                                    val topY = floor(sampled).toInt().coerceAtMost(yMax)
                                    if (topY < yMin) continue
                                    out.add(BlockPlacement(BlockPos(wx, topY, wz), palette.surfaceBlock))
                                }
                            }
                            return out
                        }
                    }

                    val blueprint = WorldBlueprint.builder(Miehex_revolution.id("genesis_noise"))
                        .maxRadius(40)
                        .maxTotalBlocks(180_000)
                        .addStage(coreStage)
                        .addStage(surfaceStage)
                        .build()

                    val dimId = env.world.dimension().location()
                    val timeline = GenesisTimeline.builder(dimId, origin, map.seed)
                        .addVfxAt(0, BuiltinVfxPresets.GENESIS_RIFT, radius.toFloat(), 40, colorRgb = palette.primaryRgb)
                        .addBlueprintAt(10, blueprint, radius)
                        .addVfxAt(55, BuiltinVfxPresets.GENESIS_BLOOM, radius.toFloat() * 0.7f, 45, colorRgb = palette.secondaryRgb)
                        .build()
                    IdeaWork.timelineService().launch(timeline)
                }
            },
            cost = cost,
            particles = listOf(ParticleSpray.burst(originVec, 2.0, 26)),
        )
    }
}

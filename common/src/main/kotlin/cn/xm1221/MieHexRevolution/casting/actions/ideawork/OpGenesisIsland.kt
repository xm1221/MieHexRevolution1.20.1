package cn.xm1221.MieHexRevolution.casting.actions.ideawork

import at.petrak.hexcasting.api.casting.ParticleSpray
import at.petrak.hexcasting.api.casting.RenderedSpell
import at.petrak.hexcasting.api.casting.castables.SpellAction
import at.petrak.hexcasting.api.casting.eval.CastingEnvironment
import at.petrak.hexcasting.api.casting.getIntBetween
import at.petrak.hexcasting.api.casting.getLong
import at.petrak.hexcasting.api.casting.getVec3
import at.petrak.hexcasting.api.casting.iota.Iota
import cn.xm1221.MieHexRevolution.Miehex_revolution
import cn.xm1221.MieHexRevolution.casting.actions.spells.sky.draws.AbstractDraw
import cn.xm1221.MieHexRevolution.config.Miehex_revolutionServerConfig
import cn.xm1221.MieHexRevolution.ideawork.IdeaRealmRuntime
import cn.xm1221.MieHexRevolution.ideawork.RealmPalette
import cn.xm1221.MieHexRevolution.networking.msg.MsgSkyTintS2C
import cn.xm1221.ideawork.IdeaWork
import cn.xm1221.ideawork.api.vfx.BuiltinVfxPresets
import cn.xm1221.ideawork.api.vfx.GenesisTimeline
import cn.xm1221.ideawork.api.worldgen.BlockPlacement
import cn.xm1221.ideawork.api.worldgen.GenerationStage
import cn.xm1221.ideawork.api.worldgen.StageCompileContext
import cn.xm1221.ideawork.api.worldgen.WorldBlueprint
import net.minecraft.core.BlockPos
import net.minecraft.resources.ResourceLocation
import net.minecraft.world.phys.Vec3
import kotlin.math.sqrt

/**
 * `[Vec(origin), Num(radius), Num(seed)] -> []`
 * Launches a 3-stage floating island genesis ritual styled by the caster's Pigment and Seed Item.
 */
class OpGenesisIsland : SpellAction {
    override val argc: Int get() = 3

    override fun execute(args: List<Iota>, env: CastingEnvironment): SpellAction.Result {
        val originVec = args.getVec3(0, argc)
        env.assertVecInRange(originVec)
        val maxR = Miehex_revolutionServerConfig.config.maxFiniteGenesisRadius.coerceIn(8, 64)
        val radius = args.getIntBetween(1, 3, maxR, argc)
        val seed = args.getLong(2, argc)

        val origin = BlockPos.containing(originVec)
        val palette = RealmPalette.fromEnv(env)
        val rD = radius.toDouble()
        val cost = AbstractDraw.dustToMedia(
            5.0 + 0.015 * rD * rD * rD + if (palette.seedItemId != null) RealmPalette.SEED_OVERRIDE_LOCAL_DUST else 0.0,
        )

        return SpellAction.Result(
            effect = object : RenderedSpell {
                override fun cast(env: CastingEnvironment) {
                    val blueprint = buildIslandBlueprint(palette, maxR)
                    val dimId = env.world.dimension().location()
                    val timeline = GenesisTimeline.builder(dimId, origin, seed)
                        .addVfxAt(0, BuiltinVfxPresets.GENESIS_RIFT, radius.toFloat(), 45, colorRgb = palette.primaryRgb)
                        .addCallbackAt(0) { srv ->
                            val lvl = srv.getLevel(env.world.dimension()) ?: return@addCallbackAt
                            MsgSkyTintS2C(
                                dimension = dimId,
                                center = originVec,
                                radius = (radius * 2.5).coerceIn(16.0, 128.0),
                                color = IdeaRealmRuntime.rgbToVec3(palette.primaryRgb),
                                durationTicks = 160,
                                strength = 0.6,
                            ).sendToPlayers(lvl.players())
                        }
                        .addBlueprintAt(15, blueprint, radius)
                        .addVfxAt(65, BuiltinVfxPresets.GENESIS_BLOOM, radius.toFloat() * 0.8f, 50, colorRgb = palette.secondaryRgb)
                        .build()
                    IdeaWork.timelineService().launch(timeline)
                }
            },
            cost = cost,
            particles = listOf(ParticleSpray.burst(originVec, 2.0, 28)),
        )
    }

    private fun buildIslandBlueprint(palette: RealmPalette, maxRadius: Int): WorldBlueprint {
        val foundation = object : GenerationStage {
            override val id: String = "foundation"
            override val order: Int = 10
            override val vfxPresetId: ResourceLocation = BuiltinVfxPresets.TERRA_PULSE
            override val vfxDurationTicks: Int = 45
            override val vfxColorRgb: Int = palette.primaryRgb

            override fun compile(context: StageCompileContext): List<BlockPlacement> {
                val r = context.radius.coerceAtLeast(1)
                val rSq = r * r
                val depth = (r / 2).coerceIn(2, 8)
                val out = ArrayList<BlockPlacement>()
                val rng = context.createRandom(101L)
                for (dx in -r..r) {
                    for (dz in -r..r) {
                        val distSq = dx * dx + dz * dz
                        if (distSq > rSq) continue
                        val frac = sqrt(distSq.toDouble()) / r.toDouble()
                        val colDepth = ((1.0 - frac * 0.78) * depth).toInt().coerceAtLeast(1)
                        for (dy in 1..colDepth) {
                            val pos = BlockPos(context.origin.x + dx, context.origin.y - dy, context.origin.z + dz)
                            val state = when {
                                dy == colDepth -> palette.coreBlock
                                dy == 1 -> palette.subsurfaceBlock
                                rng.nextInt(7) == 0 -> palette.accentBlock
                                else -> palette.coreBlock
                            }
                            out.add(BlockPlacement(pos, state))
                        }
                    }
                }
                return out
            }
        }

        val surface = object : GenerationStage {
            override val id: String = "surface"
            override val order: Int = 20
            override val vfxPresetId: ResourceLocation = BuiltinVfxPresets.REALM_SHIMMER
            override val vfxDurationTicks: Int = 45
            override val vfxColorRgb: Int = palette.secondaryRgb

            override fun compile(context: StageCompileContext): List<BlockPlacement> {
                val r = context.radius.coerceAtLeast(1)
                val rSq = r * r
                val out = ArrayList<BlockPlacement>()
                val rng = context.createRandom(202L)
                for (dx in -r..r) {
                    for (dz in -r..r) {
                        val distSq = dx * dx + dz * dz
                        if (distSq > rSq) continue
                        val ground = BlockPos(context.origin.x + dx, context.origin.y, context.origin.z + dz)
                        out.add(BlockPlacement(ground, palette.surfaceBlock))
                        if (distSq >= 9 && rng.nextInt(16) == 0) {
                            val state = if (rng.nextInt(3) == 0) palette.lightBlock else palette.accentBlock
                            out.add(BlockPlacement(ground.above(), state))
                        }
                    }
                }
                return out
            }
        }

        val altar = object : GenerationStage {
            override val id: String = "altar"
            override val order: Int = 30
            override val vfxPresetId: ResourceLocation = BuiltinVfxPresets.GENESIS_BLOOM
            override val vfxDurationTicks: Int = 55
            override val vfxColorRgb: Int = palette.primaryRgb

            override fun compile(context: StageCompileContext): List<BlockPlacement> {
                val out = ArrayList<BlockPlacement>()
                for (dx in -1..1) {
                    for (dz in -1..1) {
                        out.add(
                            BlockPlacement(
                                BlockPos(context.origin.x + dx, context.origin.y, context.origin.z + dz),
                                palette.accentBlock,
                            ),
                        )
                    }
                }
                out.add(BlockPlacement(context.origin.above(1), palette.lightBlock))
                return out
            }
        }

        return WorldBlueprint.builder(Miehex_revolution.id("genesis_island"))
            .maxRadius(maxRadius)
            .maxTotalBlocks(180_000)
            .addStage(foundation)
            .addStage(surface)
            .addStage(altar)
            .build()
    }
}

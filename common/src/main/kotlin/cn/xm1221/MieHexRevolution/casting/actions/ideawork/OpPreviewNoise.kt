package cn.xm1221.MieHexRevolution.casting.actions.ideawork

import at.petrak.hexcasting.api.casting.ParticleSpray
import at.petrak.hexcasting.api.casting.RenderedSpell
import at.petrak.hexcasting.api.casting.castables.SpellAction
import at.petrak.hexcasting.api.casting.eval.CastingEnvironment
import at.petrak.hexcasting.api.casting.eval.vm.CastingImage
import at.petrak.hexcasting.api.casting.getIntBetween
import at.petrak.hexcasting.api.casting.getVec3
import at.petrak.hexcasting.api.casting.iota.Iota
import at.petrak.hexcasting.api.casting.iota.Vec3Iota
import at.petrak.hexcasting.api.casting.mishaps.MishapInvalidIota
import cn.xm1221.MieHexRevolution.api.casting.iota.NoiseMapIota
import cn.xm1221.MieHexRevolution.api.casting.iota.RenderIota
import cn.xm1221.MieHexRevolution.api.casting.mishap.MishapRenderLimit
import cn.xm1221.MieHexRevolution.block.keystone.RealmKeystoneBlockEntity
import cn.xm1221.MieHexRevolution.casting.actions.spells.sky.draws.AbstractDraw
import cn.xm1221.MieHexRevolution.ideawork.IdeaRealmRuntime
import cn.xm1221.MieHexRevolution.ideawork.RealmPalette
import cn.xm1221.MieHexRevolution.ideawork.noise.NoiseChannel
import cn.xm1221.MieHexRevolution.ideawork.noise.NoiseMap
import cn.xm1221.MieLib.render.MieRender
import cn.xm1221.MieLib.render.MieRenderException
import cn.xm1221.MieLib.render.RenderShape
import cn.xm1221.MieLib.render.RenderStyle
import net.minecraft.Util
import net.minecraft.core.BlockPos
import net.minecraft.world.phys.Vec3

/**
 * `[NoiseMap | Vec(keystonePos), Vec(origin), Num(radius 2..24), Num(durationSec 1..120)] -> [RenderIota]`
 * Samples a 16x16 world-coordinate surface mesh and projects it as a holographic [RenderIota].
 */
class OpPreviewNoise : SpellAction {
    override val argc: Int get() = 4

    override fun execute(args: List<Iota>, env: CastingEnvironment): SpellAction.Result {
        val targetMap: NoiseMap? = when (val arg0 = args[0]) {
            is NoiseMapIota -> arg0.map
            is Vec3Iota -> {
                val bp = BlockPos.containing(arg0.vec3)
                env.assertPosInRange(bp)
                (env.world.getBlockEntity(bp) as? RealmKeystoneBlockEntity)?.blueprint?.heightMap
            }
            else -> throw MishapInvalidIota.ofType(arg0, argc - 1, "noise_map_or_keystone")
        }
        val origin = args.getVec3(1, argc)
        env.assertVecInRange(origin)
        val radius = args.getIntBetween(2, 2, 24, argc)
        val durationSec = args.getIntBetween(3, 1, 120, argc)

        val grid = 16
        val points = ArrayList<Vec3>(grid * grid)
        val step = (2.0 * radius) / (grid - 1).toDouble()

        val isHeightLike = targetMap != null && (
            targetMap.channelHint == NoiseChannel.HEIGHT ||
                (targetMap.channelHint == null && targetMap.maxVal > 4.0)
            )

        for (rz in 0 until grid) {
            val wz = origin.z - radius + rz * step
            for (rx in 0 until grid) {
                val wx = origin.x - radius + rx * step
                val y = when {
                    targetMap == null -> origin.y
                    isHeightLike -> targetMap.sample(wx, wz, -64.0, 319.0)
                    else -> origin.y + targetMap.sample(wx, wz, -2.0, 2.0) * (radius * 0.45)
                }
                points.add(Vec3(wx, y, wz))
            }
        }

        val palette = RealmPalette.fromEnv(env)
        val shape = RenderShape.Surface(grid, grid, points)
        val style = RenderStyle(
            rgb = IdeaRealmRuntime.rgbToVec3(palette.primaryRgb),
            alpha = 0.85f,
            width = 0.04f,
            glow = 1.0f,
            pigment = env.pigment,
        )
        val durationTicks = durationSec * 20L
        val cost = AbstractDraw.dustToMedia(0.5 + radius * 0.05)

        return SpellAction.Result(
            effect = object : RenderedSpell {
                override fun cast(env: CastingEnvironment) {}

                override fun cast(env: CastingEnvironment, image: CastingImage): CastingImage {
                    val owner = env.castingEntity?.uuid ?: Util.NIL_UUID
                    val id = try {
                        MieRender.add(env.world, owner, shape, style, durationTicks)
                    } catch (e: MieRenderException) {
                        throw MishapRenderLimit.from(e)
                    }
                    val handle = RenderIota(
                        RenderIota.Data(
                            id = id,
                            kind = RenderIota.Kind.SURFACE,
                            dimension = env.world.dimension().location(),
                            anchor = origin,
                            permanent = false,
                            colorRgb = palette.primaryRgb,
                        ),
                    )
                    return image.copy(stack = image.stack + handle)
                }
            },
            cost = cost,
            particles = listOf(ParticleSpray.burst(origin, 1.4, 16)),
        )
    }
}

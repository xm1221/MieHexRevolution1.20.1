package cn.xm1221.MieHexRevolution.casting.actions.spells.sky.draws

import at.petrak.hexcasting.api.casting.asActionResult
import at.petrak.hexcasting.api.casting.castables.ConstMediaAction
import at.petrak.hexcasting.api.casting.eval.CastingEnvironment
import at.petrak.hexcasting.api.casting.getDoubleBetween
import at.petrak.hexcasting.api.casting.getVec3
import at.petrak.hexcasting.api.casting.iota.DoubleIota
import at.petrak.hexcasting.api.casting.iota.Iota
import at.petrak.hexcasting.api.casting.iota.ListIota
import at.petrak.hexcasting.api.casting.iota.NullIota
import at.petrak.hexcasting.api.casting.iota.Vec3Iota
import at.petrak.hexcasting.api.casting.mishaps.MishapInvalidIota
import cn.xm1221.MieHexRevolution.api.casting.iota.RenderIota
import cn.xm1221.MieHexRevolution.api.casting.iota.VistaIota
import cn.xm1221.MieLib.render.MieRender
import net.minecraft.Util

/**
 * 自定义渲染与全息景的纯探测/查询图案组（零媒质消耗）。
 */
object OpRenderProbes {
    /**
     * 读取图形锚点坐标或全息景源中心坐标：`RenderIota | VistaIota -> Vec3`
     */
    object Pos : ConstMediaAction {
        override val argc: Int get() = 1

        override fun execute(args: List<Iota>, env: CastingEnvironment): List<Iota> {
            return when (val iota = args[0]) {
                is RenderIota -> {
                    val live = MieRender.get(env.world.server, iota.data.id)
                    listOf(Vec3Iota(live?.shape?.anchorPos() ?: iota.data.anchor))
                }
                is VistaIota -> listOf(Vec3Iota(iota.data.sourceCenter))
                else -> throw MishapInvalidIota.of(iota, 0, "render_or_vista")
            }
        }
    }

    /**
     * 查询图形剩余存在时间（秒）：`-1` 表示永久，`Null` 表示已过期或已被抹除。
     */
    object Ttl : ConstMediaAction {
        override val argc: Int get() = 1

        override fun execute(args: List<Iota>, env: CastingEnvironment): List<Iota> {
            val iota = args[0] as? RenderIota
                ?: throw MishapInvalidIota.ofType(args[0], 0, "render_iota")
            val entry = MieRender.get(env.world.server, iota.data.id)
                ?: return listOf(NullIota())
            if (entry.isPermanent) return listOf(DoubleIota(-1.0))
            val remainingSec = ((entry.expireGameTime - env.world.gameTime).coerceAtLeast(0L)) / 20.0
            return listOf(DoubleIota(remainingSec))
        }
    }

    /**
     * 探测指定范围内当前可见的自定义渲染图形（按由近到远排序）：`Vec3, radius(0..32) -> List<RenderIota>`
     */
    object Nearby : ConstMediaAction {
        override val argc: Int get() = 2

        override fun execute(args: List<Iota>, env: CastingEnvironment): List<Iota> {
            val center = args.getVec3(0, argc)
            env.assertVecInRange(center)
            val radius = args.getDoubleBetween(1, 0.0, 32.0, argc)
            val viewer = env.castingEntity?.uuid
            val entries = MieRender.findInRadius(env.world, center, radius, viewer)
            return entries.map { RenderIota.fromEntry(it) }.asActionResult
        }
    }

    /**
     * 列出施法者本人在当前维度持有的全部有效自定义渲染图形：`() -> List<RenderIota>`
     */
    object Mine : ConstMediaAction {
        override val argc: Int get() = 0

        override fun execute(args: List<Iota>, env: CastingEnvironment): List<Iota> {
            val owner = env.castingEntity?.uuid ?: Util.NIL_UUID
            val entries = MieRender.findByOwner(env.world, owner)
            return listOf(ListIota(entries.map { RenderIota.fromEntry(it) }))
        }
    }
}

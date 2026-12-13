package cn.xm1221.MieHexRevolution.casting.actions.spells.sky.draws

import at.petrak.hexcasting.api.casting.ParticleSpray
import at.petrak.hexcasting.api.casting.RenderedSpell
import at.petrak.hexcasting.api.casting.castables.SpellAction
import at.petrak.hexcasting.api.casting.eval.CastingEnvironment
import at.petrak.hexcasting.api.casting.eval.vm.CastingImage
import at.petrak.hexcasting.api.casting.getDouble
import at.petrak.hexcasting.api.casting.getList
import at.petrak.hexcasting.api.casting.iota.BooleanIota
import at.petrak.hexcasting.api.casting.iota.DoubleIota
import at.petrak.hexcasting.api.casting.iota.EntityIota
import at.petrak.hexcasting.api.casting.iota.Iota
import at.petrak.hexcasting.api.casting.iota.ListIota
import at.petrak.hexcasting.api.casting.iota.NullIota
import at.petrak.hexcasting.api.casting.iota.Vec3Iota
import at.petrak.hexcasting.api.casting.mishaps.MishapInvalidIota
import at.petrak.hexcasting.api.misc.MediaConstants
import cn.xm1221.MieHexRevolution.api.casting.iota.RenderIota
import cn.xm1221.MieHexRevolution.api.casting.iota.VistaIota
import cn.xm1221.MieHexRevolution.api.casting.mishap.MishapRenderLimit
import cn.xm1221.MieHexRevolution.casting.sky.SkyTintZone
import cn.xm1221.MieLib.config.MielibServerConfig
import cn.xm1221.MieLib.render.MieRender
import cn.xm1221.MieLib.render.MieRenderException
import cn.xm1221.MieLib.render.RenderEntry
import cn.xm1221.MieLib.render.RenderShape
import cn.xm1221.MieLib.render.RenderShapeStore
import cn.xm1221.MieLib.render.RenderStyle
import cn.xm1221.MieLib.render.WindowMesh
import net.minecraft.Util
import net.minecraft.resources.ResourceLocation
import net.minecraft.world.entity.player.Player
import net.minecraft.world.phys.Vec3
import java.util.UUID
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.roundToLong

abstract class AbstractDraw : SpellAction {
    override val argc: Int get() = 3

    protected data class DrawSpec(
        val shape: RenderShape,
        val kind: RenderIota.Kind,
        val style: RenderStyle,
        val durationTicks: Long,
        val cost: Long,
        val particles: List<ParticleSpray>,
    )

    data class WindowTargetSpec(
        val targetOrigin: Vec3,
        val targetRight: Vec3,
        val targetUp: Vec3,
        val vistaId: Long,
        val targetDimension: ResourceLocation? = null,
    )

    data class ResolvedWindow(
        val entry: RenderEntry,
        val window: RenderShape.Window,
        val gameTime: Long,
    )

    data class ParsedWindowTarget(
        val spec: WindowTargetSpec,
        val source: ResolvedWindow?,
    )

    data class WindowGeometry(
        val mesh: WindowMesh,
        val origin: Vec3,
        val right: Vec3,
        val up: Vec3,
        val isPlanar: Boolean,
    )

    protected abstract fun prepare(args: List<Iota>, env: CastingEnvironment): DrawSpec

    override fun execute(args: List<Iota>, env: CastingEnvironment): SpellAction.Result {
        val spec = prepare(args, env)
        val owner = env.castingEntity?.uuid ?: Util.NIL_UUID

        if (spec.durationTicks < 0L) {
            precheckPermanentLimit(env, owner)
        }

        return SpellAction.Result(
            effect = object : RenderedSpell {
                override fun cast(env: CastingEnvironment) {}

                override fun cast(env: CastingEnvironment, image: CastingImage): CastingImage {
                    val actualOwner = env.castingEntity?.uuid ?: Util.NIL_UUID
                    val id = try {
                        MieRender.add(env.world, actualOwner, spec.shape, spec.style, spec.durationTicks)
                    } catch (e: MieRenderException) {
                        throw MishapRenderLimit.from(e)
                    }
                    val handle = RenderIota(
                        RenderIota.Data(
                            id = id,
                            kind = spec.kind,
                            dimension = env.world.dimension().location(),
                            anchor = spec.shape.anchorPos(),
                            permanent = spec.durationTicks < 0L,
                            colorRgb = previewColor(spec.style),
                        ),
                    )
                    return image.copy(stack = image.stack.appended(handle))
                }
            },
            cost = spec.cost,
            particles = spec.particles,
        )
    }

    companion object {
        const val BASE_DUST = 0.01
        const val LINE_PER_BLOCK_SEC = 0.0005
        const val PLANE_PER_AREA_SEC = 0.0005
        const val WINDOW_PER_AREA_SEC = 0.002
        const val VISTA_PROJECT_PER_BLOCK_SEC = 0.0001
        const val PERMANENT_EQUIV_SECONDS = 600.0
        const val CAPTURE_BASE_DUST = 0.05
        const val CAPTURE_PER_BLOCK_DUST = 0.0005
        const val ERASE_DUST = 0.01

        fun dustToMedia(dust: Double): Long =
            (dust * MediaConstants.DUST_UNIT).toLong().coerceAtLeast(1L)

        fun previewColor(style: RenderStyle): Int = style.rgb?.let {
            val r = (it.x.coerceIn(0.0, 1.0) * 255.0).roundToInt() and 0xFF
            val g = (it.y.coerceIn(0.0, 1.0) * 255.0).roundToInt() and 0xFF
            val b = (it.z.coerceIn(0.0, 1.0) * 255.0).roundToInt() and 0xFF
            (r shl 16) or (g shl 8) or b
        } ?: RenderIota.DEFAULT_COLOR

        fun precheckPermanentLimit(env: CastingEnvironment, owner: UUID) {
            val permLimit = MielibServerConfig.config.renderMaxPermanentPerPlayer.coerceAtLeast(0)
            val existingPerm = env.world.server.allLevels.sumOf {
                RenderShapeStore.get(it).countPermanentByOwner(owner)
            }
            if (existingPerm >= permLimit) {
                throw MishapRenderLimit(
                    MieRenderException.Reason.PERMANENT_LIMIT_EXCEEDED,
                    "$existingPerm/$permLimit",
                )
            }
        }

        fun precheckExtent(extent: Double) {
            val maxExtent = MielibServerConfig.config.renderMaxShapeExtent
            if (!extent.isFinite() || extent > maxExtent) {
                throw MishapRenderLimit(
                    MieRenderException.Reason.EXTENT_EXCEEDED,
                    "%.1f/%.1f".format(extent, maxExtent),
                )
            }
        }

        /**
         * 解析样式列表：`[RGB向量, 不透明度, 粗细, 发光强度, 观者]`，可从后省略，Null 使用默认值或继承 [fallback]。
         * 粗细允许传 `0`（用于无边框观察窗）；整个参数传 `Null` 时直接继承 [fallback] 或使用默认样式。
         */
        fun parseStyle(
            args: List<Iota>,
            styleIdx: Int,
            argc: Int,
            env: CastingEnvironment,
            fallback: RenderStyle? = null,
        ): RenderStyle {
            val raw = args[styleIdx]
            val revIdx = argc - 1 - styleIdx
            if (raw is NullIota) {
                return fallback?.copy() ?: RenderStyle(pigment = env.pigment)
            }
            val list = args.getList(styleIdx, argc).toList()
            if (list.size > 5) {
                throw MishapInvalidIota.of(raw, revIdx, "render_style_list")
            }

            val rgb = when (val item = list.getOrNull(0)) {
                null, is NullIota -> fallback?.rgb
                is Vec3Iota -> SkyTintZone.normalizeColor(item.vec3)
                else -> throw MishapInvalidIota.of(raw, revIdx, "render_style_list")
            }

            val alpha = when (val item = list.getOrNull(1)) {
                null, is NullIota -> fallback?.alpha ?: 1.0f
                is DoubleIota -> {
                    val d = item.double
                    if (!d.isFinite() || d !in 0.0..1.0) {
                        throw MishapInvalidIota.of(raw, revIdx, "render_style_list")
                    }
                    d.toFloat()
                }
                else -> throw MishapInvalidIota.of(raw, revIdx, "render_style_list")
            }

            val width = when (val item = list.getOrNull(2)) {
                null, is NullIota -> fallback?.width ?: 0.06f
                is DoubleIota -> {
                    val d = item.double
                    if (!d.isFinite() || d < 0.0 || d > 2.0) {
                        throw MishapInvalidIota.of(raw, revIdx, "render_style_list")
                    }
                    d.toFloat()
                }
                else -> throw MishapInvalidIota.of(raw, revIdx, "render_style_list")
            }

            val glow = when (val item = list.getOrNull(3)) {
                null, is NullIota -> fallback?.glow ?: 1.0f
                is DoubleIota -> {
                    val d = item.double
                    if (!d.isFinite() || d !in 0.0..4.0) {
                        throw MishapInvalidIota.of(raw, revIdx, "render_style_list")
                    }
                    d.toFloat()
                }
                is BooleanIota -> if (item.bool) 1.0f else 0.0f
                else -> throw MishapInvalidIota.of(raw, revIdx, "render_style_list")
            }

            val viewers: Set<UUID>? = when (val item = list.getOrNull(4)) {
                null, is NullIota -> fallback?.viewers
                is EntityIota -> {
                    val ent = item.getEntity(env.world)
                    if (ent !is Player) {
                        throw MishapInvalidIota.of(raw, revIdx, "render_style_list")
                    }
                    setOf(ent.uuid)
                }
                is ListIota -> {
                    val set = HashSet<UUID>()
                    for (sub in item.list) {
                        val ent = (sub as? EntityIota)?.getEntity(env.world)
                        if (ent !is Player) {
                            throw MishapInvalidIota.of(raw, revIdx, "render_style_list")
                        }
                        set.add(ent.uuid)
                    }
                    set
                }
                else -> throw MishapInvalidIota.of(raw, revIdx, "render_style_list")
            }

            return RenderStyle(
                rgb = rgb,
                alpha = alpha,
                width = width,
                glow = glow,
                viewers = viewers,
                pigment = fallback?.pigment ?: env.pigment,
            )
        }

        fun parseDuration(
            args: List<Iota>,
            idx: Int,
            argc: Int,
            fallbackEntry: RenderEntry? = null,
            fallbackGameTime: Long = 0L,
        ): Pair<Long, Double> {
            val raw = args[idx]
            val revIdx = argc - 1 - idx
            if (raw is NullIota && fallbackEntry != null) {
                if (fallbackEntry.isPermanent) {
                    return -1L to PERMANENT_EQUIV_SECONDS
                }
                val maxTicks = MielibServerConfig.config.renderMaxDurationSeconds.coerceAtLeast(1) * 20L
                val remainingTicks = (fallbackEntry.expireGameTime - fallbackGameTime).coerceIn(1L, maxTicks)
                return remainingTicks to (remainingTicks / 20.0)
            }
            val sec = args.getDouble(idx, argc)
            if (!sec.isFinite()) {
                throw MishapInvalidIota.of(raw, revIdx, "render_duration")
            }
            if (abs(sec + 1.0) < 1.0e-6) {
                return -1L to PERMANENT_EQUIV_SECONDS
            }
            val maxSec = MielibServerConfig.config.renderMaxDurationSeconds.coerceAtLeast(1).toDouble()
            if (sec <= 0.0 || sec > maxSec) {
                throw MishapInvalidIota.of(raw, revIdx, "render_duration")
            }
            val ticks = (sec * 20.0).roundToLong().coerceAtLeast(1L)
            return ticks to sec
        }

        fun readVecListInRange(
            args: List<Iota>,
            idx: Int,
            argc: Int,
            env: CastingEnvironment,
            minSize: Int,
            requireMultipleOf: Int = 1,
            maxSize: Int = MielibServerConfig.config.renderMaxPointsPerShape.coerceAtLeast(2),
        ): List<Vec3> {
            val list = args.getList(idx, argc).toList()
            val revIdx = argc - 1 - idx
            if (list.size < minSize || list.size % requireMultipleOf != 0) {
                throw MishapInvalidIota.of(args[idx], revIdx, "render_vec_list")
            }
            if (list.size > maxSize) {
                throw MishapRenderLimit(
                    MieRenderException.Reason.INVALID_SHAPE,
                    "Too many vertices: ${list.size}/$maxSize",
                )
            }
            val out = ArrayList<Vec3>(list.size)
            for (item in list) {
                if (item !is Vec3Iota) {
                    throw MishapInvalidIota.of(args[idx], revIdx, "render_vec_list")
                }
                val v = item.vec3
                if (!isFiniteVec(v)) {
                    throw MishapInvalidIota.of(args[idx], revIdx, "render_vec_list")
                }
                env.assertVecInRange(v)
                out.add(v)
            }
            return out
        }

        fun dedupPolyline(points: List<Vec3>): List<Vec3> {
            if (points.isEmpty()) return emptyList()
            val out = ArrayList<Vec3>(points.size)
            for (p in points) {
                if (out.isEmpty() || out.last().distanceToSqr(p) >= 1.0e-10) {
                    out.add(p)
                }
            }
            return out
        }

        fun polylineLength(points: List<Vec3>): Double {
            var total = 0.0
            for (i in 0 until points.size - 1) {
                total += points[i].distanceTo(points[i + 1])
            }
            return total
        }

        fun parseWholePositiveId(iota: Iota, revIdx: Int, expectedKey: String): Long {
            if (iota !is DoubleIota) {
                throw MishapInvalidIota.of(iota, revIdx, expectedKey)
            }
            val d = iota.double
            if (!d.isFinite()) {
                throw MishapInvalidIota.of(iota, revIdx, expectedKey)
            }
            val rounded = d.roundToLong()
            if (abs(d - rounded.toDouble()) > DoubleIota.TOLERANCE || rounded < 1L) {
                throw MishapInvalidIota.of(iota, revIdx, expectedKey)
            }
            return rounded
        }

        fun resolveWindowHandle(
            iota: Iota,
            rawArg: Iota,
            revIdx: Int,
            env: CastingEnvironment,
        ): ResolvedWindow {
            if (iota !is RenderIota || iota.data.kind != RenderIota.Kind.WINDOW) {
                throw MishapInvalidIota.of(rawArg, revIdx, "render_window_handle")
            }
            val server = env.world.server
            for (level in server.allLevels) {
                val entry = RenderShapeStore.get(level).get(iota.data.id) ?: continue
                if (entry.isExpired(level.gameTime)) break
                val viewers = entry.style.viewers
                val casterUuid = env.castingEntity?.uuid
                val allowed = viewers == null || (casterUuid != null && (casterUuid == entry.owner || casterUuid in viewers))
                if (!allowed) {
                    throw MishapInvalidIota.of(rawArg, revIdx, "render_window_handle")
                }
                val window = entry.shape as? RenderShape.Window
                    ?: throw MishapInvalidIota.of(rawArg, revIdx, "render_window_handle")
                return ResolvedWindow(entry, window, level.gameTime)
            }
            throw MishapInvalidIota.of(rawArg, revIdx, "render_window_handle")
        }

        private fun validateWindowTargetSource(
            resolved: ResolvedWindow,
            env: CastingEnvironment,
        ) {
            val w = resolved.window
            if (w.vistaId >= 0L) {
                MieRender.getVista(env.world.server, w.vistaId)
                    ?: throw MishapRenderLimit(MieRenderException.Reason.VISTA_NOT_FOUND, w.vistaId.toString())
            }
        }

        fun parseWindowTarget(
            args: List<Iota>,
            idx: Int,
            argc: Int,
            env: CastingEnvironment,
        ): WindowTargetSpec = parseWindowTargetWithSource(args, idx, argc, env).spec

        fun parseWindowTargetWithSource(
            args: List<Iota>,
            idx: Int,
            argc: Int,
            env: CastingEnvironment,
            fallbackWindow: ResolvedWindow? = null,
        ): ParsedWindowTarget {
            val rawArg = args[idx]
            val revIdx = argc - 1 - idx

            if (rawArg is NullIota) {
                val src = fallbackWindow
                    ?: throw MishapInvalidIota.of(rawArg, revIdx, "render_window_target")
                validateWindowTargetSource(src, env)
                val w = src.window
                val targetDim = if (w.vistaId >= 0L) null else (w.targetDimension ?: src.entry.dimension)
                return ParsedWindowTarget(
                    spec = WindowTargetSpec(w.targetOrigin, w.targetRight, w.targetUp, w.vistaId, targetDim),
                    source = src,
                )
            }

            if (rawArg is RenderIota) {
                val src = resolveWindowHandle(rawArg, rawArg, revIdx, env)
                validateWindowTargetSource(src, env)
                val w = src.window
                val targetDim = if (w.vistaId >= 0L) null else (w.targetDimension ?: src.entry.dimension)
                return ParsedWindowTarget(
                    spec = WindowTargetSpec(w.targetOrigin, w.targetRight, w.targetUp, w.vistaId, targetDim),
                    source = src,
                )
            }

            val targetList = args.getList(idx, argc).toList()
            if (targetList.size !in 2..3) {
                throw MishapInvalidIota.of(rawArg, revIdx, "render_window_target")
            }

            val targetOrigin: Vec3
            val vistaId: Long
            val targetDimension: ResourceLocation?
            var source: ResolvedWindow? = null
            when (val first = targetList[0]) {
                is Vec3Iota -> {
                    val tOrig = first.vec3
                    if (!isFiniteVec(tOrig)) {
                        throw MishapInvalidIota.of(rawArg, revIdx, "render_window_target")
                    }
                    env.assertVecInRange(tOrig)
                    targetOrigin = tOrig
                    vistaId = -1L
                    targetDimension = env.world.dimension().location()
                }
                is VistaIota -> {
                    vistaId = first.data.sceneId
                    val scene = MieRender.getVista(env.world.server, vistaId)
                        ?: throw MishapRenderLimit(MieRenderException.Reason.VISTA_NOT_FOUND, vistaId.toString())
                    targetOrigin = Vec3(scene.sizeX * 0.5, scene.sizeY * 0.5, scene.sizeZ * 0.5)
                    targetDimension = null
                }
                is RenderIota -> {
                    val src = resolveWindowHandle(first, rawArg, revIdx, env)
                    validateWindowTargetSource(src, env)
                    targetOrigin = src.window.targetOrigin
                    vistaId = src.window.vistaId
                    targetDimension = if (vistaId >= 0L) null else (src.window.targetDimension ?: src.entry.dimension)
                    source = src
                }
                else -> throw MishapInvalidIota.of(rawArg, revIdx, "render_window_target")
            }

            val (targetRight, targetUp) = parseTargetAxes(targetList, 1, rawArg, revIdx)
            return ParsedWindowTarget(WindowTargetSpec(targetOrigin, targetRight, targetUp, vistaId, targetDimension), source)
        }

        fun translateWindowMesh(mesh: WindowMesh, delta: Vec3): WindowMesh = when (mesh) {
            is WindowMesh.Outline -> WindowMesh.Outline(mesh.points.map { it.add(delta) })
            is WindowMesh.Triangles -> WindowMesh.Triangles(mesh.points.map { it.add(delta) })
            is WindowMesh.Grid -> WindowMesh.Grid(mesh.cols, mesh.rows, mesh.points.map { it.add(delta) })
        }

        fun cloneWindowGeometry(
            source: RenderShape.Window,
            newCenter: Vec3?,
            env: CastingEnvironment,
        ): WindowGeometry {
            if (newCenter == null) {
                env.assertVecInRange(source.origin)
                for (p in source.mesh.allPoints()) {
                    env.assertVecInRange(p)
                }
                return WindowGeometry(
                    mesh = source.mesh,
                    origin = source.origin,
                    right = source.right,
                    up = source.up,
                    isPlanar = source.isPlanar,
                )
            }
            env.assertVecInRange(newCenter)
            val delta = newCenter.subtract(source.origin)
            val translated = translateWindowMesh(source.mesh, delta)
            for (p in translated.allPoints()) {
                env.assertVecInRange(p)
            }
            return WindowGeometry(
                mesh = translated,
                origin = newCenter,
                right = source.right,
                up = source.up,
                isPlanar = source.isPlanar,
            )
        }

        fun windowMeshArea(mesh: WindowMesh): Double = when (mesh) {
            is WindowMesh.Outline -> {
                var area = 0.0
                val pts = mesh.points
                for (i in 1 until pts.size - 1) {
                    area += 0.5 * pts[i].subtract(pts[0]).cross(pts[i + 1].subtract(pts[0])).length()
                }
                area
            }
            is WindowMesh.Triangles -> {
                var area = 0.0
                val pts = mesh.points
                for (i in pts.indices step 3) {
                    val e1 = pts[i + 1].subtract(pts[i])
                    val e2 = pts[i + 2].subtract(pts[i])
                    area += 0.5 * e1.cross(e2).length()
                }
                area
            }
            is WindowMesh.Grid -> {
                var area = 0.0
                val pts = mesh.points
                val cols = mesh.cols
                val rows = mesh.rows
                for (r in 0 until rows - 1) {
                    for (c in 0 until cols - 1) {
                        val p00 = pts[r * cols + c]
                        val p10 = pts[r * cols + c + 1]
                        val p11 = pts[(r + 1) * cols + c + 1]
                        val p01 = pts[(r + 1) * cols + c]
                        area += 0.5 * p10.subtract(p00).cross(p11.subtract(p00)).length()
                        area += 0.5 * p11.subtract(p00).cross(p01.subtract(p00)).length()
                    }
                }
                area
            }
        }

        private fun parseTargetAxes(
            list: List<Iota>,
            startIdx: Int,
            rawArg: Iota,
            revIdx: Int,
        ): Pair<Vec3, Vec3> {
            if (list.size == startIdx + 1) {
                val lookIota = list[startIdx] as? Vec3Iota
                    ?: throw MishapInvalidIota.of(rawArg, revIdx, "render_window_target")
                val look = lookIota.vec3
                if (!isFiniteVec(look) || look.lengthSqr() < 1.0e-6) {
                    throw MishapInvalidIota.of(rawArg, revIdx, "render_window_target")
                }
                val fwd = look.normalize()
                val refUp = if (abs(fwd.y) < 0.98) Vec3(0.0, 1.0, 0.0) else Vec3(1.0, 0.0, 0.0)
                val right = fwd.cross(refUp).normalize()
                val up = right.cross(fwd).normalize()
                return right to up
            }
            val rIota = list[startIdx] as? Vec3Iota
                ?: throw MishapInvalidIota.of(rawArg, revIdx, "render_window_target")
            val uIota = list[startIdx + 1] as? Vec3Iota
                ?: throw MishapInvalidIota.of(rawArg, revIdx, "render_window_target")
            val r = rIota.vec3
            val u = uIota.vec3
            if (!isFiniteVec(r) || !isFiniteVec(u) || r.length() <= 1.0e-3 || u.length() <= 1.0e-3 || r.cross(u).length() <= 1.0e-4) {
                throw MishapInvalidIota.of(rawArg, revIdx, "render_window_target")
            }
            return r to u
        }

        fun isFiniteVec(v: Vec3): Boolean = v.x.isFinite() && v.y.isFinite() && v.z.isFinite()
    }
}

package cn.xm1221.MieHexRevolution.casting.frame

import at.petrak.hexcasting.api.casting.ParticleSpray
import at.petrak.hexcasting.api.casting.RenderedSpell
import at.petrak.hexcasting.api.casting.SpellList
import at.petrak.hexcasting.api.casting.eval.CastResult
import at.petrak.hexcasting.api.casting.eval.CastingEnvironment
import at.petrak.hexcasting.api.casting.eval.ResolvedPatternType
import at.petrak.hexcasting.api.casting.eval.sideeffects.OperatorSideEffect
import at.petrak.hexcasting.api.casting.eval.vm.CastingImage
import at.petrak.hexcasting.api.casting.eval.vm.CastingVM
import at.petrak.hexcasting.api.casting.eval.vm.ContinuationFrame
import at.petrak.hexcasting.api.casting.eval.vm.FrameEvaluate
import at.petrak.hexcasting.api.casting.eval.vm.SpellContinuation
import at.petrak.hexcasting.api.casting.iota.DoubleIota
import at.petrak.hexcasting.api.casting.iota.Iota
import at.petrak.hexcasting.api.casting.iota.IotaType
import at.petrak.hexcasting.api.casting.iota.ListIota
import at.petrak.hexcasting.api.casting.iota.Vec3Iota
import at.petrak.hexcasting.api.casting.mishaps.Mishap
import at.petrak.hexcasting.api.casting.mishaps.MishapInvalidIota
import at.petrak.hexcasting.api.casting.mishaps.MishapNotEnoughArgs
import at.petrak.hexcasting.api.casting.mishaps.MishapNotEnoughMedia
import at.petrak.hexcasting.common.lib.hex.HexEvalSounds
import at.petrak.hexcasting.common.lib.hex.HexIotaTypes
import cn.xm1221.MieHexRevolution.api.casting.iota.RenderIota
import cn.xm1221.MieHexRevolution.api.casting.mishap.MishapRenderLimit
import cn.xm1221.MieHexRevolution.casting.actions.spells.sky.draws.AbstractDraw
import cn.xm1221.MieLib.config.MielibServerConfig
import cn.xm1221.MieLib.render.MieRender
import cn.xm1221.MieLib.render.MieRenderException
import cn.xm1221.MieLib.render.RenderShape
import cn.xm1221.MieLib.render.RenderStyle
import net.minecraft.Util
import net.minecraft.nbt.CompoundTag
import net.minecraft.nbt.DoubleTag
import net.minecraft.nbt.ListTag
import net.minecraft.nbt.Tag
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.phys.Vec3

/**
 * 参数方程曲线元运行帧：在当前施法环境中依次对 `t` 求值，并收集栈顶向量点列。
 */
class FrameParamCurve(
    val code: SpellList,
    val tStart: Double,
    val tEnd: Double,
    val steps: Int,
    val nextIdx: Int,
    val style: RenderStyle,
    val durationTicks: Long,
    val effSec: Double,
    val baseStack: List<Iota>,
    val accPoints: List<Vec3>,
) : ContinuationFrame {
    override val type: ContinuationFrame.Type<*> get() = TYPE

    override fun breakDownwards(stack: List<Iota>): Pair<Boolean, List<Iota>> =
        true to baseStack

    override fun evaluate(
        continuation: SpellContinuation,
        level: ServerLevel,
        harness: CastingVM,
    ): CastResult {
        val curStack = harness.image.stack
        if (curStack.isEmpty()) {
            return mishapResult(MishapNotEnoughArgs(1, 0), continuation, harness.image)
        }
        val top = curStack.last()
        if (top !is Vec3Iota) {
            return mishapResult(MishapInvalidIota.ofType(top, 0, "vector"), continuation, harness.image)
        }
        val v = top.vec3
        if (!v.x.isFinite() || !v.y.isFinite() || !v.z.isFinite()) {
            return mishapResult(MishapInvalidIota.ofType(top, 0, "vector"), continuation, harness.image)
        }
        try {
            harness.env.assertVecInRange(v)
        } catch (m: Mishap) {
            return mishapResult(m, continuation, harness.image)
        }

        val newAcc = ArrayList<Vec3>(accPoints.size + 1).apply {
            addAll(accPoints)
            add(v)
        }

        if (nextIdx < steps) {
            val t = tStart + (tEnd - tStart) * nextIdx / (steps - 1).toDouble()
            val cont2 = continuation
                .pushFrame(
                    FrameParamCurve(
                        code, tStart, tEnd, steps, nextIdx + 1,
                        style, durationTicks, effSec, baseStack, newAcc,
                    ),
                )
                .pushFrame(FrameEvaluate(code, true))
            val nextImage = harness.image
                .withUsedOp()
                .withResetEscape()
                .copy(stack = baseStack + DoubleIota(t))
            return CastResult(
                cast = ListIota(code),
                continuation = cont2,
                newData = nextImage,
                sideEffects = emptyList(),
                resolutionType = ResolvedPatternType.EVALUATED,
                sound = HexEvalSounds.THOTH,
            )
        }

        val deduped = AbstractDraw.dedupPolyline(newAcc)
        if (deduped.size < 2) {
            return mishapResult(
                MishapRenderLimit(MieRenderException.Reason.INVALID_SHAPE, "Polyline needs >= 2 distinct points"),
                continuation,
                harness.image.copy(stack = baseStack),
            )
        }

        val shape = RenderShape.Polyline(deduped)
        val maxExtent = MielibServerConfig.config.renderMaxShapeExtent
        if (!shape.maxExtent().isFinite() || shape.maxExtent() > maxExtent) {
            return mishapResult(
                MishapRenderLimit(MieRenderException.Reason.EXTENT_EXCEEDED, "%.1f/%.1f".format(shape.maxExtent(), maxExtent)),
                continuation,
                harness.image.copy(stack = baseStack),
            )
        }

        val cost = AbstractDraw.dustToMedia(
            AbstractDraw.BASE_DUST + AbstractDraw.polylineLength(deduped) * effSec * AbstractDraw.LINE_PER_BLOCK_SEC,
        )
        if (harness.env.extractMedia(cost, true) > 0L) {
            return mishapResult(
                MishapNotEnoughMedia(cost),
                continuation,
                harness.image.copy(stack = baseStack),
            )
        }

        val spell = object : RenderedSpell {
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
                        kind = RenderIota.Kind.CURVE,
                        dimension = env.world.dimension().location(),
                        anchor = shape.anchorPos(),
                        permanent = durationTicks < 0L,
                        colorRgb = AbstractDraw.previewColor(style),
                    ),
                )
                return image.copy(stack = image.stack + handle)
            }
        }

        val sideEffects = listOf(
            OperatorSideEffect.ConsumeMedia(cost),
            OperatorSideEffect.AttemptSpell(spell),
            OperatorSideEffect.Particles(ParticleSpray.burst(shape.anchorPos(), 0.8, 12)),
        )
        return CastResult(
            cast = ListIota(code),
            continuation = continuation,
            newData = harness.image.withResetEscape().copy(stack = baseStack),
            sideEffects = sideEffects,
            resolutionType = ResolvedPatternType.EVALUATED,
            sound = HexEvalSounds.SPELL,
        )
    }

    private fun mishapResult(
        mishap: Mishap,
        continuation: SpellContinuation,
        image: CastingImage,
    ): CastResult = CastResult(
        cast = ListIota(code),
        continuation = continuation,
        newData = image.withResetEscape(),
        sideEffects = listOf(OperatorSideEffect.DoMishap(mishap, Mishap.Context(null, null))),
        resolutionType = ResolvedPatternType.ERRORED,
        sound = HexEvalSounds.MISHAP,
    )

    override fun size(): Int = code.size() + baseStack.size + accPoints.size

    override fun serializeToNBT(): CompoundTag = CompoundTag().apply {
        put("code", IotaType.serialize(ListIota(code)))
        putDouble("t0", tStart)
        putDouble("t1", tEnd)
        putInt("steps", steps)
        putInt("nextIdx", nextIdx)
        put("style", style.toTag())
        putLong("dur", durationTicks)
        putDouble("effSec", effSec)
        put("base", IotaType.serialize(ListIota(baseStack)))
        val pts = ListTag()
        for (p in accPoints) {
            pts.add(ListTag().apply {
                add(DoubleTag.valueOf(p.x))
                add(DoubleTag.valueOf(p.y))
                add(DoubleTag.valueOf(p.z))
            })
        }
        put("pts", pts)
    }

    companion object {
        @JvmField
        val TYPE: ContinuationFrame.Type<FrameParamCurve> = object : ContinuationFrame.Type<FrameParamCurve> {
            override fun deserializeFromNBT(tag: CompoundTag, world: ServerLevel): FrameParamCurve {
                val code = (HexIotaTypes.LIST.deserialize(tag.getCompound("code"), world) ?: ListIota(emptyList())).list
                val base = (HexIotaTypes.LIST.deserialize(tag.getCompound("base"), world) ?: ListIota(emptyList())).list.toList()
                val ptsTag = tag.getList("pts", Tag.TAG_LIST.toInt())
                val pts = List(ptsTag.size) { i ->
                    val l = ptsTag.getList(i)
                    Vec3(l.getDouble(0), l.getDouble(1), l.getDouble(2))
                }
                return FrameParamCurve(
                    code = code,
                    tStart = tag.getDouble("t0"),
                    tEnd = tag.getDouble("t1"),
                    steps = tag.getInt("steps"),
                    nextIdx = tag.getInt("nextIdx"),
                    style = RenderStyle.fromTag(tag.getCompound("style")),
                    durationTicks = tag.getLong("dur"),
                    effSec = tag.getDouble("effSec"),
                    baseStack = base,
                    accPoints = pts,
                )
            }
        }
    }
}

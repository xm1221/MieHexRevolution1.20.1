package cn.xm1221.MieHexRevolution.casting.frame

import at.petrak.hexcasting.api.casting.ParticleSpray
import at.petrak.hexcasting.api.casting.RenderedSpell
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
import at.petrak.hexcasting.api.utils.TreeList
import at.petrak.hexcasting.common.lib.hex.HexEvalSounds
import cn.xm1221.MieHexRevolution.api.casting.iota.RenderIota
import cn.xm1221.MieHexRevolution.api.casting.mishap.MishapRenderLimit
import cn.xm1221.MieHexRevolution.casting.actions.spells.sky.draws.AbstractDraw
import cn.xm1221.MieLib.config.MielibServerConfig
import cn.xm1221.MieLib.render.MieRender
import cn.xm1221.MieLib.render.MieRenderException
import cn.xm1221.MieLib.render.RenderShape
import cn.xm1221.MieLib.render.RenderStyle
import com.mojang.serialization.Codec
import com.mojang.serialization.MapCodec
import com.mojang.serialization.codecs.RecordCodecBuilder
import net.minecraft.Util
import net.minecraft.nbt.CompoundTag
import net.minecraft.network.RegistryFriendlyByteBuf
import net.minecraft.network.codec.ByteBufCodecs
import net.minecraft.network.codec.StreamCodec
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.phys.Vec3

/**
 * 参数方程曲线元运行帧：在当前施法环境中依次对 `t` 求值，并收集栈顶向量点列。
 */
class FrameParamCurve(
    val code: TreeList<Iota>,
    val tStart: Double,
    val tEnd: Double,
    val steps: Int,
    val nextIdx: Int,
    val style: RenderStyle,
    val durationTicks: Long,
    val effSec: Double,
    val baseStack: TreeList<Iota>,
    val accPoints: List<Vec3>,
) : ContinuationFrame {
    override val type: ContinuationFrame.Type<*> get() = TYPE

    override fun breakDownwards(stack: TreeList<Iota>): Pair<Boolean, TreeList<Iota>> =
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
                .copy(stack = baseStack.appended(DoubleIota(t)))
            return CastResult(
                cast = ListIota(code),
                continuation = cont2,
                newData = nextImage,
                sideEffects = emptyList(),
                resolutionType = ResolvedPatternType.EVALUATED,
                sound = HexEvalSounds.THOTH.get(),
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
                return image.copy(stack = image.stack.appended(handle))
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
            sound = HexEvalSounds.SPELL.get(),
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
        sound = HexEvalSounds.MISHAP.get(),
    )

    override fun size(): Int = code.size + baseStack.size + accPoints.size

    companion object {
        private val TREE_LIST_CODEC: Codec<TreeList<Iota>> =
            IotaType.TYPED_CODEC.listOf().xmap({ TreeList.from(it) }, { it.toList() })

        private val VEC3_CODEC: Codec<Vec3> = RecordCodecBuilder.create { inst ->
            inst.group(
                Codec.DOUBLE.fieldOf("x").forGetter { it.x },
                Codec.DOUBLE.fieldOf("y").forGetter { it.y },
                Codec.DOUBLE.fieldOf("z").forGetter { it.z },
            ).apply(inst, ::Vec3)
        }

        private val STYLE_CODEC: Codec<RenderStyle> =
            CompoundTag.CODEC.xmap({ RenderStyle.fromTag(it) }, { it.toTag() })

        private val MAP_CODEC: MapCodec<FrameParamCurve> = RecordCodecBuilder.mapCodec { inst ->
            inst.group(
                TREE_LIST_CODEC.fieldOf("code").forGetter { it.code },
                Codec.DOUBLE.fieldOf("t0").forGetter { it.tStart },
                Codec.DOUBLE.fieldOf("t1").forGetter { it.tEnd },
                Codec.INT.fieldOf("steps").forGetter { it.steps },
                Codec.INT.fieldOf("nextIdx").forGetter { it.nextIdx },
                STYLE_CODEC.fieldOf("style").forGetter { it.style },
                Codec.LONG.fieldOf("dur").forGetter { it.durationTicks },
                Codec.DOUBLE.fieldOf("effSec").forGetter { it.effSec },
                TREE_LIST_CODEC.fieldOf("base").forGetter { it.baseStack },
                VEC3_CODEC.listOf().fieldOf("pts").forGetter { it.accPoints },
            ).apply(inst, ::FrameParamCurve)
        }

        private val IOTA_LIST_STREAM: StreamCodec<RegistryFriendlyByteBuf, List<Iota>> =
            IotaType.TYPED_STREAM_CODEC.apply(ByteBufCodecs.list())

        private val STREAM_CODEC: StreamCodec<RegistryFriendlyByteBuf, FrameParamCurve> = StreamCodec.of(
            { buf, f ->
                IOTA_LIST_STREAM.encode(buf, f.code.toList())
                buf.writeDouble(f.tStart)
                buf.writeDouble(f.tEnd)
                buf.writeVarInt(f.steps)
                buf.writeVarInt(f.nextIdx)
                buf.writeNbt(f.style.toTag(buf.registryAccess()))
                buf.writeVarLong(f.durationTicks)
                buf.writeDouble(f.effSec)
                IOTA_LIST_STREAM.encode(buf, f.baseStack.toList())
                buf.writeVarInt(f.accPoints.size)
                for (p in f.accPoints) {
                    buf.writeDouble(p.x)
                    buf.writeDouble(p.y)
                    buf.writeDouble(p.z)
                }
            },
            { buf ->
                val code = TreeList.from(IOTA_LIST_STREAM.decode(buf))
                val t0 = buf.readDouble()
                val t1 = buf.readDouble()
                val steps = buf.readVarInt()
                val nextIdx = buf.readVarInt()
                val styleTag = buf.readNbt() ?: CompoundTag()
                val style = RenderStyle.fromTag(styleTag, buf.registryAccess())
                val dur = buf.readVarLong()
                val effSec = buf.readDouble()
                val base = TreeList.from(IOTA_LIST_STREAM.decode(buf))
                val ptsCount = buf.readVarInt()
                val pts = List(ptsCount) {
                    Vec3(buf.readDouble(), buf.readDouble(), buf.readDouble())
                }
                FrameParamCurve(code, t0, t1, steps, nextIdx, style, dur, effSec, base, pts)
            },
        )

        @JvmField
        val TYPE: ContinuationFrame.Type<FrameParamCurve> = object : ContinuationFrame.Type<FrameParamCurve> {
            override fun codec(): MapCodec<FrameParamCurve> = MAP_CODEC

            override fun streamCodec(): StreamCodec<RegistryFriendlyByteBuf, FrameParamCurve> = STREAM_CODEC
        }
    }
}

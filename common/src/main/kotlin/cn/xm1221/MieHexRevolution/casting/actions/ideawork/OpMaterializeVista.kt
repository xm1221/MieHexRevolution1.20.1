package cn.xm1221.MieHexRevolution.casting.actions.ideawork

import at.petrak.hexcasting.api.casting.ParticleSpray
import at.petrak.hexcasting.api.casting.RenderedSpell
import at.petrak.hexcasting.api.casting.castables.SpellAction
import at.petrak.hexcasting.api.casting.eval.CastingEnvironment
import at.petrak.hexcasting.api.casting.getBool
import at.petrak.hexcasting.api.casting.getVec3
import at.petrak.hexcasting.api.casting.iota.Iota
import at.petrak.hexcasting.api.casting.mishaps.MishapInvalidIota
import cn.xm1221.MieHexRevolution.Miehex_revolution
import cn.xm1221.MieHexRevolution.api.casting.iota.VistaIota
import cn.xm1221.MieHexRevolution.api.casting.mishap.MishapRealmOperation
import cn.xm1221.MieHexRevolution.block.idea.IdeaBlock
import cn.xm1221.MieHexRevolution.block.idea.IdeaBlockEntity
import cn.xm1221.MieHexRevolution.casting.actions.spells.sky.draws.AbstractDraw
import cn.xm1221.MieHexRevolution.ideawork.IdeaRealmRuntime
import cn.xm1221.MieHexRevolution.ideawork.RealmPalette
import cn.xm1221.MieHexRevolution.networking.msg.MsgSkyTintS2C
import cn.xm1221.MieHexRevolution.registry.Miehex_revolutionBlocks
import cn.xm1221.MieLib.render.MieRender
import cn.xm1221.ideawork.IdeaWork
import cn.xm1221.ideawork.api.vfx.BuiltinVfxPresets
import cn.xm1221.ideawork.api.vfx.GenesisTimeline
import cn.xm1221.ideawork.api.worldgen.BlockPlacement
import cn.xm1221.ideawork.api.worldgen.GenerationStage
import cn.xm1221.ideawork.api.worldgen.StageCompileContext
import cn.xm1221.ideawork.api.worldgen.WorldBlueprint
import net.minecraft.core.BlockPos
import net.minecraft.resources.ResourceLocation
import net.minecraft.world.level.block.EntityBlock
import net.minecraft.world.phys.Vec3
import kotlin.math.max

/**
 * `[VistaIota, Vec(origin), Bool(asIdeaBlocks)] -> []`
 * Materializes a captured [VistaIota] snapshot in 3 staged passes (`solid`, `detail`, `light`).
 */
class OpMaterializeVista : SpellAction {
    override val argc: Int get() = 3

    override fun execute(args: List<Iota>, env: CastingEnvironment): SpellAction.Result {
        val vista = args[0] as? VistaIota
            ?: throw MishapInvalidIota.ofType(args[0], argc - 1, "vista_iota")
        val scene = MieRender.getVista(env.world.server, vista.data.sceneId)
            ?: throw MishapRealmOperation(MishapRealmOperation.Reason.VISTA_NOT_FOUND, vista.data.sceneId.toString())

        val originVec = args.getVec3(1, argc)
        env.assertVecInRange(originVec)
        val asIdeaBlocks = args.getBool(2, argc)
        val origin = BlockPos.containing(originVec)

        val palette = RealmPalette.fromEnv(env)
        val ideaDefault = Miehex_revolutionBlocks.IDEA_FULL.get().defaultBlockState()
        val solidList = ArrayList<BlockPlacement>()
        val detailList = ArrayList<BlockPlacement>()
        val lightList = ArrayList<BlockPlacement>()

        val halfX = scene.sizeX / 2
        val halfZ = scene.sizeZ / 2
        var dustCost = 2.0

        for (y in 0 until scene.sizeY) {
            for (z in 0 until scene.sizeZ) {
                for (x in 0 until scene.sizeX) {
                    val state = scene.getBlockState(x, y, z)
                    if (state.isAir) continue
                    val targetPos = BlockPos(origin.x + x - halfX, origin.y + y, origin.z + z - halfZ)
                    val useIdea = asIdeaBlocks || state.block is EntityBlock || state.block is IdeaBlock
                    val placement = if (useIdea) {
                        dustCost += 0.05
                        BlockPlacement(targetPos, ideaDefault) { level, pos ->
                            (level.getBlockEntity(pos) as? IdeaBlockEntity)?.applyMaterial(state)
                        }
                    } else {
                        dustCost += RealmPalette.blockRichnessCostDust(state)
                        BlockPlacement(targetPos, state)
                    }
                    when {
                        state.lightEmission > 0 -> lightList.add(placement)
                        @Suppress("DEPRECATION")
                        state.isSolid -> solidList.add(placement)
                        else -> detailList.add(placement)
                    }
                }
            }
        }

        val maxSide = max(scene.sizeX, max(scene.sizeY, scene.sizeZ)).coerceIn(1, 64)
        val cost = AbstractDraw.dustToMedia(dustCost)

        return SpellAction.Result(
            effect = object : RenderedSpell {
                override fun cast(env: CastingEnvironment) {
                    val stages = ArrayList<GenerationStage>()
                    if (solidList.isNotEmpty()) {
                        stages.add(staticStage("vista_solid", 10, BuiltinVfxPresets.TERRA_PULSE, palette.primaryRgb, solidList))
                    }
                    if (detailList.isNotEmpty()) {
                        stages.add(staticStage("vista_detail", 20, BuiltinVfxPresets.REALM_SHIMMER, palette.secondaryRgb, detailList))
                    }
                    if (lightList.isNotEmpty()) {
                        stages.add(staticStage("vista_light", 30, BuiltinVfxPresets.GENESIS_BLOOM, palette.primaryRgb, lightList))
                    }
                    if (stages.isEmpty()) return

                    val blueprint = WorldBlueprint.builder(Miehex_revolution.id("vista_materialize"))
                        .maxRadius(maxSide)
                        .maxTotalBlocks(200_000)
                        .apply { stages.forEach(::addStage) }
                        .build()

                    val dimId = env.world.dimension().location()
                    val timeline = GenesisTimeline.builder(dimId, origin, vista.data.sceneId)
                        .addVfxAt(0, BuiltinVfxPresets.GENESIS_RIFT, maxSide.toFloat().coerceAtLeast(3.0f), 40, colorRgb = palette.primaryRgb)
                        .addCallbackAt(0) { srv ->
                            val lvl = srv.getLevel(env.world.dimension()) ?: return@addCallbackAt
                            MsgSkyTintS2C(
                                dimension = dimId,
                                center = originVec,
                                radius = (maxSide * 2.0).coerceIn(16.0, 96.0),
                                color = IdeaRealmRuntime.rgbToVec3(palette.primaryRgb),
                                durationTicks = 120,
                                strength = 0.55,
                            ).sendToPlayers(lvl.players())
                        }
                        .addBlueprintAt(10, blueprint, maxSide)
                        .build()
                    IdeaWork.timelineService().launch(timeline)
                }
            },
            cost = cost,
            particles = listOf(ParticleSpray.burst(originVec, 2.0, 24)),
        )
    }

    private fun staticStage(
        stageId: String,
        stageOrder: Int,
        preset: ResourceLocation,
        colorRgb: Int,
        placements: List<BlockPlacement>,
    ): GenerationStage = object : GenerationStage {
        override val id: String = stageId
        override val order: Int = stageOrder
        override val vfxPresetId: ResourceLocation = preset
        override val vfxDurationTicks: Int = 45
        override val vfxColorRgb: Int = colorRgb

        override fun compile(context: StageCompileContext): List<BlockPlacement> = placements
    }
}

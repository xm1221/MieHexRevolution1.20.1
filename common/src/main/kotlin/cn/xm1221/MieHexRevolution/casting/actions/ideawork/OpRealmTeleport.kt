package cn.xm1221.MieHexRevolution.casting.actions.ideawork

import at.petrak.hexcasting.api.casting.ParticleSpray
import at.petrak.hexcasting.api.casting.RenderedSpell
import at.petrak.hexcasting.api.casting.castables.SpellAction
import at.petrak.hexcasting.api.casting.eval.CastingEnvironment
import at.petrak.hexcasting.api.casting.getEntity
import at.petrak.hexcasting.api.casting.iota.Iota
import at.petrak.hexcasting.api.casting.iota.NullIota
import cn.xm1221.MieHexRevolution.api.casting.mishap.MishapRealmOperation
import cn.xm1221.MieHexRevolution.casting.actions.ideawork.RealmActionSupport.getRealm
import cn.xm1221.MieHexRevolution.casting.actions.spells.sky.draws.AbstractDraw
import cn.xm1221.MieHexRevolution.ideawork.IdeaRealmRuntime
import cn.xm1221.MieHexRevolution.ideawork.IdeaRealmSavedData
import cn.xm1221.MieHexRevolution.ideawork.RealmPalette
import cn.xm1221.MieHexRevolution.ideawork.RealmPortalSupport
import cn.xm1221.MieHexRevolution.ideawork.noise.RealmBlueprint
import cn.xm1221.MieHexRevolution.networking.msg.MsgRealmTransitionS2C
import cn.xm1221.ideawork.IdeaWork
import cn.xm1221.ideawork.api.vfx.BuiltinVfxPresets
import cn.xm1221.ideawork.api.vfx.VfxCue
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.core.registries.Registries
import net.minecraft.resources.ResourceKey
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.RelativeMovement
import net.minecraft.world.phys.Vec3

/**
 * `[Entity, RealmIota | Null] -> []`
 * Teleports an entity to the target Idea Realm, or back to the Overworld if `Null` is passed.
 */
class OpRealmTeleport : SpellAction {
    override val argc: Int get() = 2

    override fun execute(args: List<Iota>, env: CastingEnvironment): SpellAction.Result {
        val target = args.getEntity(0, argc)
        if (target != env.castingEntity) {
            env.assertEntityInRange(target)
        }
        val arg1 = args[1]
        val realm = if (arg1 is NullIota) null else args.getRealm(1, argc)
        val server = env.world.server
        val dimService = IdeaWork.dimensionService()

        if (realm != null) {
            val handle = dimService.find(realm.data.dimId)
                ?: throw MishapRealmOperation(MishapRealmOperation.Reason.NOT_FOUND, realm.data.dimId.toString())
            val caster = env.castingEntity
            val casterIsOp = caster is ServerPlayer && caster.hasPermissions(2)
            val casterUuid = caster?.uuid ?: handle.owner
            if (casterUuid != null && !dimService.canEnter(realm.data.dimId, casterUuid, casterIsOp)) {
                throw MishapRealmOperation(MishapRealmOperation.Reason.ACCESS_DENIED, realm.data.dimId.toString())
            }
            if (target is ServerPlayer && !dimService.canEnter(realm.data.dimId, target.uuid, target.hasPermissions(2))) {
                throw MishapRealmOperation(MishapRealmOperation.Reason.ACCESS_DENIED, realm.data.dimId.toString())
            }
        }

        val palette = RealmPalette.fromEnv(env)
        val cost = AbstractDraw.dustToMedia(if (realm == null) 3.0 else 5.0)
        val originPos = target.position()

        return SpellAction.Result(
            effect = object : RenderedSpell {
                override fun cast(env: CastingEnvironment) {
                    if (realm == null) {
                        if (target is ServerPlayer) {
                            val res = dimService.returnPlayerToOverworld(target)
                            if (!res.isSuccess) {
                                throw MishapRealmOperation(MishapRealmOperation.Reason.OPERATION_FAILED, res.message)
                            }
                            MsgRealmTransitionS2C(palette.primaryRgb, palette.secondaryRgb, entering = false).sendToPlayer(target)
                        } else {
                            val overworld = server.overworld()
                            val rawSpawn = overworld.sharedSpawnPos
                            val safeSpawn = RealmActionSupport.surfaceAt(overworld, rawSpawn.x, rawSpawn.z) ?: rawSpawn
                            RealmPortalSupport.transferNonPlayerEntity(
                                target,
                                overworld,
                                safeSpawn.x + 0.5,
                                safeSpawn.y.toDouble(),
                                safeSpawn.z + 0.5,
                                target.yRot,
                                server.tickCount.toLong(),
                            )
                        }
                        return
                    }

                    val dimId = realm.data.dimId
                    if (!dimService.isMounted(dimId)) {
                        val mounted = dimService.mount(dimId)
                        if (!mounted.isSuccess) {
                            throw MishapRealmOperation(MishapRealmOperation.Reason.OPERATION_FAILED, mounted.message)
                        }
                    }

                    val targetKey = ResourceKey.create(Registries.DIMENSION, dimId)
                    val targetLevel = server.getLevel(targetKey)
                        ?: throw MishapRealmOperation(MishapRealmOperation.Reason.NOT_FOUND, dimId.toString())
                    val meta = IdeaRealmSavedData.get(server).get(dimId)
                    val bp = meta?.blueprintTag?.let { RealmBlueprint.fromTag(it) }
                    val padPalette = meta?.let {
                        RealmPalette.fromMeta(it.primaryRgb, it.secondaryRgb, it.seedItemId)
                    } ?: palette
                    val customPadBlock = bp?.biomes?.firstOrNull()?.spirit?.effectiveTopBlockId()
                        ?.let { BuiltInRegistries.BLOCK.getOptional(it).orElse(null)?.defaultBlockState() }
                        ?.takeIf { !it.isAir }
                    val padBlock = customPadBlock ?: padPalette.surfaceBlock

                    val gateInfo = if (bp != null) {
                        RealmPortalSupport.ensureRealmReturnGate(
                            server = server,
                            targetLevel = targetLevel,
                            dimId = dimId,
                            blueprint = bp,
                            padState = padBlock,
                            sourceDimId = null,
                            sourcePos = null,
                            ownerUuid = meta.ownerUuid,
                            builtRadius = meta.chunkRadius,
                        )
                    } else {
                        null
                    }
                    val landing = gateInfo?.let { (gPos, gFacing) -> gPos.relative(gFacing) }
                        ?: RealmActionSupport.findOrPrepareLanding(targetLevel, padBlock)
                    val arrivalYaw = gateInfo?.let { (_, gFacing) -> RealmPortalSupport.directionToYaw(gFacing) } ?: target.yRot

                    if (target is ServerPlayer) {
                        if (!dimService.canEnter(dimId, target.uuid, target.hasPermissions(2))) {
                            throw MishapRealmOperation(MishapRealmOperation.Reason.ACCESS_DENIED, dimId.toString())
                        }
                        RealmPortalSupport.recordTeleportCooldown(target.uuid, server.tickCount.toLong())
                        target.teleportTo(
                            targetLevel,
                            landing.x + 0.5,
                            landing.y.toDouble(),
                            landing.z + 0.5,
                            emptySet<RelativeMovement>(),
                            arrivalYaw,
                            target.xRot,
                        )
                        val pRgb = bp?.let { RealmPortalSupport.primaryAccentRgb(it) } ?: padPalette.primaryRgb
                        val sRgb = bp?.let { RealmPortalSupport.secondaryAccentRgb(it) } ?: padPalette.secondaryRgb
                        MsgRealmTransitionS2C(pRgb, sRgb, entering = true).sendToPlayer(target)
                        IdeaRealmRuntime.applyRealmTintIfInside(target)
                        IdeaRealmRuntime.syncRealmTimeIfInside(target)
                        IdeaRealmRuntime.maybeTriggerFirstEntryGenesis(server, targetLevel, target, landing)
                    } else {
                        RealmPortalSupport.transferNonPlayerEntity(
                            target,
                            targetLevel,
                            landing.x + 0.5,
                            landing.y.toDouble(),
                            landing.z + 0.5,
                            arrivalYaw,
                            server.tickCount.toLong(),
                        )
                    }

                    runCatching {
                        IdeaWork.vfxService().play(
                            VfxCue.builder(BuiltinVfxPresets.REALM_SHIMMER, dimId, Vec3.atCenterOf(landing))
                                .radius(3.5f)
                                .durationTicks(40)
                                .colorRgb(padPalette.primaryRgb)
                                .build(),
                        )
                    }
                }
            },
            cost = cost,
            particles = listOf(ParticleSpray.burst(originPos, 1.5, 20)),
        )
    }
}

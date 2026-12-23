package cn.xm1221.MieHexRevolution.casting.actions.ideawork

import at.petrak.hexcasting.api.casting.ParticleSpray
import at.petrak.hexcasting.api.casting.RenderedSpell
import at.petrak.hexcasting.api.casting.castables.SpellAction
import at.petrak.hexcasting.api.casting.eval.CastingEnvironment
import at.petrak.hexcasting.api.casting.eval.vm.CastingImage
import at.petrak.hexcasting.api.casting.getBlockPos
import at.petrak.hexcasting.api.casting.iota.Iota
import cn.xm1221.MieHexRevolution.api.casting.mishap.MishapRealmOperation
import cn.xm1221.MieHexRevolution.block.astrolabe.RealmAstrolabeBlockEntity
import cn.xm1221.MieHexRevolution.block.keystone.KeystonePhase
import cn.xm1221.MieHexRevolution.block.keystone.RealmKeystoneBlockEntity
import cn.xm1221.MieHexRevolution.casting.actions.spells.sky.draws.AbstractDraw
import cn.xm1221.MieHexRevolution.ideawork.RealmPalette
import net.minecraft.Util
import net.minecraft.world.phys.Vec3

/**
 * Great Spell — 开天 (Final Genesis Step): `[Vec(keystonePos)] -> [RealmIota]`
 *
 * When a World Keystone has finished incubating all required biome spirits, materials, and media,
 * casting this spell triggers dimensional genesis (or ring expansion), opens the 3D rift gate
 * above the Keystone, and yields the pure [cn.xm1221.MieHexRevolution.api.casting.iota.RealmIota].
 */
class OpRealmGenesis : SpellAction {
    override val argc: Int get() = 1

    override fun execute(args: List<Iota>, env: CastingEnvironment): SpellAction.Result {
        val pos = args.getBlockPos(0, argc)
        env.assertPosInRange(pos)
        val blockEntity = env.world.getBlockEntity(pos)
        if (blockEntity is RealmAstrolabeBlockEntity) {
            if (!blockEntity.isStructureFormed) {
                throw MishapRealmOperation(MishapRealmOperation.Reason.OPERATION_FAILED, "Astrolabe sanctuary incomplete")
            }
            val isAlreadyOpen = blockEntity.phase == KeystonePhase.OPEN && blockEntity.targetRadius <= blockEntity.builtRadius
            if (!isAlreadyOpen && blockEntity.phase != KeystonePhase.READY) {
                val req = blockEntity.currentRequirement()
                val detail = when (blockEntity.phase) {
                    KeystonePhase.INCUBATING -> {
                        val pct = ((blockEntity.incubationTicks.toFloat() / req.incubationTicks.coerceAtLeast(1)) * 100f).toInt()
                        "incubating $pct%"
                    }
                    else -> "configuring"
                }
                throw MishapRealmOperation(MishapRealmOperation.Reason.KEYSTONE_NOT_READY, detail)
            }
            val palette = RealmPalette.fromPigmentOnly(env)
            val cost = AbstractDraw.dustToMedia(if (isAlreadyOpen) 0.5 else 25.0)
            val center = Vec3.atCenterOf(pos).add(0.0, 1.5, 0.0)
            return SpellAction.Result(
                effect = object : RenderedSpell {
                    override fun cast(env: CastingEnvironment) {}

                    override fun cast(env: CastingEnvironment, image: CastingImage): CastingImage {
                        val currentBe = env.world.getBlockEntity(pos) as? RealmAstrolabeBlockEntity
                            ?: throw MishapRealmOperation(MishapRealmOperation.Reason.NOT_KEYSTONE, "${pos.x},${pos.y},${pos.z}")
                        val casterUuid = env.castingEntity?.uuid ?: Util.NIL_UUID
                        val iota = currentBe.performGenesis(env.world.server, casterUuid, palette)
                        return image.copy(stack = image.stack + iota)
                    }
                },
                cost = cost,
                particles = listOf(ParticleSpray.burst(center, if (isAlreadyOpen) 1.5 else 4.0, if (isAlreadyOpen) 16 else 48)),
            )
        }

        val be = blockEntity as? RealmKeystoneBlockEntity
            ?: throw MishapRealmOperation(MishapRealmOperation.Reason.NOT_KEYSTONE, "${pos.x},${pos.y},${pos.z}")
        if (be.isReturnGate) {
            throw MishapRealmOperation(MishapRealmOperation.Reason.KEYSTONE_LOCKED)
        }

        val isAlreadyOpen = be.phase == KeystonePhase.OPEN && be.targetRadius <= be.builtRadius
        if (!isAlreadyOpen && be.phase != KeystonePhase.READY) {
            val req = be.currentRequirement()
            val detail = when (be.phase) {
                KeystonePhase.INCUBATING -> {
                    val pct = ((be.incubationTicks.toFloat() / req.incubationTicks.coerceAtLeast(1)) * 100f).toInt()
                    "incubating $pct%"
                }
                else -> "configuring"
            }
            throw MishapRealmOperation(MishapRealmOperation.Reason.KEYSTONE_NOT_READY, detail)
        }

        val palette = RealmPalette.fromPigmentOnly(env)
        val cost = AbstractDraw.dustToMedia(if (isAlreadyOpen) 0.5 else 25.0)
        val center = Vec3.atCenterOf(pos).add(0.0, 1.5, 0.0)

        return SpellAction.Result(
            effect = object : RenderedSpell {
                override fun cast(env: CastingEnvironment) {}

                override fun cast(env: CastingEnvironment, image: CastingImage): CastingImage {
                    val currentBe = env.world.getBlockEntity(pos) as? RealmKeystoneBlockEntity
                        ?: throw MishapRealmOperation(MishapRealmOperation.Reason.NOT_KEYSTONE, "${pos.x},${pos.y},${pos.z}")
                    val casterUuid = env.castingEntity?.uuid ?: Util.NIL_UUID
                    val iota = currentBe.performGenesis(env.world.server, casterUuid, palette)
                    return image.copy(stack = image.stack + iota)
                }
            },
            cost = cost,
            particles = listOf(ParticleSpray.burst(center, if (isAlreadyOpen) 1.5 else 4.0, if (isAlreadyOpen) 16 else 48)),
        )
    }
}

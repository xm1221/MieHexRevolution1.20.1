package cn.xm1221.MieHexRevolution.casting.actions.spells.biome

import at.petrak.hexcasting.api.casting.ParticleSpray
import at.petrak.hexcasting.api.casting.RenderedSpell
import at.petrak.hexcasting.api.casting.castables.SpellAction
import at.petrak.hexcasting.api.casting.eval.CastingEnvironment
import at.petrak.hexcasting.api.casting.getBlockPos
import at.petrak.hexcasting.api.casting.iota.Iota
import at.petrak.hexcasting.api.casting.mishaps.MishapBadCaster
import at.petrak.hexcasting.api.casting.mishaps.MishapBadOffhandItem
import at.petrak.hexcasting.api.misc.MediaConstants
import cn.xm1221.MieHexRevolution.api.casting.mishap.MishapRealmOperation
import cn.xm1221.MieHexRevolution.item.BiomeSpiritItem
import cn.xm1221.MieHexRevolution.item.BiomeSpiritMode
import cn.xm1221.MieHexRevolution.item.BiomeSpiritSpec
import cn.xm1221.ideawork.IdeaWork
import net.minecraft.core.BlockPos
import net.minecraft.core.Holder
import net.minecraft.core.QuartPos
import net.minecraft.core.SectionPos
import net.minecraft.core.registries.Registries
import net.minecraft.resources.ResourceKey
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.item.ItemStack
import net.minecraft.world.level.biome.Biome
import net.minecraft.world.level.chunk.ChunkAccess
import net.minecraft.world.level.chunk.ChunkStatus
import net.minecraft.world.phys.Vec3

class OpArtificialNature : SpellAction {
    override val argc: Int
        get() = 1

    override fun execute(
        args: List<Iota>,
        env: CastingEnvironment,
    ): SpellAction.Result {
        val pos = args.getBlockPos(0, argc)
        env.assertPosInRangeForEditing(pos)

        val caster = env.castingEntity ?: throw MishapBadCaster()
        val offhand = caster.getItemInHand(env.otherHand)
        val spec = requireFilledSpirit(offhand)

        val level = env.world
        if (level.isOutsideBuildHeight(pos)) {
            throw MishapRealmOperation(
                MishapRealmOperation.Reason.OPERATION_FAILED,
                "Y=${pos.y} is outside build height",
            )
        }
        val chunkX = SectionPos.blockToSectionCoord(pos.x)
        val chunkZ = SectionPos.blockToSectionCoord(pos.z)
        if (level.getChunk(chunkX, chunkZ, ChunkStatus.FULL, false) == null) {
            throw MishapRealmOperation(
                MishapRealmOperation.Reason.OPERATION_FAILED,
                "Chunk ($chunkX, $chunkZ) is not loaded",
            )
        }

        validateSpiritBiome(level, offhand, spec)

        return SpellAction.Result(
            effect = Result(pos),
            cost = COST,
            particles = listOf(ParticleSpray.burst(Vec3.atCenterOf(pos), 1.5, 16)),
        )
    }

    private class Result(private val pos: BlockPos) : RenderedSpell {
        override fun cast(env: CastingEnvironment) {
            val caster = env.castingEntity ?: return
            val offhand = caster.getItemInHand(env.otherHand)
            if (offhand.isEmpty || offhand.item !is BiomeSpiritItem) return
            val spec = BiomeSpiritItem.readSpec(offhand)
            if (spec.mode == BiomeSpiritMode.BLANK) return

            val level = env.world
            if (level.isOutsideBuildHeight(pos)) return
            val chunkX = SectionPos.blockToSectionCoord(pos.x)
            val chunkZ = SectionPos.blockToSectionCoord(pos.z)
            val chunk = level.getChunk(chunkX, chunkZ, ChunkStatus.FULL, false) ?: return

            val biomeHolder = resolveBiomeHolder(level, offhand, spec)
            setBiomeCell(level, chunk, pos, biomeHolder)

            offhand.shrink(1)
            (caster as? ServerPlayer)?.inventoryMenu?.broadcastChanges()
        }
    }

    companion object {
        private val COST: Long = MediaConstants.DUST_UNIT

        private fun requireFilledSpirit(stack: ItemStack): BiomeSpiritSpec {
            if (stack.isEmpty || stack.item !is BiomeSpiritItem) {
                throw MishapBadOffhandItem.of(stack, "biome_spirit")
            }
            val spec = BiomeSpiritItem.readSpec(stack)
            if (spec.mode == BiomeSpiritMode.BLANK) {
                throw MishapBadOffhandItem.of(stack, "biome_spirit")
            }
            return spec
        }

        private fun validateSpiritBiome(level: ServerLevel, offhand: ItemStack, spec: BiomeSpiritSpec) {
            when (spec.mode) {
                BiomeSpiritMode.BLANK -> throw MishapBadOffhandItem.of(offhand, "biome_spirit")
                BiomeSpiritMode.EXISTING -> {
                    val id = spec.existingBiomeId ?: throw MishapBadOffhandItem.of(offhand, "biome_spirit")
                    val key = ResourceKey.create(Registries.BIOME, id)
                    if (!level.registryAccess().registryOrThrow(Registries.BIOME).getHolder(key).isPresent) {
                        throw MishapBadOffhandItem.of(offhand, "biome_spirit")
                    }
                }
                BiomeSpiritMode.CUSTOM -> {
                    if (!IdeaWork.isInitialized()) {
                        throw MishapRealmOperation(
                            MishapRealmOperation.Reason.OPERATION_FAILED,
                            "IdeaWork is not initialized",
                        )
                    }
                    val service = IdeaWork.biomeService()
                    val dynSpec = spec.toDynamicBiomeSpec()
                    if (service.findByHash(dynSpec.canonicalHash()) == null && service.count() >= service.maxQuota()) {
                        throw MishapRealmOperation(
                            MishapRealmOperation.Reason.OPERATION_FAILED,
                            "Dynamic biome quota exceeded (${service.maxQuota()})",
                        )
                    }
                }
            }
        }

        private fun resolveBiomeHolder(
            level: ServerLevel,
            offhand: ItemStack,
            spec: BiomeSpiritSpec,
        ): Holder<Biome> {
            val registry = level.registryAccess().registryOrThrow(Registries.BIOME)
            return when (spec.mode) {
                BiomeSpiritMode.BLANK -> throw MishapBadOffhandItem.of(offhand, "biome_spirit")
                BiomeSpiritMode.EXISTING -> {
                    val id = spec.existingBiomeId ?: throw MishapBadOffhandItem.of(offhand, "biome_spirit")
                    val key = ResourceKey.create(Registries.BIOME, id)
                    registry.getHolder(key).orElseThrow {
                        MishapRealmOperation(MishapRealmOperation.Reason.OPERATION_FAILED, "Unknown biome: $id")
                    }
                }
                BiomeSpiritMode.CUSTOM -> {
                    if (!IdeaWork.isInitialized()) {
                        throw MishapRealmOperation(
                            MishapRealmOperation.Reason.OPERATION_FAILED,
                            "IdeaWork is not initialized",
                        )
                    }
                    val op = IdeaWork.biomeService().registerOrGet(spec.toDynamicBiomeSpec())
                    val record = op.value ?: throw MishapRealmOperation(
                        MishapRealmOperation.Reason.OPERATION_FAILED,
                        op.message,
                    )
                    registry.getHolder(record.key).orElseThrow {
                        MishapRealmOperation(
                            MishapRealmOperation.Reason.OPERATION_FAILED,
                            "Registered biome missing: ${record.id}",
                        )
                    }
                }
            }
        }

        private fun setBiomeCell(
            level: ServerLevel,
            chunk: ChunkAccess,
            pos: BlockPos,
            biomeHolder: Holder<Biome>,
        ) {
            val qx = QuartPos.fromBlock(pos.x)
            val qy = QuartPos.fromBlock(pos.y)
            val qz = QuartPos.fromBlock(pos.z)
            chunk.fillBiomesFromNoise(
                { x, y, z, _ ->
                    if (x == qx && y == qy && z == qz) biomeHolder else chunk.getNoiseBiome(x, y, z)
                },
                level.chunkSource.randomState().sampler(),
            )
            chunk.setUnsaved(true)
            level.chunkSource.chunkMap.resendBiomesForChunks(listOf(chunk))
        }
    }
}

package cn.xm1221.MieHexRevolution.block.keystone

import at.petrak.hexcasting.api.misc.MediaConstants
import at.petrak.hexcasting.api.mod.HexTags
import at.petrak.hexcasting.common.lib.HexItems
import cn.xm1221.MieHexRevolution.item.BiomeSpiritItem
import cn.xm1221.MieHexRevolution.registry.Miehex_revolutionBlockEntities
import net.minecraft.ChatFormatting
import net.minecraft.core.BlockPos
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.network.chat.Component
import net.minecraft.server.level.ServerPlayer
import net.minecraft.sounds.SoundEvents
import net.minecraft.sounds.SoundSource
import net.minecraft.world.Containers
import net.minecraft.world.InteractionHand
import net.minecraft.world.InteractionResult
import net.minecraft.world.entity.EquipmentSlot
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.BlockItem
import net.minecraft.world.item.ItemStack
import net.minecraft.world.level.BlockGetter
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.EntityBlock
import net.minecraft.world.level.block.SoundType
import net.minecraft.world.level.block.entity.BlockEntity
import net.minecraft.world.level.block.entity.BlockEntityTicker
import net.minecraft.world.level.block.entity.BlockEntityType
import net.minecraft.world.level.block.state.BlockBehaviour
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.block.state.StateDefinition
import net.minecraft.world.level.block.state.properties.IntegerProperty
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.shapes.CollisionContext
import net.minecraft.world.phys.shapes.Shapes
import net.minecraft.world.phys.shapes.VoxelShape

/**
 * World Keystone pedestal block: players feed biome spirits, materials, and media into it,
 * inspect it with a Scrying Lens, and step through the open 3D dimensional gate above it.
 */
class RealmKeystoneBlock : Block(
    BlockBehaviour.Properties.of()
        .strength(4.0f, 1200.0f)
        .sound(SoundType.AMETHYST)
        .requiresCorrectToolForDrops()
        .noOcclusion()
        .lightLevel { state -> state.getValue(LIGHT) },
), EntityBlock {

    init {
        registerDefaultState(stateDefinition.any().setValue(LIGHT, KeystonePhase.CONFIGURING.lightLevel))
    }

    override fun createBlockStateDefinition(builder: StateDefinition.Builder<Block, BlockState>) {
        builder.add(LIGHT)
    }

    override fun getShape(
        state: BlockState,
        level: BlockGetter,
        pos: BlockPos,
        context: CollisionContext,
    ): VoxelShape = SHAPE

    override fun newBlockEntity(pos: BlockPos, state: BlockState): BlockEntity =
        RealmKeystoneBlockEntity(Miehex_revolutionBlockEntities.REALM_KEYSTONE_BE.get(), pos, state)

    override fun setPlacedBy(
        level: Level,
        pos: BlockPos,
        state: BlockState,
        placer: LivingEntity?,
        stack: ItemStack,
    ) {
        super.setPlacedBy(level, pos, state, placer, stack)
        if (!level.isClientSide) {
            val be = level.getBlockEntity(pos) as? RealmKeystoneBlockEntity ?: return
            be.initializeOnPlace(placer?.uuid, level.server?.overworld()?.seed ?: 0L, pos)
        }
    }

    override fun <T : BlockEntity> getTicker(
        level: Level,
        state: BlockState,
        type: BlockEntityType<T>,
    ): BlockEntityTicker<T>? {
        if (level.isClientSide) return null
        if (type != Miehex_revolutionBlockEntities.REALM_KEYSTONE_BE.get()) return null
        return BlockEntityTicker { lvl, pos, st, be ->
            (be as? RealmKeystoneBlockEntity)?.serverTick(lvl, pos, st)
        }
    }

    override fun use(
        state: BlockState,
        level: Level,
        pos: BlockPos,
        player: Player,
        hand: InteractionHand,
        hit: BlockHitResult,
    ): InteractionResult {
        val be = level.getBlockEntity(pos) as? RealmKeystoneBlockEntity ?: return InteractionResult.PASS
        val held = player.getItemInHand(hand)

        // 1. Never swallow Hex Casting staves
        if (held.`is`(HexTags.Items.STAVES)) {
            return InteractionResult.PASS
        }

        // 2. Actively holding Scrying Lens prints full ledger report
        if (held.item == HexItems.SCRYING_LENS) {
            if (!level.isClientSide) {
                be.sendDetailedLensReport(player)
                level.playSound(null, pos, SoundEvents.AMETHYST_BLOCK_RESONATE, SoundSource.BLOCKS, 0.55f, 1.2f)
            }
            return InteractionResult.sidedSuccess(level.isClientSide)
        }

        // 3. Feed Biome Spirit (only before initial Genesis)
        if (!be.isCreated && !held.isEmpty && held.item is BiomeSpiritItem) {
            if (!level.isClientSide) {
                val spec = BiomeSpiritItem.readSpec(held)
                val nameComp = held.hoverName
                if (be.sealBiomeSpiritAuto(spec)) {
                    if (!player.abilities.instabuild) held.shrink(1)
                    level.playSound(null, pos, SoundEvents.ENCHANTMENT_TABLE_USE, SoundSource.BLOCKS, 0.9f, 1.15f)
                    player.displayClientMessage(
                        Component.translatable(
                            "miehex_revolution.keystone.feed.biome",
                            nameComp,
                            be.blueprint.biomes.size,
                        ).withStyle(ChatFormatting.GREEN),
                        true,
                    )
                }
            }
            return InteractionResult.sidedSuccess(level.isClientSide)
        }

        // 4. Feed needed media (dust/shard/charged/phial/battery) or material block
        if (!held.isEmpty && be.phase == KeystonePhase.CONFIGURING && be.canAcceptItem(held)) {
            if (!level.isClientSide) {
                val consume = !player.abilities.instabuild
                val result = be.offerMaterialStack(held, consumeFromStack = consume)
                if (result.accepted) {
                    val req = be.currentRequirement()
                    if (result.mediaAdded > 0L) {
                        val addedDust = (result.mediaAdded / MediaConstants.DUST_UNIT).coerceAtLeast(1L)
                        val haveDust = be.suppliedMedia / MediaConstants.DUST_UNIT
                        val needDust = req.mediaCost / MediaConstants.DUST_UNIT
                        player.displayClientMessage(
                            Component.translatable(
                                "miehex_revolution.keystone.feed.media",
                                addedDust,
                                haveDust,
                                needDust,
                            ).withStyle(ChatFormatting.LIGHT_PURPLE),
                            true,
                        )
                    } else {
                        val matId = result.matchedBlockId
                        val label: Component = matId?.let { id ->
                            BuiltInRegistries.BLOCK.getOptional(id).map<Component> { it.name }.orElse(result.label ?: held.hoverName)
                        } ?: result.label ?: held.hoverName
                        val have = matId?.let { be.suppliedMaterials[it] ?: 0 } ?: 0
                        val need = matId?.let { req.materials[it] ?: 0 } ?: 0
                        player.displayClientMessage(
                            Component.translatable(
                                "miehex_revolution.keystone.feed.material",
                                result.consumedCount,
                                label,
                                have,
                                need,
                            ).withStyle(ChatFormatting.AQUA),
                            true,
                        )
                    }
                    level.playSound(null, pos, SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.BLOCKS, 0.8f, 1.15f)
                }
            }
            return InteractionResult.sidedSuccess(level.isClientSide)
        }

        // 5. Prevent offhand double-triggering for empty-hand / fallback actions
        if (hand == InteractionHand.OFF_HAND) {
            return InteractionResult.PASS
        }

        // 6. Crouch + empty hand before Genesis: pop last sealed Biome Spirit back out
        if (player.isShiftKeyDown && held.isEmpty && !be.isCreated && be.blueprint.biomes.isNotEmpty()) {
            if (!level.isClientSide) {
                val popped = be.popLastBiomeSpirit()
                if (popped != null) {
                    val stack = BiomeSpiritItem.createStackFromSpec(popped)
                    val nameComp = stack.hoverName
                    if (!player.addItem(stack)) {
                        Containers.dropItemStack(level, pos.x + 0.5, pos.y + 1.1, pos.z + 0.5, stack)
                    }
                    level.playSound(null, pos, SoundEvents.ITEM_PICKUP, SoundSource.BLOCKS, 0.7f, 0.9f)
                    player.displayClientMessage(
                        Component.translatable("miehex_revolution.keystone.pop.biome", nameComp)
                            .withStyle(ChatFormatting.YELLOW),
                        true,
                    )
                }
            }
            return InteractionResult.sidedSuccess(level.isClientSide)
        }

        // 7. Empty hand on open Keystone: crouch+lens inspects, otherwise enter the Realm
        if (held.isEmpty && be.linkedDimId != null) {
            if (!level.isClientSide) {
                if (player.isShiftKeyDown && isWearingScryingLens(player)) {
                    be.sendDetailedLensReport(player)
                    level.playSound(null, pos, SoundEvents.AMETHYST_BLOCK_RESONATE, SoundSource.BLOCKS, 0.55f, 1.2f)
                } else if (player is ServerPlayer) {
                    be.teleportPlayerThroughGate(player)
                }
            }
            return InteractionResult.sidedSuccess(level.isClientSide)
        }

        // 8. Empty hand on non-open Keystone: full report if wearing Scrying Lens, else compact actionbar status
        if (held.isEmpty) {
            if (!level.isClientSide) {
                if (isWearingScryingLens(player)) {
                    be.sendDetailedLensReport(player)
                    level.playSound(null, pos, SoundEvents.AMETHYST_BLOCK_RESONATE, SoundSource.BLOCKS, 0.55f, 1.2f)
                } else {
                    be.sendCompactStatusActionbar(player)
                }
            }
            return InteractionResult.sidedSuccess(level.isClientSide)
        }

        // 9. Holding an unneeded BlockItem while standing during configuration: show helpful missing-material hint
        if (!held.isEmpty && !player.isShiftKeyDown && held.item is BlockItem && be.phase == KeystonePhase.CONFIGURING) {
            if (!level.isClientSide) {
                be.sendUnneededItemHint(player)
            }
            return InteractionResult.sidedSuccess(level.isClientSide)
        }

        return InteractionResult.PASS
    }

    override fun onRemove(
        state: BlockState,
        level: Level,
        pos: BlockPos,
        newState: BlockState,
        movedByPiston: Boolean,
    ) {
        if (!state.`is`(newState.block)) {
            val be = level.getBlockEntity(pos) as? RealmKeystoneBlockEntity
            if (be != null && !level.isClientSide) {
                val pending = be.drainPendingInput()
                if (!pending.isEmpty) {
                    Containers.dropItemStack(level, pos.x + 0.5, pos.y + 0.5, pos.z + 0.5, pending)
                }
                if (!be.isCreated) {
                    for (entry in be.blueprint.biomes) {
                        val stack = BiomeSpiritItem.createStackFromSpec(entry.spirit)
                        Containers.dropItemStack(level, pos.x + 0.5, pos.y + 0.7, pos.z + 0.5, stack)
                    }
                }
            }
        }
        super.onRemove(state, level, pos, newState, movedByPiston)
    }

    private fun isWearingScryingLens(player: Player): Boolean =
        player.getItemBySlot(EquipmentSlot.HEAD).item == HexItems.SCRYING_LENS ||
            player.getItemInHand(InteractionHand.OFF_HAND).item == HexItems.SCRYING_LENS

    companion object {
        val LIGHT: IntegerProperty = IntegerProperty.create("light", 0, 15)
        private val SHAPE: VoxelShape = Shapes.or(
            box(0.0, 0.0, 0.0, 16.0, 4.0, 16.0),
            box(1.0, 4.0, 1.0, 15.0, 5.0, 15.0),
            box(1.0, 5.0, 1.0, 15.0, 12.0, 15.0),
            box(1.0, 12.0, 1.0, 15.0, 15.0, 15.0),
            box(5.0, 15.0, 5.0, 11.0, 16.0, 11.0),
        )
    }
}

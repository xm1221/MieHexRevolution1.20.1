package cn.xm1221.MieHexRevolution.block.keystone

import at.petrak.hexcasting.api.misc.MediaConstants
import at.petrak.hexcasting.api.mod.HexTags
import at.petrak.hexcasting.common.particles.ConjureParticleOptions
import cn.xm1221.MieHexRevolution.block.astrolabe.RealmSanctumStructure
import cn.xm1221.MieHexRevolution.ideawork.noise.RealmBlueprint
import cn.xm1221.MieHexRevolution.item.BiomeSpiritItem
import cn.xm1221.MieHexRevolution.registry.Miehex_revolutionBlockEntities
import dev.architectury.registry.menu.MenuRegistry
import net.minecraft.ChatFormatting
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.particles.ParticleTypes
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.network.chat.Component
import cn.xm1221.MieHexRevolution.util.MiehexAdvancements
import net.minecraft.server.level.ServerPlayer
import net.minecraft.sounds.SoundEvents
import net.minecraft.sounds.SoundSource
import net.minecraft.util.RandomSource
import net.minecraft.world.Containers
import net.minecraft.world.InteractionHand
import net.minecraft.world.InteractionResult
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.TooltipFlag
import net.minecraft.world.item.context.BlockPlaceContext
import net.minecraft.world.level.BlockGetter
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.EntityBlock
import net.minecraft.world.level.block.HorizontalDirectionalBlock
import net.minecraft.world.level.block.Mirror
import net.minecraft.world.level.block.Rotation
import net.minecraft.world.level.block.SoundType
import net.minecraft.world.level.block.entity.BlockEntity
import net.minecraft.world.level.block.entity.BlockEntityTicker
import net.minecraft.world.level.block.entity.BlockEntityType
import net.minecraft.world.level.block.state.BlockBehaviour
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.block.state.StateDefinition
import net.minecraft.world.level.block.state.properties.DirectionProperty
import net.minecraft.world.level.block.state.properties.IntegerProperty
import net.minecraft.world.level.storage.loot.LootParams
import net.minecraft.world.level.storage.loot.parameters.LootContextParams
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.shapes.CollisionContext
import net.minecraft.world.phys.shapes.Shapes
import net.minecraft.world.phys.shapes.VoxelShape

/**
 * World Keystone pedestal & Realm Sanctum multiblock centerpiece:
 * - Standalone: feed Biome Spirits, materials, and media directly (or via Hex spells & hoppers),
 *   inspect via Scrying Lens, or crouch-right-click with an empty hand to project the Sanctum guide.
 * - Formed 5×5×4 Realm Sanctum: right-clicking opens the Sanctum Console GUI for click-to-imprint
 *   noise/sky configuration, biome spirit slotting, material/media deposit, and direct Genesis.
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
        registerDefaultState(
            stateDefinition.any()
                .setValue(LIGHT, KeystonePhase.CONFIGURING.lightLevel)
                .setValue(FACING, Direction.NORTH),
        )
    }

    override fun createBlockStateDefinition(builder: StateDefinition.Builder<Block, BlockState>) {
        builder.add(LIGHT, FACING)
    }

    override fun getStateForPlacement(context: BlockPlaceContext): BlockState =
        defaultBlockState().setValue(FACING, context.horizontalDirection.opposite)

    @Suppress("OVERRIDE_DEPRECATION")
    override fun rotate(state: BlockState, rotation: Rotation): BlockState =
        state.setValue(FACING, rotation.rotate(state.getValue(FACING)))

    @Suppress("OVERRIDE_DEPRECATION")
    override fun mirror(state: BlockState, mirror: Mirror): BlockState =
        @Suppress("DEPRECATION")
        state.rotate(mirror.getRotation(state.getValue(FACING)))

    @Suppress("OVERRIDE_DEPRECATION")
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
            val savedMedia = stack.tag?.getLong(RealmKeystoneBlockEntity.KEY_ITEM_MEDIA) ?: 0L
            if (savedMedia > 0L) {
                be.restoreStoredMediaFromItem(savedMedia)
            }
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

    @Suppress("OVERRIDE_DEPRECATION")
    override fun use(
        state: BlockState,
        level: Level,
        pos: BlockPos,
        player: Player,
        hand: InteractionHand,
        hit: BlockHitResult,
    ): InteractionResult {
        // 0. Never auto-drain or double-trigger offhand items (especially offhand Phials/Batteries while holding a Staff!)
        if (hand == InteractionHand.OFF_HAND) {
            return InteractionResult.PASS
        }

        val be = level.getBlockEntity(pos) as? RealmKeystoneBlockEntity ?: return InteractionResult.PASS
        val held = player.getItemInHand(hand)

        // 1. Never swallow Hex Casting staves so casting in front of a Keystone works naturally
        if (held.`is`(HexTags.Items.STAVES)) {
            return InteractionResult.PASS
        }

        // 2. Return gate: show compact target actionbar
        if (be.isReturnGate) {
            if (!level.isClientSide) {
                be.sendCompactStatusActionbar(player)
            }
            return InteractionResult.sidedSuccess(level.isClientSide)
        }

        // 3. Crouch + empty hand: toggle Sanctum multiblock build projection (never blocked by sealed Biome Spirits!)
        if (player.isShiftKeyDown && held.isEmpty) {
            if (!be.isStructureFormed || RealmSanctumStructure.isClientVisualizing()) {
                if (level.isClientSide) {
                    val hasPatchouli = dev.architectury.platform.Platform.isModLoaded("patchouli")
                    if (hasPatchouli) {
                        val nowOn = RealmSanctumStructure.toggleClientVisualize(pos)
                        level.playSound(player, pos, SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.BLOCKS, 0.7f, if (nowOn) 1.2f else 0.9f)
                        player.displayClientMessage(
                            Component.translatable(if (nowOn) "miehex_revolution.astrolabe.guide_on" else "miehex_revolution.astrolabe.guide_off")
                                .withStyle(if (nowOn) ChatFormatting.AQUA else ChatFormatting.GRAY),
                            true,
                        )
                    }
                    return InteractionResult.SUCCESS
                } else if (!dev.architectury.platform.Platform.isModLoaded("patchouli")) {
                    val res = RealmSanctumStructure.validate(level, pos)
                    val missing = res.firstMissingName ?: Component.empty()
                    player.displayClientMessage(
                        Component.translatable("miehex_revolution.astrolabe.incomplete", res.matchedStructuralCount, res.totalStructuralCount, missing)
                            .withStyle(ChatFormatting.YELLOW),
                        true,
                    )
                }
                return InteractionResult.CONSUME
            }
        }

        // 4. Ownership guard: non-owners cannot modify/feed/open another caster's Keystone
        if (!be.canPlayerModify(player)) {
            if (!level.isClientSide) {
                if (be.hasOpenGate) {
                    be.sendCompactStatusActionbar(player)
                } else {
                    level.playSound(null, pos, SoundEvents.VILLAGER_NO, SoundSource.BLOCKS, 0.6f, 1.0f)
                    player.displayClientMessage(
                        Component.translatable("hexcasting.mishap.miehex_revolution.realm.not_owner")
                            .withStyle(ChatFormatting.RED),
                        true,
                    )
                }
            }
            return InteractionResult.sidedSuccess(level.isClientSide)
        }

        // 5. Direct-feed Biome Spirit (only before initial Genesis)
        if (!be.isCreated && !held.isEmpty && held.item is BiomeSpiritItem) {
            if (!level.isClientSide) {
                val spec = BiomeSpiritItem.readSpec(held)
                val nameComp = BiomeSpiritItem.pureBiomeName(spec)
                when (be.sealBiomeSpiritAuto(spec)) {
                    SealBiomeResult.ADDED -> {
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
                    SealBiomeResult.DUPLICATE -> {
                        level.playSound(null, pos, SoundEvents.VILLAGER_NO, SoundSource.BLOCKS, 0.6f, 1.0f)
                        player.displayClientMessage(
                            Component.translatable(
                                "miehex_revolution.keystone.feed.biome_duplicate",
                                nameComp,
                            ).withStyle(ChatFormatting.YELLOW),
                            true,
                        )
                    }
                    SealBiomeResult.FULL -> {
                        level.playSound(null, pos, SoundEvents.VILLAGER_NO, SoundSource.BLOCKS, 0.6f, 1.0f)
                        player.displayClientMessage(
                            Component.translatable(
                                "miehex_revolution.keystone.feed.biome_full",
                                RealmBlueprint.MAX_BIOMES,
                            ).withStyle(ChatFormatting.RED),
                            true,
                        )
                    }
                    SealBiomeResult.LOCKED -> Unit
                }
            }
            return InteractionResult.sidedSuccess(level.isClientSide)
        }

        // 6. Direct-feed raw amethyst media (dust/shard/charged), required blocks, or Creative Infinite Matter
        //    (Reusable Phials/Batteries are fed via the GUI feeder slot or hoppers so right-click never drains casting reserves)
        if (!held.isEmpty && be.phase == KeystonePhase.CONFIGURING && be.canDirectFeedInWorld(held)) {
            if (!level.isClientSide) {
                val consume = !player.abilities.instabuild
                val result = be.offerMaterialStack(held, consumeFromStack = consume)
                if (result.accepted) {
                    val req = be.currentRequirement()
                    if (result.instantReady) {
                        // Visual bloom + level-up sound from offerMaterialStack already communicate instant readiness.
                    } else if (result.mediaAdded > 0L) {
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

        // 7. Any World Keystone (bare or formed Sanctum): right-click opens unified interactive Keystone GUI
        if (!level.isClientSide && player is ServerPlayer) {
            be.revalidateStructure(sync = true)
            if (be.isStructureFormed) {
                MiehexAdvancements.grant(player, "realm_sanctum")
            }
            MenuRegistry.openExtendedMenu(player, be)
        }
        return InteractionResult.sidedSuccess(level.isClientSide)
    }

    override fun appendHoverText(
        stack: ItemStack,
        level: BlockGetter?,
        tooltip: MutableList<Component>,
        flag: TooltipFlag,
    ) {
        super.appendHoverText(stack, level, tooltip, flag)
        val savedMedia = stack.tag?.getLong(RealmKeystoneBlockEntity.KEY_ITEM_MEDIA) ?: 0L
        val dust = savedMedia / MediaConstants.DUST_UNIT
        if (dust > 0L) {
            tooltip.add(
                Component.translatable("miehex_revolution.keystone.item.stored_media", dust)
                    .withStyle(ChatFormatting.LIGHT_PURPLE),
            )
        }
    }

    @Suppress("OVERRIDE_DEPRECATION")
    override fun getDrops(state: BlockState, params: LootParams.Builder): MutableList<ItemStack> {
        val be = params.getOptionalParameter(LootContextParams.BLOCK_ENTITY) as? RealmKeystoneBlockEntity
        if (be != null && be.isReturnGate) {
            return mutableListOf()
        }
        val drops = super.getDrops(state, params)
        if (be != null && be.suppliedMedia >= MediaConstants.DUST_UNIT) {
            val selfItem = asItem()
            for (drop in drops) {
                if (drop.item == selfItem) {
                    drop.orCreateTag.putLong(RealmKeystoneBlockEntity.KEY_ITEM_MEDIA, be.suppliedMedia)
                }
            }
        }
        return drops
    }

    @Suppress("OVERRIDE_DEPRECATION")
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
                Containers.dropContents(level, pos, be)
                if (!be.isCreated && !be.isReturnGate) {
                    for (spec in be.drainExtraUnSlottedBiomes()) {
                        val stack = BiomeSpiritItem.createStackFromSpec(spec)
                        Containers.dropItemStack(level, pos.x + 0.5, pos.y + 0.7, pos.z + 0.5, stack)
                    }
                }
                // Stored media is preserved on the dropped Keystone item NBT; stored materials are non-refundable.
            }
        }
        super.onRemove(state, level, pos, newState, movedByPiston)
    }

    override fun animateTick(state: BlockState, level: Level, pos: BlockPos, random: RandomSource) {
        val be = level.getBlockEntity(pos) as? RealmKeystoneBlockEntity ?: return

        if (be.isStructureFormed && random.nextInt(6) == 0) {
            val corner = RealmSanctumStructure.CORNER_CROWN_OFFSETS[random.nextInt(RealmSanctumStructure.CORNER_CROWN_OFFSETS.size)]
            val sx = pos.x + corner.x + 0.5
            val sy = pos.y + corner.y + 0.65
            val sz = pos.z + corner.z + 0.5
            level.addParticle(
                ParticleTypes.ENCHANT,
                pos.x + 0.5,
                pos.y + 2.25,
                pos.z + 0.5,
                (sx - (pos.x + 0.5)) * 0.40,
                sy - (pos.y + 2.25),
                (sz - (pos.z + 0.5)) * 0.40,
            )
        }

        if (!be.hasVisibleRift) return
        val cx = pos.x + 0.5
        val cy = pos.y + if (be.isStructureFormed) 2.35 else 2.20
        val cz = pos.z + 0.5
        val ox = (random.nextDouble() - 0.5) * 0.95
        val oy = (random.nextDouble() - 0.5) * 1.65
        val oz = (random.nextDouble() - 0.5) * 0.95
        if (random.nextInt(4) == 0) {
            val tintRgb = if (be.isReturnGate) 0x5CC8D8 else be.primaryAccentRgb()
            level.addParticle(
                ConjureParticleOptions((0xFF shl 24) or (tintRgb and 0xFFFFFF)),
                cx + ox,
                cy + oy,
                cz + oz,
                0.0,
                0.012 + random.nextDouble() * 0.01,
                0.0,
            )
        }
        if (random.nextInt(3) == 0) {
            level.addParticle(
                ParticleTypes.REVERSE_PORTAL,
                cx + ox * 0.75,
                cy + oy * 0.75,
                cz + oz * 0.75,
                -ox * 0.03,
                -oy * 0.015 + 0.015,
                -oz * 0.03,
            )
        }
    }

    companion object {
        val LIGHT: IntegerProperty = IntegerProperty.create("light", 0, 15)
        val FACING: DirectionProperty = HorizontalDirectionalBlock.FACING

        private val SHAPE: VoxelShape = Shapes.or(
            box(0.0, 0.0, 0.0, 16.0, 4.0, 16.0),
            box(1.0, 4.0, 1.0, 15.0, 5.0, 15.0),
            box(1.0, 5.0, 1.0, 15.0, 12.0, 15.0),
            box(1.0, 12.0, 1.0, 15.0, 15.0, 15.0),
            box(5.0, 15.0, 5.0, 11.0, 16.0, 11.0),
        )
    }
}

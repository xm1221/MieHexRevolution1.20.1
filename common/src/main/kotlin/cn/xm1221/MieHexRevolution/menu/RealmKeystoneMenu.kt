package cn.xm1221.MieHexRevolution.menu

import cn.xm1221.MieHexRevolution.block.keystone.RealmKeystoneBlockEntity
import cn.xm1221.MieHexRevolution.ideawork.RealmItemHelpers
import cn.xm1221.MieHexRevolution.item.BiomeSpiritItem
import cn.xm1221.MieHexRevolution.registry.Miehex_revolutionMenus
import net.minecraft.core.BlockPos
import net.minecraft.network.FriendlyByteBuf
import net.minecraft.world.Container
import net.minecraft.world.SimpleContainer
import net.minecraft.world.entity.player.Inventory
import net.minecraft.world.entity.player.Player
import net.minecraft.world.inventory.AbstractContainerMenu
import net.minecraft.world.inventory.Slot
import net.minecraft.world.item.ItemStack
import net.minecraft.world.phys.Vec3

/**
 * Unified Sanctum Console container menu for [RealmKeystoneBlockEntity]:
 * - Slots 0..5: Noise Map Focuses (Height, Temperature, Humidity, Continents, Erosion, Weirdness)
 * - Slot 6: Sky Color Dye / Hex Pigment (inside Atmosphere & Sky group)
 * - Slots 7..12: Biome Spirits (up to 6)
 * - Slot 13: Material / Media Feeder (inside Supply & Genesis group)
 * - Slots 14..49: Player inventory + hotbar
 */
class RealmKeystoneMenu(
    containerId: Int,
    playerInv: Inventory,
    val pos: BlockPos,
) : AbstractContainerMenu(Miehex_revolutionMenus.REALM_KEYSTONE.get(), containerId) {

    constructor(containerId: Int, playerInv: Inventory, buf: FriendlyByteBuf) :
        this(containerId, playerInv, buf.readBlockPos())

    val blockEntity: RealmKeystoneBlockEntity? =
        playerInv.player.level().getBlockEntity(pos) as? RealmKeystoneBlockEntity

    private val container: Container = blockEntity ?: SimpleContainer(RealmKeystoneBlockEntity.SLOT_COUNT)

    init {
        // 0..5: Noise Map Focus slots
        for (i in 0 until 6) {
            addSlot(object : Slot(container, RealmKeystoneBlockEntity.SLOT_NOISE_START + i, 160 + i * 18, 30) {
                override fun mayPlace(stack: ItemStack): Boolean =
                    (blockEntity?.let { !it.isCreated && !it.isReturnGate } ?: true) &&
                        RealmItemHelpers.extractNoiseMap(stack) != null

                override fun getMaxStackSize(): Int = 1
            })
        }

        // 6: Sky Dye / Pigment slot (grouped beside sky preset selector & swatch)
        addSlot(object : Slot(container, RealmKeystoneBlockEntity.SLOT_SKY_COLOR, 121, 216) {
            override fun mayPlace(stack: ItemStack): Boolean =
                (blockEntity?.let { !it.isCreated && !it.isReturnGate } ?: true) &&
                    RealmItemHelpers.extractSkyColorsRgb(stack).isNotEmpty()

            override fun getMaxStackSize(): Int = 1
        })

        // 7..12: Biome Spirit slots
        for (i in 0 until 6) {
            addSlot(object : Slot(container, RealmKeystoneBlockEntity.SLOT_BIOME_START + i, 160 + i * 18, 60) {
                override fun mayPlace(stack: ItemStack): Boolean =
                    (blockEntity?.let { !it.isCreated && !it.isReturnGate } ?: true) &&
                        stack.item is BiomeSpiritItem

                override fun getMaxStackSize(): Int = 1
            })
        }

        // 13: Material / Media Feeder slot (top-left of Supply & Genesis panel)
        addSlot(object : Slot(container, RealmKeystoneBlockEntity.SLOT_FEEDER, 161, 86) {
            override fun mayPlace(stack: ItemStack): Boolean =
                blockEntity?.canAcceptItem(stack) ?: false
        })

        // 14..40: Player main inventory (3 rows x 9 cols)
        for (row in 0 until 3) {
            for (col in 0 until 9) {
                addSlot(Slot(playerInv, col + row * 9 + 9, 171 + col * 18, 162 + row * 18))
            }
        }

        // 41..49: Player hotbar
        for (col in 0 until 9) {
            addSlot(Slot(playerInv, col, 171 + col * 18, 220))
        }
    }

    override fun stillValid(player: Player): Boolean {
        val be = blockEntity ?: return false
        if (be.isRemoved || be.isReturnGate) return false
        return player.distanceToSqr(Vec3.atCenterOf(pos)) <= 64.0
    }

    override fun quickMoveStack(player: Player, index: Int): ItemStack {
        val slot = slots.getOrNull(index) ?: return ItemStack.EMPTY
        if (!slot.hasItem()) return ItemStack.EMPTY

        val stack = slot.item
        val copy = stack.copy()
        val containerSlots = RealmKeystoneBlockEntity.SLOT_COUNT
        val playerInvStart = containerSlots
        val playerHotbarStart = playerInvStart + 27
        val playerEnd = playerInvStart + 36

        if (index < containerSlots) {
            if (!moveItemStackTo(stack, playerInvStart, playerEnd, true)) {
                return ItemStack.EMPTY
            }
        } else {
            val moved = when {
                RealmItemHelpers.extractNoiseMap(stack) != null ->
                    moveItemStackTo(
                        stack,
                        RealmKeystoneBlockEntity.SLOT_NOISE_START,
                        RealmKeystoneBlockEntity.SLOT_NOISE_END + 1,
                        false,
                    )
                RealmItemHelpers.extractSkyColorsRgb(stack).isNotEmpty() ->
                    moveItemStackTo(
                        stack,
                        RealmKeystoneBlockEntity.SLOT_SKY_COLOR,
                        RealmKeystoneBlockEntity.SLOT_SKY_COLOR + 1,
                        false,
                    )
                stack.item is BiomeSpiritItem ->
                    moveItemStackTo(
                        stack,
                        RealmKeystoneBlockEntity.SLOT_BIOME_START,
                        RealmKeystoneBlockEntity.SLOT_BIOME_END + 1,
                        false,
                    )
                blockEntity?.canAcceptItem(stack) == true ->
                    moveItemStackTo(
                        stack,
                        RealmKeystoneBlockEntity.SLOT_FEEDER,
                        RealmKeystoneBlockEntity.SLOT_FEEDER + 1,
                        false,
                    )
                index < playerHotbarStart ->
                    moveItemStackTo(stack, playerHotbarStart, playerEnd, false)
                else ->
                    moveItemStackTo(stack, playerInvStart, playerHotbarStart, false)
            }
            if (!moved) {
                return ItemStack.EMPTY
            }
        }

        if (stack.isEmpty) {
            slot.setByPlayer(ItemStack.EMPTY)
        } else {
            slot.setChanged()
        }
        if (stack.count == copy.count) {
            return ItemStack.EMPTY
        }
        slot.onTake(player, stack)
        return copy
    }
}

package cn.xm1221.MieHexRevolution.menu

import cn.xm1221.MieHexRevolution.block.keystone.RealmKeystoneBlockEntity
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
 * - Noise channels (0..5) and Sky Color are click-to-imprint virtual slots (never trap Focuses/Dyes).
 * - Menu slots 0..5: Biome Spirits (locked for both placement and pickup after initial Genesis).
 * - Menu slot 6: Material / Media / Infinite Matter Feeder.
 * - Menu slots 7..42: Player inventory + hotbar.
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

    private val viewer: Player = playerInv.player
    private val container: Container = blockEntity ?: SimpleContainer(RealmKeystoneBlockEntity.SLOT_COUNT)

    init {
        // 0..5: Biome Spirit slots (backed by container slots 7..12; locked after Genesis)
        for (i in 0 until 6) {
            addSlot(object : Slot(container, RealmKeystoneBlockEntity.SLOT_BIOME_START + i, 160 + i * 18, 60) {
                override fun mayPlace(stack: ItemStack): Boolean =
                    blockEntity?.let { it.canPlayerModify(viewer) && it.canPlaceBiomeSpirit(stack) } ?: (stack.item is BiomeSpiritItem)

                override fun mayPickup(player: Player): Boolean =
                    blockEntity?.let { !it.isCreated && !it.isReturnGate && it.canPlayerModify(player) } ?: true

                override fun getMaxStackSize(): Int = 1
            })
        }

        // 6: Material / Media / Infinite Matter Feeder slot (backed by container slot 13)
        addSlot(object : Slot(container, RealmKeystoneBlockEntity.SLOT_FEEDER, 161, 86) {
            override fun mayPlace(stack: ItemStack): Boolean =
                blockEntity?.let { it.canPlayerModify(viewer) && it.canAcceptItem(stack) } ?: false

            override fun mayPickup(player: Player): Boolean =
                blockEntity?.canPlayerModify(player) ?: true
        })

        // 7..33: Player main inventory (3 rows x 9 cols)
        for (row in 0 until 3) {
            for (col in 0 until 9) {
                addSlot(Slot(playerInv, col + row * 9 + 9, 171 + col * 18, 162 + row * 18))
            }
        }

        // 34..42: Player hotbar
        for (col in 0 until 9) {
            addSlot(Slot(playerInv, col, 171 + col * 18, 220))
        }
    }

    override fun stillValid(player: Player): Boolean {
        val be = blockEntity ?: return false
        if (be.isRemoved || be.isReturnGate || !be.canPlayerModify(player)) return false
        return player.distanceToSqr(Vec3.atCenterOf(pos)) <= 64.0
    }

    override fun quickMoveStack(player: Player, index: Int): ItemStack {
        val slot = slots.getOrNull(index) ?: return ItemStack.EMPTY
        if (!slot.hasItem()) return ItemStack.EMPTY
        if (!slot.mayPickup(player)) return ItemStack.EMPTY

        val stack = slot.item
        val copy = stack.copy()
        val playerInvStart = MENU_PLAYER_INV_START
        val playerHotbarStart = playerInvStart + 27
        val playerEnd = playerInvStart + 36

        if (index < MENU_CONTAINER_SLOTS) {
            if (!moveItemStackTo(stack, playerInvStart, playerEnd, true)) {
                return ItemStack.EMPTY
            }
        } else {
            val moved = when {
                stack.item is BiomeSpiritItem && (blockEntity?.canPlaceBiomeSpirit(stack) == true) ->
                    moveItemStackTo(stack, MENU_BIOME_START, MENU_BIOME_END + 1, false)
                blockEntity?.canAcceptItem(stack) == true ->
                    moveItemStackTo(stack, MENU_FEEDER_SLOT, MENU_FEEDER_SLOT + 1, false)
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

    companion object {
        const val MENU_BIOME_START = 0
        const val MENU_BIOME_END = 5
        const val MENU_FEEDER_SLOT = 6
        const val MENU_CONTAINER_SLOTS = 7
        const val MENU_PLAYER_INV_START = 7
    }
}

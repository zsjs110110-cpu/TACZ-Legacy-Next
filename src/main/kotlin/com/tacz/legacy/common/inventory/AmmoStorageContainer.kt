package com.tacz.legacy.common.inventory

import com.tacz.legacy.common.block.entity.AmmoStorageTileEntity
import net.minecraft.entity.player.EntityPlayer
import net.minecraft.entity.player.InventoryPlayer
import net.minecraft.inventory.Container
import net.minecraft.inventory.Slot
import net.minecraft.item.ItemStack

/**
 * S5.3：弹药库菜单（上游 AmmoStorageMenu 的 1.12.2 等价）。
 *
 * 只有真实玩家槽位属于菜单——分类器够不着批量库存。
 * 条目经 [com.tacz.legacy.common.network.ServerMessageAmmoStorageContents] 同步，
 * 虚拟条目交互经 [com.tacz.legacy.common.network.ClientMessageAmmoStorageClick] 上行。
 */
internal class AmmoStorageContainer(
    private val playerInventory: InventoryPlayer,
    val storage: AmmoStorageTileEntity?,
) : Container() {

    private var entries: List<LegacyAmmoStorageEntry> = emptyList()
    private var sentRevision: Long = -1
    private var capacityStacks: Int = 0
    private var usedStacks: Long = 0
    private var nextEntryId: Int = 0

    init {
        // 只有真实玩家槽位属于此菜单；分类器够不着批量库存。
        for (row in 0 until 3) {
            for (col in 0 until 9) {
                addSlotToContainer(Slot(playerInventory, col + row * 9 + 9, INVENTORY_X + col * 18, INVENTORY_Y + row * 18))
            }
        }
        for (col in 0 until 9) {
            addSlotToContainer(Slot(playerInventory, col, INVENTORY_X + col * 18, HOTBAR_Y))
        }
    }

    fun getEntries(): List<LegacyAmmoStorageEntry> = entries

    /** 鼠标持有物（1.12 InventoryPlayer.getItemStack，GUI 侧用）。 */
    fun getCarriedStack(): ItemStack = playerInventory.getItemStack()

    fun getCapacityStacks(): Int = capacityStacks

    fun getUsedStacks(): Long = usedStacks

    fun setContents(capacityStacks: Int, usedStacks: Long, entries: List<LegacyAmmoStorageEntry>) {
        if (playerInventory.player.world.isRemote) {
            this.capacityStacks = capacityStacks
            this.usedStacks = usedStacks
            this.entries = entries.toList()
        }
    }

    /** 上游 broadcastChanges：条目重建（同 item+tag 复用旧 id）+排序+下发。 */
    fun broadcastContents() {
        if (storage == null) {
            return
        }
        val capacity = storage.getCapacityStacks()
        val used = storage.getUsedStacks()
        if (storage.getInventoryRevision() == sentRevision && capacity == capacityStacks && used == usedStacks) {
            // 资源重载可能在物品数量不变的情况下改变堆叠大小。
            val remainingChanged = entries.any { it.remainingCapacity != storage.getRemainingCapacity(it.sample) }
            if (!remainingChanged) {
                return
            }
        }
        val updated = ArrayList<LegacyAmmoStorageEntry>()
        for (content in storage.inventory.getContents()) {
            var id = -1
            for (previous in entries) {
                if (LegacyAmmoStorageInventory.isSameItemSameTags(previous.sample, content.sample)) {
                    id = previous.id
                    break
                }
            }
            // 绝不复用已移除条目的 id：迟到的点击不能打到新弹药上。
            updated.add(
                LegacyAmmoStorageEntry(
                    if (id >= 0) id else nextEntryId++,
                    content.sample,
                    content.count,
                    storage.getRemainingCapacity(content.sample),
                ),
            )
        }
        updated.sortWith(
            compareBy<LegacyAmmoStorageEntry> { LegacyAmmoStorageHelper.getSort(it.sample) }
                .thenBy { LegacyAmmoStorageHelper.getAmmoId(it.sample)?.toString() ?: "null" }
                .thenBy { it.sample.tagCompound?.toString() ?: "null" },
        )
        entries = updated.toList()
        capacityStacks = capacity
        usedStacks = used
        sentRevision = storage.getInventoryRevision()
        com.tacz.legacy.common.network.TACZNetworkHandler.sendToPlayer(
            com.tacz.legacy.common.network.ServerMessageAmmoStorageContents(
                windowId, capacityStacks, usedStacks, entries,
            ),
            playerInventory.player as net.minecraft.entity.player.EntityPlayerMP,
        )
    }

    override fun detectAndSendChanges() {
        super.detectAndSendChanges()
        broadcastContents()
    }

    /** 上游 handleInteraction：虚拟条目交互（服务端）。 */
    fun handleInteraction(player: EntityPlayer, entryId: Int, action: LegacyAmmoStorageAction) {
        if (storage == null || player.openContainer !== this || player.isSpectator || !player.isEntityAlive ||
            !canInteractWith(player)
        ) {
            return
        }
        val entry = entries.firstOrNull { it.id == entryId }
        if (action == LegacyAmmoStorageAction.QUICK_MOVE) {
            if (entry != null) {
                storage.moveAmmoToInventory(playerInventory, 36, entry.sample, transferStackSize(entry))
            }
        } else if (!playerInventory.getItemStack().isEmpty) {
            val held = playerInventory.getItemStack()
            val requested = if (action == LegacyAmmoStorageAction.PICKUP_HALF) 1 else held.count
            val toInsert = LegacyAmmoStorageInventory.copyWithCount(held, requested)
            val inserted = storage.insertAmmo(toInsert, simulate = false)
            if (inserted > 0) {
                playerInventory.setItemStack(LegacyAmmoStorageInventory.copyWithCount(held, held.count - inserted))
            }
        } else if (entry != null) {
            var amount = storage.extractAmmo(entry.sample, transferStackSize(entry), simulate = true).count
            if (action == LegacyAmmoStorageAction.PICKUP_HALF) {
                amount = amount / 2 + amount % 2
            }
            playerInventory.setItemStack(storage.extractAmmo(entry.sample, amount, simulate = false))
        }
        broadcastContents()
    }

    private fun transferStackSize(entry: LegacyAmmoStorageEntry): Int =
        minOf(playerInventory.inventoryStackLimit, entry.sample.maxStackSize)

    override fun transferStackInSlot(playerIn: EntityPlayer, index: Int): ItemStack {
        if (storage == null || index < 0 || index >= inventorySlots.size || playerIn.isSpectator ||
            !canInteractWith(playerIn)
        ) {
            return ItemStack.EMPTY
        }
        val slot = inventorySlots[index]
        val stack = slot.stack ?: return ItemStack.EMPTY
        if (stack.isEmpty) {
            return ItemStack.EMPTY
        }
        val original = stack.copy()
        if (LegacyAmmoStorageHelper.isValidAmmo(stack)) {
            val inserted = storage.insertAmmo(stack, simulate = false)
            if (inserted == 0) {
                return ItemStack.EMPTY
            }
            stack.shrink(inserted)
        } else if (!mergeItemStack(stack, if (index < 27) 27 else 0, if (index < 27) 36 else 27, false)) {
            return ItemStack.EMPTY
        }
        if (stack.isEmpty) {
            slot.putStack(ItemStack.EMPTY)
        } else {
            slot.onSlotChanged()
        }
        slot.onTake(playerIn, stack)
        broadcastContents()
        return original
    }

    override fun canInteractWith(playerIn: EntityPlayer): Boolean =
        playerIn.world.isRemote || (storage != null && storage.stillValid(playerIn))

    companion object {
        const val STORAGE_ROWS = 3
        const val STORAGE_COLUMNS = 9
        const val STORAGE_SLOT_COUNT = STORAGE_ROWS * STORAGE_COLUMNS
        const val STATUS_HEIGHT = 26
        const val STORAGE_Y = 18 + STATUS_HEIGHT
        const val INVENTORY_X = 8
        const val INVENTORY_Y = 85 + STATUS_HEIGHT
        const val HOTBAR_Y = 143 + STATUS_HEIGHT
    }
}

/** 菜单局部身份与显示快照，绝不是可变库存槽位（上游 AmmoStorageEntry record）。 */
public class LegacyAmmoStorageEntry(
    public val id: Int,
    sample: ItemStack,
    public val count: Long,
    public val remainingCapacity: Long,
) {
    public val sample: ItemStack = LegacyAmmoStorageInventory.copyWithCount(sample, 1)
}

/** 虚拟条目交互动作（上游 AmmoStorageMenu.Action）。 */
public enum class LegacyAmmoStorageAction {
    PICKUP,
    PICKUP_HALF,
    QUICK_MOVE;

    public companion object {
        public fun byIndex(ordinal: Int): LegacyAmmoStorageAction? =
            values().getOrNull(ordinal)
    }
}

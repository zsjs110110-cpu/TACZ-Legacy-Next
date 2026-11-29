package com.tacz.legacy.common.inventory

import net.minecraft.item.ItemStack
import net.minecraft.nbt.NBTTagCompound
import net.minecraft.nbt.NBTTagList
import net.minecraftforge.items.IItemHandler
import java.util.Arrays
import java.util.BitSet

/**
 * S5.3：弹药库的特殊库存（上游 AmmoStorageInventory 的 1.12.2 等价）。
 *
 * 不作为标准的容器槽位提供（避免被按格意外操作：漏斗/管道只看到 [IItemHandler] 只读语义），
 * 容量按"堆数"计（每种弹药按其 stackSize 换算），支持 long 级别计数。
 */
public class LegacyAmmoStorageInventory @JvmOverloads constructor(
    private val types: Int,
    private val capacityStacks: () -> Int,
    private val validator: (ItemStack) -> Boolean,
    private val stackSizeOf: (ItemStack) -> Int,
    private val onChanged: () -> Unit = {},
) : IItemHandler {

    private class Entry(public val sample: ItemStack, public var count: Long)

    private val entries: Array<Entry?> = arrayOfNulls(types)
    private var revision: Long = 0

    // ==================== 状态查询 ====================

    public fun getRevision(): Long = revision

    public fun getCapacityStacks(): Int = maxOf(0, capacityStacks())

    public fun getUsedStacks(): Long {
        var used = 0L
        for (entry in entries) {
            if (entry != null) {
                used = saturatedAdd(used, stacksFor(entry.count, entry.sample))
            }
        }
        return used
    }

    public fun getUsedTypes(): Int = entries.count { it != null }

    /** 剩余可入容量（含该变体最后一个未满堆的空位）。 */
    public fun getRemainingCapacity(sample: ItemStack): Long {
        if (sample.isEmpty || !validator(sample)) {
            return 0
        }
        val slot = findMatchingSlot(sample)
        if (slot < 0 && findEmptySlot() < 0) {
            return 0
        }
        val used = getUsedStacks()
        val capacity = getCapacityStacks()
        if (used > capacity) {
            // 数据重载可能削减容量或堆叠数。保留库存但阻止再塞入。
            return 0
        }
        val count = if (slot < 0) 0L else entries[slot]!!.count
        val availableStacks = capacity - used + stacksFor(count, sample)
        return maxOf(0L, availableStacks * stackSize(sample) - count)
    }

    // ==================== 存取 ====================

    public fun insert(stack: ItemStack, simulate: Boolean): Int {
        if (stack.isEmpty || !validator(stack)) {
            return 0
        }
        var slot = findMatchingSlot(stack)
        if (slot < 0) {
            slot = findEmptySlot()
        }
        val inserted = if (slot < 0) 0 else insertIntoSlot(slot, stack, stack.count.toLong(), simulate).toInt()
        if (!simulate && inserted > 0) {
            changed()
        }
        return inserted
    }

    /** 批量提取（可超过单堆上限，返回多于一个 stack 的语义由调用方处理）。 */
    public fun extract(sample: ItemStack, amount: Int, simulate: Boolean): ItemStack {
        val slot = if (sample.isEmpty) -1 else findMatchingSlot(sample)
        return if (slot < 0) ItemStack.EMPTY else extractFromSlot(slot, amount, simulate)
    }

    /** 只搬塞得下的部分（服务端线程），不按槽位回滚。 */
    public fun moveToInventory(
        target: net.minecraft.inventory.IInventory,
        targetSlots: Int,
        sample: ItemStack,
        amount: Int,
    ): Int {
        if (sample.isEmpty || amount <= 0) {
            return 0
        }
        var remaining = amount
        val end = minOf(targetSlots, target.sizeInventory)
        for (pass in 0 until 2) {
            var slot = end - 1
            while (slot >= 0 && remaining > 0) {
                val existing = target.getStackInSlot(slot)
                if ((existing.isEmpty != (pass == 1)) || !target.isItemValidForSlot(slot, sample) ||
                    (!existing.isEmpty && !isSameItemSameTags(existing, sample))
                ) {
                    slot--
                    continue
                }
                val limit = minOf(target.inventoryStackLimit, sample.maxStackSize)
                val accepted = minOf(remaining, maxOf(0, limit - existing.count))
                val extracted = extract(sample, accepted, simulate = false)
                if (!extracted.isEmpty) {
                    val merged = extracted.copy()
                    merged.count = existing.count + extracted.count
                    target.setInventorySlotContents(slot, merged)
                    remaining -= extracted.count
                }
                slot--
            }
        }
        val moved = amount - remaining
        if (moved > 0) {
            target.markDirty()
        }
        return moved
    }

    public fun getContents(): List<Content> {
        val result = ArrayList<Content>()
        for (entry in entries) {
            if (entry != null) {
                result.add(Content(entry.sample.copy(), entry.count))
            }
        }
        return result
    }

    public fun getComparatorSignal(): Int {
        val used = getUsedStacks()
        val capacity = maxOf(1, getCapacityStacks())
        if (used == 0L) {
            return 0
        }
        return (14L * minOf(used, capacity.toLong()) / capacity + 1).toInt()
    }

    // ==================== IItemHandler（只读视图 + 定槽位存取） ====================

    override fun getSlots(): Int = entries.size

    override fun getStackInSlot(slot: Int): ItemStack {
        val entry = getEntry(slot) ?: return ItemStack.EMPTY
        // ItemStack 只能表达 int；批量内容与存档保留完整 long 计数。
        return copyWithCount(entry.sample, minOf(Int.MAX_VALUE.toLong(), entry.count).toInt())
    }

    override fun insertItem(slot: Int, stack: ItemStack, simulate: Boolean): ItemStack {
        if (!isItemValid(slot, stack)) {
            return stack
        }
        val inserted = insertIntoSlot(slot, stack, stack.count.toLong(), simulate).toInt()
        if (!simulate && inserted > 0) {
            changed()
        }
        return if (inserted == stack.count) ItemStack.EMPTY else copyWithCount(stack, stack.count - inserted)
    }

    override fun extractItem(slot: Int, amount: Int, simulate: Boolean): ItemStack {
        val entry = getEntry(slot) ?: return ItemStack.EMPTY
        if (amount <= 0) {
            return ItemStack.EMPTY
        }
        return extractFromSlot(slot, minOf(amount, maxOf(0, entry.sample.maxStackSize)), simulate)
    }

    override fun getSlotLimit(slot: Int): Int {
        if (slot < 0 || slot >= entries.size) {
            return 0
        }
        val entry = entries[slot] ?: return Int.MAX_VALUE
        return minOf(Int.MAX_VALUE.toLong(), getCapacityStacks().toLong() * stackSize(entry.sample)).toInt()
    }

    override fun isItemValid(slot: Int, stack: ItemStack): Boolean =
        slot >= 0 && slot < entries.size && !stack.isEmpty && validator(stack)

    // ==================== NBT 存取 ====================

    public fun save(): NBTTagList {
        val result = NBTTagList()
        for (slot in entries.indices) {
            val entry = entries[slot] ?: continue
            val tag = NBTTagCompound()
            tag.setByte("Slot", slot.toByte())
            tag.setTag("Stack", entry.sample.writeToNBT(NBTTagCompound()))
            tag.setLong("Count", entry.count)
            result.appendTag(tag)
        }
        return result
    }

    /** 恢复存量（含超额），不触发世界更新。 */
    public fun load(list: NBTTagList) {
        Arrays.fill(entries, null)
        val seenSlots = BitSet(entries.size)
        for (i in 0 until list.tagCount()) {
            val tag = list.getCompoundTagAt(i)
            val hasSlot = tag.hasKey("Slot", 99 /* TAG_ANY_NUMERIC */)
            val oldSlot = if (hasSlot) tag.getInteger("Slot") else -1
            if (!hasSlot || oldSlot < 0 || oldSlot >= entries.size ||
                seenSlots.get(oldSlot) || !tag.hasKey("Stack", 10)
            ) {
                continue
            }
            try {
                val sample = ItemStack(tag.getCompoundTag("Stack"))
                val count = tag.getLong("Count")
                if (sample.isEmpty || count <= 0 || !validator(sample)) {
                    continue
                }
                seenSlots.set(oldSlot)
                var slot = findMatchingSlot(sample)
                if (slot < 0) {
                    slot = if (entries[oldSlot] == null) oldSlot else findEmptySlot()
                }
                if (slot >= 0) {
                    // 容量上限只限制新塞入，从不妨碍已存内容。
                    val entry = entries[slot]
                    if (entry == null) {
                        entries[slot] = Entry(copyWithCount(sample, 1), count)
                    } else {
                        entry.count = saturatedAdd(entry.count, count)
                    }
                }
            } catch (ignored: RuntimeException) {
                // 损坏的旧物品/能力不能阻止世界加载。
            }
        }
        revision++
    }

    // ==================== 内部 ====================

    private fun insertIntoSlot(slot: Int, sample: ItemStack, amount: Long, simulate: Boolean): Long {
        val entry = entries[slot]
        val matching = findMatchingSlot(sample)
        if (amount <= 0 || (entry != null && !isSameItemSameTags(entry.sample, sample)) ||
            (matching >= 0 && matching != slot)
        ) {
            return 0
        }
        val inserted = minOf(amount, getRemainingCapacity(sample))
        if (!simulate && inserted > 0) {
            if (entry == null) {
                entries[slot] = Entry(copyWithCount(sample, 1), inserted)
            } else {
                entry.count += inserted
            }
        }
        return inserted
    }

    private fun extractFromSlot(slot: Int, amount: Int, simulate: Boolean): ItemStack {
        val entry = entries[slot] ?: return ItemStack.EMPTY
        val extracted = minOf(maxOf(0, amount.toLong()), entry.count).toInt()
        if (extracted == 0) {
            return ItemStack.EMPTY
        }
        val result = copyWithCount(entry.sample, extracted)
        if (!simulate) {
            entry.count -= extracted
            if (entry.count == 0L) {
                entries[slot] = null
            }
            changed()
        }
        return result
    }

    private fun stackSize(sample: ItemStack): Int = maxOf(1, stackSizeOf(sample))

    private fun stacksFor(count: Long, sample: ItemStack): Long =
        if (count == 0L) 0L else 1 + (count - 1) / stackSize(sample)

    private fun findMatchingSlot(sample: ItemStack): Int {
        for (slot in entries.indices) {
            val entry = entries[slot]
            if (entry != null && isSameItemSameTags(entry.sample, sample)) {
                return slot
            }
        }
        return -1
    }

    private fun findEmptySlot(): Int {
        for (slot in entries.indices) {
            if (entries[slot] == null) {
                return slot
            }
        }
        return -1
    }

    private fun getEntry(slot: Int): Entry? =
        if (slot < 0 || slot >= entries.size) null else entries[slot]

    private fun changed() {
        revision++
        onChanged()
    }

    public class Content(public val sample: ItemStack, public val count: Long)

    public companion object {
        internal fun isSameItemSameTags(left: ItemStack, right: ItemStack): Boolean =
            ItemStack.areItemsEqual(left, right) && ItemStack.areItemStackTagsEqual(left, right)

        internal fun copyWithCount(sample: ItemStack, count: Int): ItemStack {
            val copy = sample.copy()
            copy.count = count
            return copy
        }

        private fun saturatedAdd(left: Long, right: Long): Long =
            if (left > Long.MAX_VALUE - right) Long.MAX_VALUE else left + right
    }
}

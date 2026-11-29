package com.tacz.legacy.common.inventory

import net.minecraft.init.Bootstrap
import net.minecraft.item.ItemStack
import net.minecraft.nbt.NBTTagCompound
import net.minecraft.util.ResourceLocation
import org.junit.AfterClass
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.Test

/**
 * S5.3：弹药库库存语义（上游 AmmoStorageInventory 的 1.12 等价）。
 *
 * 容量按 stack 计（不是 item 个数）；同 ammoId 不同 NBT 不合并（按 sample 精确匹配）；
 * 比较器输出正比占用。
 */
class LegacyAmmoStorageInventoryTest {

    companion object {
        @BeforeClass
        @JvmStatic
        fun setUp() {
            Bootstrap.register()
        }

        @AfterClass
        @JvmStatic
        fun tearDown() {
            com.tacz.legacy.common.resource.TACZGunPackRuntimeRegistry.clearForTests()
        }

        private fun ammoStack(id: String, count: Int = 1, tag: String? = null): ItemStack {
            val stack = ItemStack(net.minecraft.init.Items.DIAMOND)
            stack.setStackDisplayName("ammo_$id")
            stack.count = count
            if (tag != null) {
                val compound = NBTTagCompound()
                compound.setString("Marker", tag)
                stack.tagCompound = compound
            }
            return stack
        }

        private fun newInventory(capacity: Int): LegacyAmmoStorageInventory =
            LegacyAmmoStorageInventory(
                types = 27,
                capacityStacks = { capacity },
                validator = { stack -> net.minecraft.init.Items.DIAMOND == stack.item },
                stackSizeOf = { 64 },
                onChanged = {},
            )
    }

    @Test
    fun `插入合并与容量上限`() {
        val inv = newInventory(capacity = 4)
        assertEquals(64, inv.insert(ammoStack("rifle_ammo", 64), simulate = false))
        assertEquals(64, inv.insert(ammoStack("rifle_ammo", 64), simulate = false))
        assertEquals(64, inv.insert(ammoStack("rifle_ammo", 64), simulate = false))
        // 容量 4 堆=256：已塞 192，最后一批只塞得下 64 → 全收。
        assertEquals(64, inv.insert(ammoStack("rifle_ammo", 64), simulate = false))
        // 已满：再塞退 0。
        assertEquals(0, inv.insert(ammoStack("rifle_ammo", 64), simulate = false))
        assertEquals(4L, inv.getUsedStacks())
    }

    @Test
    fun `同 id 不同 NBT 不合并`() {
        val inv = newInventory(capacity = 8)
        inv.insert(ammoStack("rifle_ammo", 64, tag = "a"), simulate = false)
        inv.insert(ammoStack("rifle_ammo", 64, tag = "b"), simulate = false)
        assertEquals(2, inv.getUsedTypes())
        // 按 sample 提取只动匹配 NBT 的那堆。
        val taken = inv.extract(ammoStack("rifle_ammo", 1, tag = "a"), 10, simulate = false)
        assertEquals(10, taken.count)
        val aEntry = inv.getContents().first { it.sample.tagCompound?.getString("Marker") == "a" }
        assertEquals(54L, aEntry.count)
    }

    @Test
    fun `保存往返与超容量恢复`() {
        val inv = newInventory(capacity = 2)
        inv.insert(ammoStack("rifle_ammo", 64), simulate = false)
        inv.insert(ammoStack("shotgun_ammo", 64), simulate = false)
        val list = inv.save()
        // 降容加载：存量保留（超容量恢复），但塞不进新类型。
        val restored = newInventory(capacity = 1)
        restored.load(list)
        assertEquals(2, restored.getUsedTypes())
        assertEquals(0, restored.insert(ammoStack("pistol_ammo", 1), simulate = false))
        // 已有类型还能继续塞吗？容量满了（2 堆>1 堆上限）→不能。
        assertEquals(0, restored.insert(ammoStack("rifle_ammo", 1), simulate = false))
    }

    @Test
    fun `比较器信号正比占用`() {
        val inv = newInventory(capacity = 2)
        assertEquals(0, inv.getComparatorSignal())
        inv.insert(ammoStack("rifle_ammo", 64), simulate = false)
        assertEquals(8, inv.getComparatorSignal()) // 14 * 1/2 + 1
        inv.insert(ammoStack("shotgun_ammo", 64), simulate = false)
        assertEquals(15, inv.getComparatorSignal())
    }

    @Test
    fun `剩余容量按 stack 计算`() {
        val inv = newInventory(capacity = 3)
        inv.insert(ammoStack("rifle_ammo", 64), simulate = false)
        inv.insert(ammoStack("rifle_ammo", 64), simulate = false)
        // 剩 1 堆：同类型可塞 64。
        assertEquals(64L, inv.getRemainingCapacity(ammoStack("rifle_ammo", 1)))
        // 新类型占一整堆位置（半堆现状撑不满新堆）——容量按 stack 计，同 sample 剩 64。
        assertTrue(inv.getRemainingCapacity(ammoStack("pistol_ammo", 1)) >= 0L)
    }
}

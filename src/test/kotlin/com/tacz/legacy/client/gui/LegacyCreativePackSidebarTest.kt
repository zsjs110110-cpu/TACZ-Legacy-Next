package com.tacz.legacy.client.gui

import com.tacz.legacy.common.item.LegacyItems
import net.minecraft.init.Bootstrap
import net.minecraft.init.Items
import net.minecraft.item.ItemStack
import net.minecraft.util.ResourceLocation
import org.junit.Assert.assertEquals
import org.junit.BeforeClass
import org.junit.Test

/**
 * S6 创造侧栏纯函数测试（上游 CreativePackFilters.getContentId/groupItems 等价）。
 * GUI 事件链与按钮渲染由活验覆盖（GuiContainerCreative 不可在单测构造）。
 */
class LegacyCreativePackSidebarTest {

    companion object {
        @BeforeClass
        @JvmStatic
        fun setUp() {
            Bootstrap.register()
        }
    }

    @Test
    fun `getContentId 对弹药返回 ammoId`() {
        val stack = ItemStack(LegacyItems.AMMO)
        LegacyItems.AMMO.setAmmoId(stack, ResourceLocation("tacz", "12g"))
        assertEquals(ResourceLocation("tacz", "12g"), LegacyCreativePackSidebar.getContentId(stack))
    }

    @Test
    fun `getContentId 对枪返回 gunId`() {
        val stack = ItemStack(LegacyItems.MODERN_KINETIC_GUN)
        LegacyItems.MODERN_KINETIC_GUN.setGunId(stack, ResourceLocation("tacz", "aa12"))
        assertEquals(ResourceLocation("tacz", "aa12"), LegacyCreativePackSidebar.getContentId(stack))
    }

    @Test
    fun `getContentId 对普通物品回退 registryName`() {
        val stack = ItemStack(Items.DIAMOND)
        assertEquals(ResourceLocation("minecraft", "diamond"), LegacyCreativePackSidebar.getContentId(stack))
    }

    @Test
    fun `groupItems 按内容命名空间分组并保持出现顺序`() {
        val ammoTacz1 = ItemStack(LegacyItems.AMMO).also { LegacyItems.AMMO.setAmmoId(it, ResourceLocation("tacz", "12g")) }
        val ammoOther = ItemStack(LegacyItems.AMMO).also { LegacyItems.AMMO.setAmmoId(it, ResourceLocation("other", "rifle_round")) }
        val ammoTacz2 = ItemStack(LegacyItems.AMMO).also { LegacyItems.AMMO.setAmmoId(it, ResourceLocation("tacz", "556")) }
        val vanilla = ItemStack(Items.DIAMOND)

        val groups = LegacyCreativePackSidebar.groupItems(listOf(ammoTacz1, ammoOther, ammoTacz2, vanilla))

        assertEquals(listOf("tacz", "other", "minecraft"), groups.keys.toList())
        assertEquals(2, groups["tacz"]!!.size)
        assertEquals(listOf("12g", "556"), groups["tacz"]!!.map { LegacyItems.AMMO.getAmmoId(it).path })
        assertEquals(1, groups["other"]!!.size)
        assertEquals(1, groups["minecraft"]!!.size)
    }

    @Test
    fun `groupItems 输出为副本集合且保留全部条目`() {
        val ammo = ItemStack(LegacyItems.AMMO).also { LegacyItems.AMMO.setAmmoId(it, ResourceLocation("tacz", "12g")) }
        val input = listOf(ammo, ammo.copy())
        val groups = LegacyCreativePackSidebar.groupItems(input)
        assertEquals(2, groups["tacz"]!!.size)
        // 输出的 stack 是副本：修改分组内容不影响原始输入
        groups["tacz"]!!.clear()
        assertEquals(2, input.size)
    }

    @Test
    fun `groupItems 忽略空 stack`() {
        val ammo = ItemStack(LegacyItems.AMMO).also { LegacyItems.AMMO.setAmmoId(it, ResourceLocation("tacz", "12g")) }
        val groups = LegacyCreativePackSidebar.groupItems(listOf(ammo, ItemStack.EMPTY))
        assertEquals(1, groups.size)
        assertEquals(1, groups["tacz"]!!.size)
    }
}

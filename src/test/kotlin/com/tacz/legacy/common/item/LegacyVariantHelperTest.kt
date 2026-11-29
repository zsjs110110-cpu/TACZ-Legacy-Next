package com.tacz.legacy.common.item

import net.minecraft.init.Bootstrap
import net.minecraft.item.ItemStack
import net.minecraft.util.ResourceLocation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.Test

/**
 * RES-03：附件变体 NBT 持久化（对齐上游 VariantHelper）。
 */
class LegacyVariantHelperTest {

    companion object {
        @JvmStatic
        @BeforeClass
        fun setup() {
            Bootstrap.register()
        }

        private val VARIANT = ResourceLocation("tacz", "deltapoint_rifle")
    }

    @Test
    fun `set and get variant round-trips on attachment root tag`() {
        val stack = ItemStack(net.minecraft.init.Items.PAPER)
        assertNull(LegacyVariantHelper.getVariant(stack))
        assertFalse(LegacyVariantHelper.hasVariant(stack))
        LegacyVariantHelper.setVariant(stack, VARIANT)
        assertEquals(VARIANT, LegacyVariantHelper.getVariant(stack))
        assertTrue(LegacyVariantHelper.hasVariant(stack))
    }

    @Test
    fun `removeVariant clears the tag`() {
        val stack = ItemStack(net.minecraft.init.Items.PAPER)
        LegacyVariantHelper.setVariant(stack, VARIANT)
        LegacyVariantHelper.removeVariant(stack)
        assertNull(LegacyVariantHelper.getVariant(stack))
        assertFalse(stack.tagCompound!!.hasKey("Variant"))
    }

    @Test
    fun `set with null variant is a no-op`() {
        val stack = ItemStack(net.minecraft.init.Items.PAPER)
        LegacyVariantHelper.setVariant(stack, null)
        assertNull(LegacyVariantHelper.getVariant(stack))
        assertNull(stack.tagCompound)
    }

    @Test
    fun `empty stored variant string parses to null instead of throwing`() {
        // 1.12 ResourceLocation 解析宽松（带空格/感叹号都接受），只有空串必抛——helper 用 try-catch 兜底
        val stack = ItemStack(net.minecraft.init.Items.PAPER)
        stack.tagCompound = net.minecraft.nbt.NBTTagCompound()
        stack.tagCompound!!.setString("Variant", "")
        assertNull(LegacyVariantHelper.getVariant(stack))
    }

    @Test
    fun `empty stack never carries variant`() {
        val stack = ItemStack.EMPTY
        LegacyVariantHelper.setVariant(stack, VARIANT)
        assertNull(LegacyVariantHelper.getVariant(stack))
        assertFalse(LegacyVariantHelper.hasVariant(stack))
    }
}

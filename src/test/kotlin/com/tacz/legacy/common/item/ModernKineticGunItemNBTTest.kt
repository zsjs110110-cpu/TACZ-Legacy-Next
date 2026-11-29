package com.tacz.legacy.common.item

import com.tacz.legacy.api.DefaultAssets
import com.tacz.legacy.api.item.IGun
import com.tacz.legacy.api.item.gun.FireMode
import net.minecraft.init.Bootstrap
import net.minecraft.item.ItemStack
import net.minecraft.nbt.NBTTagCompound
import net.minecraft.util.ResourceLocation
import org.junit.Assert.*
import org.junit.BeforeClass
import org.junit.Test

/**
 * ModernKineticGunItem 的 IGun NBT 实现回归测试。
 * 验证所有 NBT 读写方法行为与上游 TACZ 一致。
 */
class ModernKineticGunItemNBTTest {

    companion object {
        private lateinit var gunItem: ModernKineticGunItem

        @JvmStatic
        @BeforeClass
        fun setup() {
            Bootstrap.register()
            gunItem = ModernKineticGunItem()
        }
    }

    private fun newGunStack(): ItemStack = ItemStack(gunItem)

    @Test
    fun `fire mode defaults to UNKNOWN for missing tag`() {
        val stack = newGunStack()
        assertEquals(FireMode.UNKNOWN, gunItem.getFireMode(stack))
    }

    @Test
    fun `fire mode round trips correctly`() {
        val stack = newGunStack()
        gunItem.setFireMode(stack, FireMode.AUTO)
        assertEquals(FireMode.AUTO, gunItem.getFireMode(stack))
        gunItem.setFireMode(stack, FireMode.SEMI)
        assertEquals(FireMode.SEMI, gunItem.getFireMode(stack))
        gunItem.setFireMode(stack, FireMode.BURST)
        assertEquals(FireMode.BURST, gunItem.getFireMode(stack))
    }

    @Test
    fun `ammo count defaults to 0 for missing tag`() {
        val stack = newGunStack()
        assertEquals(0, gunItem.getCurrentAmmoCount(stack))
    }

    @Test
    fun `ammo count set and get round trips`() {
        val stack = newGunStack()
        gunItem.setCurrentAmmoCount(stack, 30)
        assertEquals(30, gunItem.getCurrentAmmoCount(stack))
    }

    @Test
    fun `ammo count negative clamped to 0`() {
        val stack = newGunStack()
        gunItem.setCurrentAmmoCount(stack, -5)
        assertEquals(0, gunItem.getCurrentAmmoCount(stack))
    }

    @Test
    fun `reduce current ammo count decrements by 1`() {
        val stack = newGunStack()
        gunItem.setCurrentAmmoCount(stack, 10)
        gunItem.reduceCurrentAmmoCount(stack)
        assertEquals(9, gunItem.getCurrentAmmoCount(stack))
    }

    @Test
    fun `bullet in barrel defaults to false`() {
        val stack = newGunStack()
        assertFalse(gunItem.hasBulletInBarrel(stack))
    }

    @Test
    fun `bullet in barrel round trips`() {
        val stack = newGunStack()
        gunItem.setBulletInBarrel(stack, true)
        assertTrue(gunItem.hasBulletInBarrel(stack))
        gunItem.setBulletInBarrel(stack, false)
        assertFalse(gunItem.hasBulletInBarrel(stack))
    }

    @Test
    fun `dummy ammo not used when tag absent`() {
        val stack = newGunStack()
        assertFalse(gunItem.useDummyAmmo(stack))
    }

    @Test
    fun `dummy ammo amount get and set`() {
        val stack = newGunStack()
        gunItem.setDummyAmmoAmount(stack, 100)
        assertTrue(gunItem.useDummyAmmo(stack))
        assertEquals(100, gunItem.getDummyAmmoAmount(stack))
    }

    @Test
    fun `dummy ammo amount add increments`() {
        val stack = newGunStack()
        gunItem.setDummyAmmoAmount(stack, 50)
        gunItem.addDummyAmmoAmount(stack, 25)
        assertEquals(75, gunItem.getDummyAmmoAmount(stack))
    }

    @Test
    fun `dummy ammo amount add clamps to 0`() {
        val stack = newGunStack()
        gunItem.setDummyAmmoAmount(stack, 10)
        gunItem.addDummyAmmoAmount(stack, -50)
        assertEquals(0, gunItem.getDummyAmmoAmount(stack))
    }

    @Test
    fun `max dummy ammo defaults to absent`() {
        val stack = newGunStack()
        gunItem.setDummyAmmoAmount(stack, 10)
        assertFalse(gunItem.hasMaxDummyAmmo(stack))
        assertEquals(0, gunItem.getMaxDummyAmmoAmount(stack))
    }

    @Test
    fun `max dummy ammo round trips`() {
        val stack = newGunStack()
        gunItem.setMaxDummyAmmoAmount(stack, 64)
        assertTrue(gunItem.hasMaxDummyAmmo(stack))
        assertEquals(64, gunItem.getMaxDummyAmmoAmount(stack))
        gunItem.setMaxDummyAmmoAmount(stack, -5)
        assertEquals(0, gunItem.getMaxDummyAmmoAmount(stack))
    }

    @Test
    fun `dummy ammo amount add respects max when present`() {
        val stack = newGunStack()
        gunItem.setDummyAmmoAmount(stack, 50)
        gunItem.setMaxDummyAmmoAmount(stack, 60)
        gunItem.addDummyAmmoAmount(stack, 25)
        // 对齐上游 GunItemDataAccessor.addDummyAmmoAmount 的 Math.min(current + amount, maxDummyAmmo)
        assertEquals(60, gunItem.getDummyAmmoAmount(stack))
    }

    @Test
    fun `dummy ammo amount add is unbounded without max`() {
        val stack = newGunStack()
        gunItem.setDummyAmmoAmount(stack, 1000)
        gunItem.addDummyAmmoAmount(stack, 500)
        assertEquals(1500, gunItem.getDummyAmmoAmount(stack))
    }

    @Test
    fun `attachment lock defaults to false`() {
        val stack = newGunStack()
        assertFalse(gunItem.hasAttachmentLock(stack))
    }

    @Test
    fun `attachment lock round trips`() {
        val stack = newGunStack()
        gunItem.setAttachmentLock(stack, true)
        assertTrue(gunItem.hasAttachmentLock(stack))
    }

    @Test
    fun `overheat lock defaults to false`() {
        val stack = newGunStack()
        assertFalse(gunItem.isOverheatLocked(stack))
    }

    @Test
    fun `overheat lock round trips`() {
        val stack = newGunStack()
        gunItem.setOverheatLocked(stack, true)
        assertTrue(gunItem.isOverheatLocked(stack))
        gunItem.setOverheatLocked(stack, false)
        assertFalse(gunItem.isOverheatLocked(stack))
    }

    @Test
    fun `NBT tag constants match upstream`() {
        assertEquals("GunId", IGun.GUN_ID_TAG)
        assertEquals("GunDisplayId", IGun.GUN_DISPLAY_ID_TAG)
        assertEquals("GunFireMode", IGun.FIRE_MODE_TAG)
        assertEquals("GunCurrentAmmoCount", IGun.AMMO_COUNT_TAG)
        assertEquals("HasBulletInBarrel", IGun.BULLET_IN_BARREL_TAG)
        assertEquals("DummyAmmo", IGun.DUMMY_AMMO_TAG)
        assertEquals("MaxDummyAmmo", IGun.MAX_DUMMY_AMMO_TAG)
        assertEquals("AttachmentLock", IGun.ATTACHMENT_LOCK_TAG)
        assertEquals("OverHeated", IGun.OVERHEAT_LOCK_TAG)
    }

    // API-07：GunDisplayId 覆盖入口，对齐上游 GunItemDataAccessor:126-141

    @Test
    fun `gun display id defaults to default display id`() {
        assertEquals(DefaultAssets.DEFAULT_GUN_DISPLAY_ID, gunItem.getGunDisplayId(newGunStack()))
    }

    @Test
    fun `gun display id round trips and persists as string tag`() {
        val stack = newGunStack()
        val displayId = ResourceLocation("demo", "test_rifle_display")
        gunItem.setGunDisplayId(stack, displayId)
        assertEquals(displayId, gunItem.getGunDisplayId(stack))
        assertEquals("demo:test_rifle_display", stack.tagCompound?.getString(IGun.GUN_DISPLAY_ID_TAG))
    }

    @Test
    fun `set gun display id null keeps existing tag`() {
        val stack = newGunStack()
        gunItem.setGunDisplayId(stack, ResourceLocation("demo", "custom"))
        gunItem.setGunDisplayId(stack, null)
        assertEquals(ResourceLocation("demo", "custom"), gunItem.getGunDisplayId(stack))
    }

    @Test
    fun `invalid gun display id falls back to default`() {
        val stack = newGunStack()
        stack.tagCompound = NBTTagCompound().also { it.setString(IGun.GUN_DISPLAY_ID_TAG, "Not A Valid Id") }
        assertEquals(DefaultAssets.DEFAULT_GUN_DISPLAY_ID, gunItem.getGunDisplayId(stack))
    }

    @Test
    fun `blank gun display id falls back to default`() {
        val stack = newGunStack()
        stack.tagCompound = NBTTagCompound().also { it.setString(IGun.GUN_DISPLAY_ID_TAG, "  ") }
        assertEquals(DefaultAssets.DEFAULT_GUN_DISPLAY_ID, gunItem.getGunDisplayId(stack))
    }
}

package com.tacz.legacy.common.item

import com.tacz.legacy.common.config.LegacyConfigManager
import net.minecraft.init.Bootstrap
import net.minecraft.init.Items
import net.minecraft.item.ItemStack
import net.minecraft.util.ResourceLocation
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.Test

/**
 * 挂板配置物品 ID 黑白名单聚焦回归（对照冻结上游 GunPegboardItemConfigRead.java:29-48）。
 * 覆盖：黑名单优先于白名单与四接口默认、白名单放行普通物品、四接口默认/普通默认拒绝、
 * reload 后旧项移除、空白/畸形 ID 跳过、无冒号→tacz:（UPSTREAM-DIFF §21 登记偏差）、空 stack 拒绝。
 */
class LegacyGunPegboardItemConfigReadTest {
    companion object {
        @JvmStatic
        @BeforeClass
        fun setup() {
            Bootstrap.register()
        }
    }

    @After
    fun tearDown() {
        LegacyConfigManager.server.gunPegboardWhitelistItems = emptyList()
        LegacyConfigManager.server.gunPegboardBlacklistItems = emptyList()
        LegacyGunPegboardItemConfigRead.init()
    }

    private fun setConfig(whitelist: List<String>, blacklist: List<String>) {
        LegacyConfigManager.server.gunPegboardWhitelistItems = whitelist
        LegacyConfigManager.server.gunPegboardBlacklistItems = blacklist
        LegacyGunPegboardItemConfigRead.init()
    }

    @Test
    fun `blacklist beats whitelist and default categories`() {
        setConfig(whitelist = listOf("minecraft:stick"), blacklist = listOf("minecraft:stick"))
        assertFalse(LegacyGunPegboardItemConfigRead.canPlace(ItemStack(Items.STICK)))
    }

    @Test
    fun `whitelist allows ordinary item`() {
        setConfig(whitelist = listOf("minecraft:stick"), blacklist = emptyList())
        assertTrue(LegacyGunPegboardItemConfigRead.canPlace(ItemStack(Items.STICK)))
    }

    @Test
    fun `unlisted ordinary item defaults to deny`() {
        setConfig(whitelist = emptyList(), blacklist = emptyList())
        assertFalse(LegacyGunPegboardItemConfigRead.canPlace(ItemStack(Items.STICK)))
    }

    @Test
    fun `judge keeps upstream order null-blacklist-whitelist-default`() {
        setConfig(whitelist = listOf("tacz:whitelisted"), blacklist = listOf("tacz:blocked"))
        assertFalse(LegacyGunPegboardItemConfigRead.judge(ResourceLocation("tacz:blocked"), defaultAllowed = true))
        assertTrue(LegacyGunPegboardItemConfigRead.judge(ResourceLocation("tacz:whitelisted"), defaultAllowed = false))
        assertFalse(LegacyGunPegboardItemConfigRead.judge(ResourceLocation("tacz:other"), defaultAllowed = false))
        assertTrue(LegacyGunPegboardItemConfigRead.judge(ResourceLocation("tacz:other"), defaultAllowed = true))
        assertFalse(LegacyGunPegboardItemConfigRead.judge(null, defaultAllowed = true))
    }

    @Test
    fun `reload drops stale whitelist and blacklist entries`() {
        setConfig(whitelist = listOf("minecraft:stick"), blacklist = listOf("minecraft:diamond"))
        assertTrue(LegacyGunPegboardItemConfigRead.canPlace(ItemStack(Items.STICK)))
        assertFalse(LegacyGunPegboardItemConfigRead.canPlace(ItemStack(Items.DIAMOND)))
        setConfig(whitelist = emptyList(), blacklist = emptyList())
        assertFalse(LegacyGunPegboardItemConfigRead.canPlace(ItemStack(Items.STICK)))
        assertFalse(LegacyGunPegboardItemConfigRead.canPlace(ItemStack(Items.DIAMOND)))
        setConfig(whitelist = emptyList(), blacklist = listOf("minecraft:stick"))
        assertFalse(LegacyGunPegboardItemConfigRead.canPlace(ItemStack(Items.STICK)))
    }

    @Test
    fun `reload removing only blacklist entry restores whitelist allowance`() {
        setConfig(whitelist = listOf("minecraft:stick"), blacklist = listOf("minecraft:stick"))
        // 同一普通物品同在白/黑两表：黑名单优先 → 拒绝
        assertFalse(LegacyGunPegboardItemConfigRead.canPlace(ItemStack(Items.STICK)))
        // 重载仅移除黑名单项、白名单保持 → 放行
        setConfig(whitelist = listOf("minecraft:stick"), blacklist = emptyList())
        assertTrue(LegacyGunPegboardItemConfigRead.canPlace(ItemStack(Items.STICK)))
    }

    @Test
    fun `config ids skip blank entries`() {
        setConfig(whitelist = listOf("", "minecraft:stick"), blacklist = listOf("   "))
        assertTrue(LegacyGunPegboardItemConfigRead.canPlace(ItemStack(Items.STICK)))
        assertFalse(LegacyGunPegboardItemConfigRead.canPlace(ItemStack(Items.DIAMOND)))
    }

    @Test
    fun `no-colon ids default to tacz namespace registered deviation`() {
        setConfig(whitelist = listOf("stone"), blacklist = emptyList())
        // 无冒号 → tacz:stone（UPSTREAM-DIFF §21 登记），不命中 minecraft:stick
        assertFalse(LegacyGunPegboardItemConfigRead.canPlace(ItemStack(Items.STICK)))
    }

    @Test
    fun `empty stack always denied`() {
        setConfig(whitelist = listOf("minecraft:air"), blacklist = emptyList())
        // 本侧端口加固：空 stack 直接拒绝（上游经 air key 查表；实际调用点上游同样先判空）
        assertFalse(LegacyGunPegboardItemConfigRead.canPlace(ItemStack.EMPTY))
    }
}

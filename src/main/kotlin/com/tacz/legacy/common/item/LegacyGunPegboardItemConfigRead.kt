package com.tacz.legacy.common.item

import com.tacz.legacy.api.item.IAmmo
import com.tacz.legacy.api.item.IAmmoBox
import com.tacz.legacy.api.item.IGun
import com.tacz.legacy.common.config.LegacyConfigManager
import net.minecraft.item.ItemStack
import net.minecraft.util.ResourceLocation
import net.minecraftforge.fml.common.registry.ForgeRegistries

/**
 * 挂板可放置物品判定（上游 com.tacz.guns.config.util.GunPegboardItemConfigRead 的 1.12 等价）。
 *
 * 黑名单优先；白名单命中放行；默认放行枪/配件/弹药/弹药箱。
 * 上游的 ItemTags（tacz:gun_pegboard/{whitelist,blacklist}）是 1.20 数据包 tag，
 * 1.12 等价为同键配置列表（UPSTREAM-DIFF §10 登记：tag 部分跳过）。
 */
public object LegacyGunPegboardItemConfigRead {
    private val whitelist = mutableListOf<ResourceLocation>()
    private val blacklist = mutableListOf<ResourceLocation>()

    /** 配置同步（reload 后调用）。 */
    public fun init() {
        whitelist.clear()
        blacklist.clear()
        LegacyConfigManager.server.gunPegboardWhitelistItems.forEach { data ->
            parseId(data)?.let { whitelist.add(it) }
        }
        LegacyConfigManager.server.gunPegboardBlacklistItems.forEach { data ->
            parseId(data)?.let { blacklist.add(it) }
        }
    }

    public fun canPlace(stack: ItemStack): Boolean {
        if (stack.isEmpty) {
            return false
        }
        val item = stack.item
        val itemId = ForgeRegistries.ITEMS.getKey(item) ?: return false
        val defaultAllowed = item is IGun || item is IAmmo || item is IAmmoBox ||
            item is com.tacz.legacy.api.item.IAttachment
        return judge(itemId, defaultAllowed)
    }

    /**
     * 纯判定（上游 GunPegboardItemConfigRead.canPlace 的顺序：空 ID→黑名单→白名单→四接口默认），
     * 抽出为纯函数供聚焦测试直接覆盖优先级语义（行为与原实现逐位等价）。
     */
    internal fun judge(itemId: ResourceLocation?, defaultAllowed: Boolean): Boolean {
        if (itemId == null) {
            return false
        }
        if (itemId in blacklist) {
            return false
        }
        if (itemId in whitelist) {
            return true
        }
        return defaultAllowed
    }

    private fun parseId(data: String): ResourceLocation? {
        if (data.isBlank()) {
            return null
        }
        val normalized = if (data.contains(':')) data else "tacz:$data"
        return try {
            ResourceLocation(normalized)
        } catch (_: IllegalArgumentException) {
            null
        }
    }
}

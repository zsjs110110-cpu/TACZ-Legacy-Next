package com.tacz.legacy.common.entity

import com.tacz.legacy.common.config.LegacyConfigManager
import net.minecraft.block.BlockGlass
import net.minecraft.block.BlockPane
import net.minecraft.block.BlockStainedGlass
import net.minecraft.block.material.Material
import net.minecraft.block.state.IBlockState
import net.minecraft.entity.Entity
import net.minecraft.entity.EntityList
import net.minecraft.item.Item
import net.minecraft.item.ItemStack
import net.minecraftforge.oredict.OreDictionary

/**
 * 子弹命中过滤 / 可破坏方块判定。对齐上游 1.2.0 `util/EntityUtil` 与 `event/ammo/DestroyGlassBlock`。
 *
 * 1.12 的多部件实体是 `MultiPartEntityPart`（等价上游 `PartEntity`），忽略列表按 parent 核心实体判定。
 */
public object LegacyAmmoRules {
    @JvmStatic
    public fun isBulletDamageIgnored(entity: Entity?, enabled: Boolean, ignoreList: List<String>): Boolean {
        if (entity == null || !enabled) {
            return false
        }
        // 1.12 的多部件实体是 MultiPartEntityPart（等价上游 PartEntity），忽略列表按核心实体判定。
        val core = if (entity is net.minecraft.entity.MultiPartEntityPart) {
            (entity.parent as? Entity) ?: entity
        } else {
            entity
        }
        val id = EntityList.getKey(core) ?: return false
        return ignoreList.contains(id.toString())
    }

    @JvmStatic
    public fun isFriendlyFireBlocked(owner: Entity?, target: Entity, enabled: Boolean): Boolean {
        if (!enabled || owner == null) {
            return false
        }
        val team = owner.team ?: return false
        return owner.isOnSameTeam(target) && !team.allowFriendlyFire
    }

    /**
     * 对齐上游 DestroyGlassBlock：主开关开、方块在 DestroyBlocks 名单内、
     * 硬度 >= 0（不可破坏为负）且 <= 阈值。
     */
    @JvmStatic
    public fun shouldDestroyBlock(
        destroyEnabled: Boolean,
        listed: Boolean,
        hardness: Float,
        threshold: Double,
    ): Boolean = destroyEnabled && listed && hardness >= 0f && hardness <= threshold.toFloat()

    /** 业务入口：读服务端权威配置。 */
    internal fun isBulletDamageIgnored(entity: Entity?): Boolean = isBulletDamageIgnored(
        entity,
        LegacyConfigManager.server.enableBulletDamageIgnoreList,
        LegacyConfigManager.server.bulletDamageIgnoreList,
    )

    internal fun isFriendlyFireBlocked(owner: Entity?, target: Entity): Boolean =
        isFriendlyFireBlocked(owner, target, LegacyConfigManager.server.ignoreTeamFriendlyFire)
}

/**
 * `DestroyBlocks` 名单匹配。1.20 的 Forge 标签在 1.12 走显式方块 + 矿典名映射；
 * 非默认条目按 `forge:<path>` 转矿典名，并兜底比较方块注册名。
 */
internal object LegacyAmmoBlockFilter {
    internal fun matches(state: IBlockState, entries: List<String> = LegacyConfigManager.server.destroyBlocks): Boolean =
        entries.any { entry -> matchesEntry(state, entry.trim()) }

    private fun matchesEntry(state: IBlockState, entry: String): Boolean {
        if (entry.isEmpty()) {
            return false
        }
        if (entry.startsWith("#")) {
            return matchesTag(state, entry.substring(1))
        }
        return state.block.registryName?.toString() == entry
    }

    private fun matchesTag(state: IBlockState, tag: String): Boolean {
        when (tag) {
            "forge:glass", "minecraft:glass" ->
                return isGlassBlock(state) || hasOreEntry(state, "blockGlass")
            "forge:glass_panes", "minecraft:glass_panes" ->
                return isGlassPane(state) || hasOreEntry(state, "paneGlass")
        }
        if (tagOreNames(tag).any { name -> hasOreEntry(state, name) }) {
            return true
        }
        val blockId = if (tag.contains(':')) tag else "minecraft:$tag"
        return state.block.registryName?.toString() == blockId
    }

    private fun isGlassBlock(state: IBlockState): Boolean {
        val block = state.block
        return block is BlockGlass || block is BlockStainedGlass
    }

    private fun isGlassPane(state: IBlockState): Boolean =
        state.block is BlockPane && state.material == Material.GLASS

    private fun hasOreEntry(state: IBlockState, oreName: String): Boolean {
        val oreStacks = OreDictionary.getOres(oreName)
        if (oreStacks.isEmpty()) {
            return false
        }
        val blockStack = ItemStack(Item.getItemFromBlock(state.block), 1, OreDictionary.WILDCARD_VALUE)
        return oreStacks.any { oreStack -> OreDictionary.itemMatches(oreStack, blockStack, false) }
    }

    /** 1.20 Forge 标签 → 1.12 矿典名（仅覆盖常见形态，未知标签返回空）。 */
    private fun tagOreNames(tag: String): List<String> {
        if (!tag.startsWith("forge:")) {
            return emptyList()
        }
        val path = tag.removePrefix("forge:")
        if (path.isEmpty()) {
            return emptyList()
        }
        if (path.startsWith("storage_blocks/")) {
            return listOf("block" + capitalize(path.removePrefix("storage_blocks/")))
        }
        if ('/' in path) {
            val prefix = path.substringBefore('/')
            return listOf(prefix + capitalize(path.substringAfter('/')))
        }
        return listOf(path)
    }

    private fun capitalize(value: String): String =
        value.split('/', '_', '-')
            .filter(String::isNotBlank)
            .joinToString(separator = "") { segment -> segment.replaceFirstChar { it.titlecase() } }
}

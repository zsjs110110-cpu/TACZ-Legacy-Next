package com.tacz.legacy.integration.jei.query

import com.tacz.legacy.api.item.attachment.AttachmentType
import net.minecraft.item.ItemStack
import net.minecraft.util.ResourceLocation

/**
 * JEI 四向查询的纯数据层（S5.1）。
 *
 * 与上游 `AttachmentQueryData` / `*QueryEntry` 逐行等价（compat/jei/entry），但拆成
 * 不依赖 JEI 的纯函数：兼容矩阵通过 [QueryGun] / [QueryAttachment] + 两个谓词参数化，
 * 单测不需要真实枪包快照，客户端接线层负责把 `TACZRuntimeSnapshot` 转成本层的入参。
 *
 * 上游语义要点（迁移时勿丢）：
 * - 枪视图（配件→枪）历史上**不要求** `allowAttachmentType`，只要 `allowAttachment` 且枪有 tab；
 * - 反向视图（枪→配件）要求配件类型在该枪的 `allowAttachmentType` 白名单里（reverseEligible）；
 * - `gunTab == null && !reverseEligible` 的枪-配件对两边都不出现；
 * - 枪视图按枪 tab 分多条 entry；反向视图按配件类型分页（54/页）；
 * - attachmentQueries 输出按配件原序 × tab 枚举序展开；gunQueries 按枪排序 × 配件类型枚举序。
 */
public data class LegacyJeiQueryData(
    public val attachmentQueries: List<LegacyAttachmentQueryEntry>,
    public val gunAttachmentQueries: List<LegacyGunAttachmentQueryEntry>,
    public val gunAmmoQueries: List<LegacyGunAmmoQueryEntry>,
    public val ammoQueries: List<LegacyAmmoQueryEntry>,
    public val gunCount: Int,
    public val attachmentCount: Int,
    public val compatibilityChecks: Long,
)

/** 上游 `AttachmentQueryData.Gun` record 的等价：id/type/sort/stack。 */
public data class QueryGun(
    public val id: ResourceLocation,
    /** 枪 tab 类型字符串（"rifle" 等）；不在已知 tab 集合时 = null。 */
    public val tabType: String?,
    public val sort: Int,
    public val stack: ItemStack,
)

/** 上游 `AttachmentQueryData.Attachment` record 的等价：id/type/sort/stack。 */
public data class QueryAttachment(
    public val id: ResourceLocation,
    public val type: AttachmentType,
    public val sort: Int,
    public val stack: ItemStack,
)

/** 配件→枪的一页查询（上游 `AttachmentQueryEntry`）。 */
public data class LegacyAttachmentQueryEntry(
    public val attachmentStack: ItemStack,
    /** 最多展示 [LegacyJeiQueryDataBuilder.MAX_GUN_SHOW_COUNT] 把枪。 */
    public val allowGunStacks: List<ItemStack>,
    /** 展示不下的枪全部放这，靠 JEI 槽位轮播展示（上游 extraAllowGunStacks）。 */
    public val extraAllowGunStacks: List<ItemStack>,
)

/** 枪→某类型配件的一页查询（上游 `GunAttachmentQueryEntry`，54/页）。 */
public data class LegacyGunAttachmentQueryEntry(
    public val gunStack: ItemStack,
    public val attachmentType: AttachmentType,
    public val attachmentStacks: List<ItemStack>,
    public val totalAttachmentCount: Int,
    public val pageNumber: Int,
    public val pageCount: Int,
)

/** 枪→弹药（上游 `GunAmmoQueryEntry`）。 */
public data class LegacyGunAmmoQueryEntry(
    public val gunStack: ItemStack,
    public val ammoStack: ItemStack,
)

/** 弹药→枪的一页查询（上游 `AmmoQueryEntry`，54/页）。 */
public data class LegacyAmmoQueryEntry(
    public val ammoStack: ItemStack,
    public val gunStacks: List<ItemStack>,
    public val totalGunCount: Int,
    public val pageNumber: Int,
    public val pageCount: Int,
)

/**
 * 查询构建器：核心构建全部是纯函数（可单测），快照→QueryGun/QueryAttachment 的
 * 适配由 JEI 插件层完成（那层依赖 client 物品实例）。
 */
public object LegacyJeiQueryDataBuilder {
    /** 上游 `AttachmentQueryCategory.MAX_GUN_SHOW_COUNT`：枪视图单条 entry 最多展示的枪数。 */
    public const val MAX_GUN_SHOW_COUNT: Int = 60

    /** 上游 `GunAttachmentQueryEntry.ATTACHMENTS_PER_PAGE`：反向视图每页配件数。 */
    public const val ATTACHMENTS_PER_PAGE: Int = 54

    /** 上游 `AmmoQueryEntry.GUNS_PER_PAGE`：弹药视图每页枪数。 */
    public const val GUNS_PER_PAGE: Int = 54

    /**
     * 枪 tab 展开顺序 = 上游 `GunTabType.values()` 的枚举序；与
     * [com.tacz.legacy.common.registry.LegacyCreativeTabs] 的 gunTabsByType 顺序一致
     * （pistol→sniper→rifle→shotgun→smg→rpg→mg→dmr）。
     */
    public val GUN_TAB_ORDER: List<String> = listOf("pistol", "sniper", "rifle", "shotgun", "smg", "rpg", "mg", "dmr")

    /**
     * 构建四向查询数据（上游 `AttachmentQueryData.create` 的等价）。
     *
     * @param guns 参与查询的枪（顺序随意；反向视图输出时按 sort+id 重排，同上游 GUN_ORDER）
     * @param attachments 参与查询的配件（顺序随意；内部按 sort+id 排序）
     * @param compatible 枪-配件是否兼容（上游 `IGun.allowAttachment`）
     * @param allowsType 枪是否允许某配件类型（上游 `IGun.allowAttachmentType`）
     */
    public fun buildQueries(
        guns: List<QueryGun>,
        attachments: List<QueryAttachment>,
        compatible: (QueryGun, QueryAttachment) -> Boolean,
        allowsType: (QueryGun, AttachmentType) -> Boolean,
    ): LegacyJeiQueryData {
        val sortedAttachments = attachments.sortedWith(
            compareBy<QueryAttachment> { it.sort }.thenBy { it.id.toString() },
        )
        val presentTypes = LinkedHashSet<AttachmentType>()
        for (attachment in attachments) {
            if (attachment.type != AttachmentType.NONE) {
                presentTypes.add(attachment.type)
            }
        }

        // attachment -> tab -> guns；gun -> type -> attachments（上游 gunsByAttachment / attachmentsByGun）
        val gunsByAttachment = LinkedHashMap<QueryAttachment, LinkedHashMap<String, MutableList<ItemStack>>>()
        val attachmentsByGun = LinkedHashMap<QueryGun, LinkedHashMap<AttachmentType, MutableList<ItemStack>>>()
        var checks = 0L
        for (gun in guns) {
            val gunTab = gun.tabType
            val allowedTypes = LinkedHashSet<AttachmentType>()
            for (type in presentTypes) {
                if (allowsType(gun, type)) {
                    allowedTypes.add(type)
                }
            }
            for (attachment in sortedAttachments) {
                val reverseEligible = allowedTypes.contains(attachment.type)
                if (gunTab == null && !reverseEligible) {
                    continue
                }
                checks++
                if (!compatible(gun, attachment)) {
                    continue
                }
                // 枪视图历史上不要求 allowAttachmentType（上游注释原话）
                if (gunTab != null) {
                    gunsByAttachment.getOrPut(attachment) { LinkedHashMap() }
                        .getOrPut(gunTab) { mutableListOf() }
                        .add(gun.stack)
                }
                if (reverseEligible) {
                    attachmentsByGun.getOrPut(gun) { LinkedHashMap() }
                        .getOrPut(attachment.type) { mutableListOf() }
                        .add(attachment.stack)
                }
            }
        }

        // 配件→枪：配件原序 × tab 枚举序（上游 GUN_TABS 顺序）；超 60 把进 extra
        val attachmentQueries = mutableListOf<LegacyAttachmentQueryEntry>()
        for (attachment in attachments) {
            val groups = gunsByAttachment[attachment] ?: continue
            for (tab in GUN_TAB_ORDER) {
                val matches = groups[tab] ?: continue
                attachmentQueries.add(splitAttachmentQuery(attachment.stack, matches))
            }
        }

        // 枪→配件：枪 sort+id 序 × 配件类型枚举序；54/页分页（上游 GUN_ORDER + AttachmentType.values()）
        val gunQueries = mutableListOf<LegacyGunAttachmentQueryEntry>()
        val sortedGuns = guns.sortedWith(compareBy<QueryGun> { it.sort }.thenBy { it.id.toString() })
        for (gun in sortedGuns) {
            val groups = attachmentsByGun[gun] ?: continue
            for (type in AttachmentType.values()) {
                val matches = groups[type] ?: continue
                val total = matches.size
                val pageCount = (total + ATTACHMENTS_PER_PAGE - 1) / ATTACHMENTS_PER_PAGE
                for (page in 0 until pageCount) {
                    val from = page * ATTACHMENTS_PER_PAGE
                    val to = minOf(from + ATTACHMENTS_PER_PAGE, total)
                    gunQueries.add(
                        LegacyGunAttachmentQueryEntry(
                            gunStack = gun.stack,
                            attachmentType = type,
                            attachmentStacks = matches.subList(from, to).toList(),
                            totalAttachmentCount = total,
                            pageNumber = page + 1,
                            pageCount = pageCount,
                        ),
                    )
                }
            }
        }

        return LegacyJeiQueryData(
            attachmentQueries = attachmentQueries,
            gunAttachmentQueries = gunQueries,
            gunAmmoQueries = emptyList(),
            ammoQueries = emptyList(),
            gunCount = guns.size,
            attachmentCount = attachments.size,
            compatibilityChecks = checks,
        )
    }

    /** 上游 `AttachmentQueryEntry.dividedGuns`：> 60 把时把余量挪进 extra 列表。 */
    private fun splitAttachmentQuery(
        attachmentStack: ItemStack,
        guns: List<ItemStack>,
    ): LegacyAttachmentQueryEntry = if (guns.size >= MAX_GUN_SHOW_COUNT) {
        LegacyAttachmentQueryEntry(
            attachmentStack = attachmentStack,
            allowGunStacks = guns.subList(0, MAX_GUN_SHOW_COUNT).toList(),
            extraAllowGunStacks = guns.subList(MAX_GUN_SHOW_COUNT, guns.size).toList(),
        )
    } else {
        LegacyAttachmentQueryEntry(attachmentStack, guns.toList(), emptyList())
    }

    /**
     * 枪→弹药（上游 `GunAmmoQueryEntry.getAllGunAmmoQueryEntries`）：
     * 按 sort+id 序枚举枪，取其 data 里的 ammoId（null / 未注册跳过），
     * 再用 [isAmmoOfGun] 复核（上游行为：构造的 stack 不是 IGun/IAmmo 或不匹配则跳过）。
     */
    public fun buildGunAmmoQueries(
        guns: List<QueryGun>,
        ammoIdOf: (QueryGun) -> ResourceLocation?,
        ammoStackOf: (ResourceLocation) -> ItemStack?,
        isAmmoOfGun: (gun: ItemStack, ammo: ItemStack) -> Boolean,
    ): List<LegacyGunAmmoQueryEntry> {
        val entries = mutableListOf<LegacyGunAmmoQueryEntry>()
        val sortedGuns = guns.sortedWith(compareBy<QueryGun> { it.sort }.thenBy { it.id.toString() })
        for (gun in sortedGuns) {
            val ammoId = ammoIdOf(gun) ?: continue
            val ammo = ammoStackOf(ammoId) ?: continue
            if (!isAmmoOfGun(gun.stack, ammo)) {
                continue
            }
            entries.add(LegacyGunAmmoQueryEntry(gunStack = gun.stack, ammoStack = ammo))
        }
        return entries
    }

    /**
     * 弹药→枪（上游 `AmmoQueryEntry.getAllAmmoQueryEntries`）：
     * 复用 [LegacyGunAmmoQueryEntry] 列表作为唯一数据源（双向一致），
     * 按 ammo sort+id 序输出，54/页分页。
     */
    public fun buildAmmoQueries(
        gunAmmoEntries: List<LegacyGunAmmoQueryEntry>,
        ammoOrder: List<ResourceLocation>,
        ammoStackOf: (ResourceLocation) -> ItemStack?,
    ): List<LegacyAmmoQueryEntry> {
        val gunsByAmmo = LinkedHashMap<ResourceLocation, MutableList<LegacyGunAmmoQueryEntry>>()
        for (entry in gunAmmoEntries) {
            val ammoId = ammoIdOfStack(entry.ammoStack) ?: continue
            gunsByAmmo.getOrPut(ammoId) { mutableListOf() }.add(entry)
        }
        val entries = mutableListOf<LegacyAmmoQueryEntry>()
        for (ammoId in ammoOrder) {
            val matches = gunsByAmmo[ammoId] ?: continue
            val ammoStack = ammoStackOf(ammoId) ?: matches.first().ammoStack
            val guns = matches.map { it.gunStack }
            val total = guns.size
            val pageCount = (total + GUNS_PER_PAGE - 1) / GUNS_PER_PAGE
            for (page in 0 until pageCount) {
                val from = page * GUNS_PER_PAGE
                val to = minOf(from + GUNS_PER_PAGE, total)
                entries.add(
                    LegacyAmmoQueryEntry(
                        ammoStack = ammoStack,
                        gunStacks = guns.subList(from, to).toList(),
                        totalGunCount = total,
                        pageNumber = page + 1,
                        pageCount = pageCount,
                    ),
                )
            }
        }
        return entries
    }

    /** 上游 `IAmmo.getIAmmoOrNull(stack).getAmmoId(stack)` 的等价注入点。 */
    private val ammoIdOfStack: (ItemStack) -> ResourceLocation? = { stack ->
        (stack.item as? com.tacz.legacy.api.item.IAmmo)?.getAmmoId(stack)
    }
}

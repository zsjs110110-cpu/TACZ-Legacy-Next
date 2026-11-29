package com.tacz.legacy.integration.jei.query

import com.tacz.legacy.api.item.attachment.AttachmentType
import com.tacz.legacy.common.item.LegacyItems
import com.tacz.legacy.common.resource.GunDataAccessor
import com.tacz.legacy.common.resource.TACZGunPackPresentation
import com.tacz.legacy.common.resource.TACZRuntimeSnapshot
import net.minecraft.item.ItemStack

/**
 * 快照 → [LegacyJeiQueryData] 的适配层（S5.1 接线）。
 *
 * 上游 `AttachmentQueryData.load()` 在这里被拆成三步：构造带 NBT 的枪/配件 stack
 * （等价上游 GunItemBuilder / AttachmentItemBuilder / AmmoItemBuilder）、
 * 用 [LegacyItems] 的 IGun/IAmmo 实例做兼容判定（等价上游 IGun.allowAttachment /
 * allowAttachmentType / IAmmo.isAmmoOfGun）、最后把纯函数产物组装成四向数据。
 */
internal object LegacyJeiQuerySnapshotAdapter {

    internal fun buildAll(snapshot: TACZRuntimeSnapshot): LegacyJeiQueryData {
        // 上游 load() 按 index 原序构造枪/配件列表（tab 内枪序与配件外序都保留原序；
        // 需要排序的视图由 buildQueries 内部按 sort+id 排——审计 §22 修正：此前预排序丢了原序语义）。
        val guns = snapshot.guns.values.map { loaded ->
            QueryGun(
                id = loaded.id,
                tabType = normalizedTabType(loaded.index.type),
                sort = loaded.index.sort,
                stack = gunStack(loaded.id),
            )
        }
        val attachments = snapshot.attachments.values.filter { !it.index.hidden }.map { loaded ->
            QueryAttachment(
                id = loaded.id,
                type = AttachmentType.fromSerializedName(loaded.index.type),
                sort = loaded.index.sort,
                stack = attachmentStack(loaded.id),
            )
        }
        val core = LegacyJeiQueryDataBuilder.buildQueries(
            guns = guns,
            attachments = attachments,
            compatible = { gun, attachment ->
                LegacyItems.MODERN_KINETIC_GUN.allowAttachment(gun.stack, attachment.stack)
            },
            allowsType = { gun, type ->
                LegacyItems.MODERN_KINETIC_GUN.allowAttachmentType(gun.stack, type)
            },
        )
        val gunAmmoQueries = LegacyJeiQueryDataBuilder.buildGunAmmoQueries(
            guns = guns,
            ammoIdOf = { gun -> GunDataAccessor.getGunData(gun.id)?.ammoId },
            ammoStackOf = { ammoId -> ammoStackOf(snapshot, ammoId) },
            isAmmoOfGun = { gun, ammo -> LegacyItems.AMMO.isAmmoOfGun(gun, ammo) },
        )
        val ammoOrder = TACZGunPackPresentation.sortedAmmos(snapshot).map { it.key }
        val ammoQueries = LegacyJeiQueryDataBuilder.buildAmmoQueries(
            gunAmmoEntries = gunAmmoQueries,
            ammoOrder = ammoOrder,
            ammoStackOf = { ammoId -> ammoStackOf(snapshot, ammoId) },
        )
        return core.copy(gunAmmoQueries = gunAmmoQueries, ammoQueries = ammoQueries)
    }

    /** 上游 GUN_TABS 映射：type 字符串落在已知 tab 集合内才参与枪视图。 */
    private fun normalizedTabType(rawType: String?): String? {
        val normalized = rawType?.trim()?.lowercase() ?: return null
        return normalized.takeIf { it.isNotEmpty() && it in LegacyJeiQueryDataBuilder.GUN_TAB_ORDER }
    }

    private fun gunStack(gunId: net.minecraft.util.ResourceLocation): ItemStack =
        ItemStack(LegacyItems.MODERN_KINETIC_GUN).apply {
            LegacyItems.MODERN_KINETIC_GUN.setGunId(this, gunId)
        }

    private fun attachmentStack(attachmentId: net.minecraft.util.ResourceLocation): ItemStack =
        ItemStack(LegacyItems.ATTACHMENT).apply {
            LegacyItems.ATTACHMENT.setAttachmentId(this, attachmentId)
        }

    /** ammoId 未注册（含 tacz:empty）时返回 null，调用方跳过（上游 getCommonAmmoIndex().isEmpty() 同语义）。 */
    private fun ammoStackOf(snapshot: TACZRuntimeSnapshot, ammoId: net.minecraft.util.ResourceLocation): ItemStack? {
        if (!snapshot.ammos.containsKey(ammoId)) {
            return null
        }
        return ItemStack(LegacyItems.AMMO).apply {
            LegacyItems.AMMO.setAmmoId(this, ammoId)
        }
    }
}

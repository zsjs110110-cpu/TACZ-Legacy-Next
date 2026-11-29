package com.tacz.legacy.common.item

import com.tacz.legacy.api.item.IGun
import com.tacz.legacy.api.item.attachment.AttachmentType
import com.tacz.legacy.common.resource.TACZGunPackPresentation
import com.tacz.legacy.common.resource.TACZRuntimeSnapshot
import com.tacz.legacy.common.resource.TACZSlotAdapterIndexDefinition
import net.minecraft.item.ItemStack
import net.minecraft.nbt.NBTTagCompound
import net.minecraft.util.ResourceLocation

/**
 * 槽位适配器（RES-04/G10，对齐上游 util/SlotAdapterHelper）。
 *
 * 存储：**枪**根标签 `SlotAdapters` 复合标签，按附件类型名为键 → adapterId 字符串
 * （适配器是"枪上某槽位的挂载形态"，不是独立物品；空槽也可装适配器）。
 *
 * 发现：枪 allow_attachments 清单里 `adapter/` 路径的 tacz_tags 文件 → 递归展开 →
 * 收集 slot 类型匹配的适配器索引（上游 expandAdapterTag 语义）。
 *
 * 匹配：适配器 allowed_attachments = 精确附件 id 或 "#tag" 引用（上游 CommonSlotAdapterIndex
 * L65-78；无通配符——1.2.0 代码只实现这两种）。
 */
internal object LegacySlotAdapterHelper {
    private const val SLOT_ADAPTERS_TAG: String = "SlotAdapters"
    private const val TAG_PREFIX: String = "#"
    private const val ADAPTER_TAG_PATH_PREFIX: String = "adapter/"
    private const val NBT_STRING: Int = 8
    private const val NBT_COMPOUND: Int = 10

    // ------------------------------------------------------------------
    // NBT 存取（枪根标签）
    // ------------------------------------------------------------------

    @JvmStatic
    public fun setSlotAdapter(holder: ItemStack, type: AttachmentType, adapterId: ResourceLocation?) {
        if (holder.isEmpty || type == AttachmentType.NONE || adapterId == null) {
            return
        }
        if (!holder.hasTagCompound()) {
            holder.tagCompound = NBTTagCompound()
        }
        val root = holder.tagCompound ?: return
        val adapters = if (root.hasKey(SLOT_ADAPTERS_TAG, NBT_COMPOUND)) root.getCompoundTag(SLOT_ADAPTERS_TAG) else NBTTagCompound()
        adapters.setString(slotKey(type), adapterId.toString())
        root.setTag(SLOT_ADAPTERS_TAG, adapters)
    }

    @JvmStatic
    public fun getSlotAdapter(holder: ItemStack, type: AttachmentType): ResourceLocation? {
        if (holder.isEmpty || type == AttachmentType.NONE) {
            return null
        }
        val root = holder.tagCompound ?: return null
        if (!root.hasKey(SLOT_ADAPTERS_TAG, NBT_COMPOUND)) {
            return null
        }
        val adapters = root.getCompoundTag(SLOT_ADAPTERS_TAG)
        val key = slotKey(type)
        if (!adapters.hasKey(key, NBT_STRING)) {
            return null
        }
        val raw = adapters.getString(key)
        if (raw.isBlank() || !raw.contains(':')) {
            return null
        }
        return try {
            ResourceLocation(raw)
        } catch (_: Exception) {
            null
        }
    }

    @JvmStatic
    public fun removeSlotAdapter(holder: ItemStack, type: AttachmentType) {
        if (holder.isEmpty || type == AttachmentType.NONE) {
            return
        }
        val root = holder.tagCompound ?: return
        if (!root.hasKey(SLOT_ADAPTERS_TAG, NBT_COMPOUND)) {
            return
        }
        val adapters = root.getCompoundTag(SLOT_ADAPTERS_TAG)
        adapters.removeTag(slotKey(type))
        if (adapters.isEmpty) {
            root.removeTag(SLOT_ADAPTERS_TAG)
        }
    }

    // ------------------------------------------------------------------
    // 发现与匹配（snapshot 数据驱动，纯函数可单测）
    // ------------------------------------------------------------------

    /** 枪 allow_attachments 清单中 "adapter/" 标签展开后、槽位类型匹配的适配器（按 allow 清单顺序）。 */
    @JvmStatic
    public fun getAvailableSlotAdapters(
        snapshot: TACZRuntimeSnapshot,
        gunStack: ItemStack,
        attachmentType: AttachmentType,
    ): List<Pair<ResourceLocation, TACZSlotAdapterIndexDefinition>> =
        getAvailableSlotAdapters(snapshot, hostGunId(gunStack), attachmentType)

    @JvmStatic
    public fun getAvailableSlotAdapters(
        snapshot: TACZRuntimeSnapshot,
        gunId: ResourceLocation?,
        attachmentType: AttachmentType,
    ): List<Pair<ResourceLocation, TACZSlotAdapterIndexDefinition>> {
        if (gunId == null) {
            return emptyList()
        }
        if (attachmentType == AttachmentType.NONE) {
            return emptyList()
        }
        val allowEntries = snapshot.allowAttachmentTags[gunId] ?: return emptyList()
        val visitedTags = mutableSetOf<ResourceLocation>()
        val candidates = LinkedHashMap<ResourceLocation, TACZSlotAdapterIndexDefinition>()
        for (value in allowEntries) {
            if (!value.startsWith(TAG_PREFIX)) continue
            val tagId = runCatching { ResourceLocation(value.substring(TAG_PREFIX.length)) }.getOrNull() ?: continue
            if (!tagId.path.startsWith(ADAPTER_TAG_PATH_PREFIX)) continue
            expandAdapterTag(snapshot, tagId, attachmentType, visitedTags, candidates)
        }
        return candidates.entries.map { it.key to it.value }
    }

    private fun expandAdapterTag(
        snapshot: TACZRuntimeSnapshot,
        tagId: ResourceLocation,
        attachmentType: AttachmentType,
        visitedTags: MutableSet<ResourceLocation>,
        candidates: LinkedHashMap<ResourceLocation, TACZSlotAdapterIndexDefinition>,
    ) {
        if (!visitedTags.add(tagId)) {
            return
        }
        val content = snapshot.attachmentTags[tagId] ?: return
        for (value in content) {
            if (value.startsWith(TAG_PREFIX)) {
                val nested = runCatching { ResourceLocation(value.substring(TAG_PREFIX.length)) }.getOrNull() ?: continue
                expandAdapterTag(snapshot, nested, attachmentType, visitedTags, candidates)
                continue
            }
            val adapterId = runCatching { ResourceLocation(value) }.getOrNull() ?: continue
            if (candidates.containsKey(adapterId)) continue
            val definition = snapshot.slotAdapterIndices[adapterId] ?: continue
            val slotType = parseSlotType(definition.slot)
            if (slotType == attachmentType) {
                candidates[adapterId] = definition
            }
        }
    }

    private fun parseSlotType(raw: String): AttachmentType =
        runCatching { AttachmentType.valueOf(raw.uppercase()) }.getOrDefault(AttachmentType.NONE)

    /** 适配器 allowed_attachments 是否命中附件（精确 id / "#tag"；复用本地 tacz_tags 匹配器）。 */
    @JvmStatic
    public fun adapterAllowsAttachment(
        snapshot: TACZRuntimeSnapshot,
        definition: TACZSlotAdapterIndexDefinition,
        attachmentId: ResourceLocation,
    ): Boolean {
        if (definition.allowedAttachments.isEmpty()) {
            return false
        }
        val exact = definition.allowedAttachments.filter { !it.startsWith(TAG_PREFIX) }
        if (exact.any { runCatching { ResourceLocation(it) }.getOrNull() == attachmentId }) {
            return true
        }
        val tagEntries = definition.allowedAttachments.filter { it.startsWith(TAG_PREFIX) }.toSet()
        if (tagEntries.isEmpty()) {
            return false
        }
        return TACZGunPackPresentation.matchesAttachmentEntries(snapshot, tagEntries, attachmentId, mutableSetOf())
    }

    @JvmStatic
    public fun isSlotAdapterAvailable(
        snapshot: TACZRuntimeSnapshot,
        gunStack: ItemStack,
        attachmentType: AttachmentType,
        adapterId: ResourceLocation,
    ): Boolean = getAvailableSlotAdapters(snapshot, gunStack, attachmentType).any { it.first == adapterId }

    @JvmStatic
    public fun isSlotAdapterAvailable(
        snapshot: TACZRuntimeSnapshot,
        gunId: ResourceLocation?,
        attachmentType: AttachmentType,
        adapterId: ResourceLocation,
    ): Boolean = getAvailableSlotAdapters(snapshot, gunId, attachmentType).any { it.first == adapterId }

    // ------------------------------------------------------------------
    // 生效语义（选中适配器有效且允许该附件 → 经适配器；否则直装）
    // ------------------------------------------------------------------

    @JvmStatic
    public fun allowsDirectAttachment(
        snapshot: TACZRuntimeSnapshot,
        gunStack: ItemStack,
        attachmentId: ResourceLocation,
    ): Boolean = allowsDirectAttachment(snapshot, hostGunId(gunStack), attachmentId)

    @JvmStatic
    public fun allowsDirectAttachment(
        snapshot: TACZRuntimeSnapshot,
        gunId: ResourceLocation?,
        attachmentId: ResourceLocation,
    ): Boolean {
        if (gunId == null) {
            return false
        }
        return TACZGunPackPresentation.allowsAttachment(snapshot, gunId, attachmentId)
    }

    /** 当前选中适配器（可用性校验后），未选/失效 → null。 */
    @JvmStatic
    public fun getSelectedAvailableSlotAdapter(
        snapshot: TACZRuntimeSnapshot,
        gunStack: ItemStack,
        attachmentType: AttachmentType,
    ): ResourceLocation? =
        getSelectedAvailableSlotAdapter(snapshot, hostGunId(gunStack), getSlotAdapter(gunStack, attachmentType), attachmentType)

    @JvmStatic
    public fun getSelectedAvailableSlotAdapter(
        snapshot: TACZRuntimeSnapshot,
        gunId: ResourceLocation?,
        selected: ResourceLocation?,
        attachmentType: AttachmentType,
    ): ResourceLocation? {
        if (selected == null) {
            return null
        }
        return if (isSlotAdapterAvailable(snapshot, gunId, attachmentType, selected)) selected else null
    }

    /** 上游 allowsAttachment：有生效适配器 → 适配器说了算；否则按枪直装清单。 */
    @JvmStatic
    public fun allowsAttachment(
        snapshot: TACZRuntimeSnapshot,
        gunStack: ItemStack,
        attachmentType: AttachmentType,
        attachmentId: ResourceLocation,
    ): Boolean = allowsAttachment(snapshot, hostGunId(gunStack), getSlotAdapter(gunStack, attachmentType), attachmentType, attachmentId)

    @JvmStatic
    public fun allowsAttachment(
        snapshot: TACZRuntimeSnapshot,
        gunId: ResourceLocation?,
        selectedAdapter: ResourceLocation?,
        attachmentType: AttachmentType,
        attachmentId: ResourceLocation,
    ): Boolean {
        if (attachmentType == AttachmentType.NONE || attachmentId == null) {
            return false
        }
        val selected = getSelectedAvailableSlotAdapter(snapshot, gunId, selectedAdapter, attachmentType)
        if (selected == null) {
            return allowsDirectAttachment(snapshot, gunId, attachmentId)
        }
        val definition = snapshot.slotAdapterIndices[selected] ?: return false
        return adapterAllowsAttachment(snapshot, definition, attachmentId)
    }

    /** 上游 getEffectiveSlotAdapter：选中适配器允许该附件时返回适配器 id，否则 null。 */
    @JvmStatic
    public fun getEffectiveSlotAdapter(
        snapshot: TACZRuntimeSnapshot,
        gunStack: ItemStack,
        attachmentType: AttachmentType,
        attachmentId: ResourceLocation?,
    ): ResourceLocation? =
        getEffectiveSlotAdapter(snapshot, hostGunId(gunStack), getSlotAdapter(gunStack, attachmentType), attachmentType, attachmentId)

    @JvmStatic
    public fun getEffectiveSlotAdapter(
        snapshot: TACZRuntimeSnapshot,
        gunId: ResourceLocation?,
        selectedAdapter: ResourceLocation?,
        attachmentType: AttachmentType,
        attachmentId: ResourceLocation?,
    ): ResourceLocation? {
        val selected = getSelectedAvailableSlotAdapter(snapshot, gunId, selectedAdapter, attachmentType) ?: return null
        if (attachmentId == null) {
            return null
        }
        val definition = snapshot.slotAdapterIndices[selected] ?: return null
        return if (adapterAllowsAttachment(snapshot, definition, attachmentId)) selected else null
    }

    private fun hostGunId(holder: ItemStack): ResourceLocation? {
        val gun = holder.item as? IGun ?: return null
        return gun.getGunId(holder)
    }

    private fun slotKey(type: AttachmentType): String = type.name
}

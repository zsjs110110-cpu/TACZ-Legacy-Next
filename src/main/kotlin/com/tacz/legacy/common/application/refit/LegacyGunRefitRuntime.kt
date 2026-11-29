package com.tacz.legacy.common.application.refit

import com.tacz.legacy.api.item.IAttachment
import com.tacz.legacy.api.item.IGun
import com.tacz.legacy.api.item.attachment.AttachmentType
import com.tacz.legacy.common.item.LegacyItems
import com.tacz.legacy.common.resource.GunDataAccessor
import com.tacz.legacy.common.resource.TACZGunPackPresentation
import com.tacz.legacy.common.resource.TACZGunPackRuntimeRegistry
import com.tacz.legacy.common.resource.TACZGunPropertyResolver
import net.minecraft.item.ItemStack
import net.minecraft.nbt.NBTTagCompound
import net.minecraft.util.ResourceLocation
import net.minecraftforge.common.util.Constants.NBT

internal data class LegacyRefitInventorySlot(
    val slotIndex: Int,
    val stack: ItemStack,
)

internal data class LegacyAttachmentSwapResult(
    val previousAttachment: ItemStack,
    val requiresAmmoRefund: Boolean,
)

internal data class LegacyAttachmentUnloadResult(
    val removedAttachment: ItemStack,
    val requiresAmmoRefund: Boolean,
)

internal data class LegacyLaserColorPayload(
    val attachmentColors: Map<AttachmentType, Int>,
    val gunColor: Int?,
)

internal data class LegacyAmmoRefundResult(
    val refundStacks: List<ItemStack>,
)

internal object LegacyGunRefitRuntime {
    private const val VIRTUAL_OEM_TAG = "VirtualOemAttachment"

    fun markVirtualOem(stack: ItemStack) {
        val tag = stack.tagCompound ?: NBTTagCompound().also { stack.tagCompound = it }
        tag.setBoolean(VIRTUAL_OEM_TAG, true)
    }

    fun isVirtualOem(stack: ItemStack): Boolean {
        val tag = stack.tagCompound ?: return false
        return tag.hasKey(VIRTUAL_OEM_TAG, NBT.TAG_BYTE) && tag.getBoolean(VIRTUAL_OEM_TAG)
    }

    fun compatibleVirtualAttachments(
        gunStack: ItemStack,
        selectedType: AttachmentType,
        inventoryAttachmentIds: Set<ResourceLocation>,
    ): List<ItemStack> {
        val gun = IGun.getIGunOrNull(gunStack) ?: return emptyList()
        val snapshot = TACZGunPackRuntimeRegistry.getSnapshot()
        val spec = TACZGunPackPresentation.resolveBuiltinAttachmentSpec(snapshot, gun.getGunId(gunStack), selectedType)
            ?: return emptyList()
        if (!spec.showIcon) return emptyList()

        val equipped = gun.getAttachmentId(gunStack, selectedType)
        return spec.attachments.distinct()
            .filter { it != equipped && it != spec.displayAttachment && it !in inventoryAttachmentIds }
            .sortedBy { snapshot.attachments[it]?.index?.sort ?: 0 }
            .mapNotNull { virtualAttachment(gunStack, selectedType, it) }
    }

    fun virtualAttachment(gunStack: ItemStack, type: AttachmentType, id: ResourceLocation): ItemStack? {
        val gun = IGun.getIGunOrNull(gunStack) ?: return null
        if (!canOpenRefit(gunStack) || type == AttachmentType.NONE) return null
        val snapshot = TACZGunPackRuntimeRegistry.getSnapshot()
        val spec = TACZGunPackPresentation.resolveBuiltinAttachmentSpec(snapshot, gun.getGunId(gunStack), type)
            ?: return null
        if (id !in spec.attachments || gun.getAttachmentId(gunStack, type) == id) return null
        val entry = snapshot.attachments[id] ?: return null
        if (AttachmentType.fromSerializedName(entry.index.type) != type) return null

        val stack = ItemStack(LegacyItems.ATTACHMENT)
        LegacyItems.ATTACHMENT.setAttachmentId(stack, id)
        if (!gun.allowAttachment(gunStack, stack)) return null
        markVirtualOem(stack)
        return stack
    }

    fun canOpenRefit(gunStack: ItemStack): Boolean {
        if (gunStack.isEmpty) {
            return false
        }
        val iGun = IGun.getIGunOrNull(gunStack) ?: return false
        return !iGun.hasAttachmentLock(gunStack)
    }

    fun compatibleInventorySlots(
        gunStack: ItemStack,
        selectedType: AttachmentType,
        slots: Iterable<LegacyRefitInventorySlot>,
    ): List<LegacyRefitInventorySlot> {
        if (selectedType == AttachmentType.NONE) {
            return emptyList()
        }
        val iGun = IGun.getIGunOrNull(gunStack) ?: return emptyList()
        return slots.filter { slot ->
            val attachment = IAttachment.getIAttachmentOrNull(slot.stack) ?: return@filter false
            attachment.getType(slot.stack) == selectedType && iGun.allowAttachment(gunStack, slot.stack)
        }
    }

    fun compatibleCreativeAttachments(
        gunStack: ItemStack,
        selectedType: AttachmentType,
    ): List<ItemStack> {
        if (selectedType == AttachmentType.NONE) {
            return emptyList()
        }
        val iGun = IGun.getIGunOrNull(gunStack) ?: return emptyList()
        val snapshot = TACZGunPackRuntimeRegistry.getSnapshot()
        return TACZGunPackPresentation.sortedAttachments(snapshot)
            .asSequence()
            .filter { attachment -> AttachmentType.fromSerializedName(attachment.index.type) == selectedType }
            .map { attachment ->
                ItemStack(LegacyItems.ATTACHMENT).apply {
                    LegacyItems.ATTACHMENT.setAttachmentId(this, attachment.id)
                }
            }
            .filter { attachmentStack -> iGun.allowAttachment(gunStack, attachmentStack) }
            .toList()
    }

    fun displayedAttachment(gunStack: ItemStack, type: AttachmentType): ItemStack {
        val iGun = IGun.getIGunOrNull(gunStack) ?: return ItemStack.EMPTY
        val installed = iGun.getAttachment(gunStack, type)
        if (!installed.isEmpty) {
            return installed
        }
        return iGun.getBuiltinAttachment(gunStack, type)
    }

    fun swapAttachment(
        gunStack: ItemStack,
        attachmentStack: ItemStack,
        expectedType: AttachmentType,
    ): LegacyAttachmentSwapResult? {
        if (expectedType == AttachmentType.NONE) {
            return null
        }
        val iGun = IGun.getIGunOrNull(gunStack) ?: return null
        // 配件锁定的枪不允许改装（客户端也会检查，但服务端必须再次校验）
        if (iGun.hasAttachmentLock(gunStack)) {
            return null
        }
        val iAttachment = IAttachment.getIAttachmentOrNull(attachmentStack) ?: return null
        if (iAttachment.getType(attachmentStack) != expectedType) {
            return null
        }
        if (!iGun.allowAttachment(gunStack, attachmentStack)) {
            return null
        }
        val previousAttachment = iGun.getAttachment(gunStack, expectedType)
        // SUP-11：与上游 GunRefitTrigger 的 !ItemStack.matches 一致——装入完全相同的配件不算改装，
        // 不触发进度也不消耗物品。
        if (!previousAttachment.isEmpty && ItemStack.areItemStacksEqual(previousAttachment, attachmentStack)) {
            return null
        }
        val incomingId = iAttachment.getAttachmentId(attachmentStack)
        iGun.installAttachment(gunStack, attachmentStack.copy().apply { count = 1 })
        if (iGun.getAttachmentId(gunStack, expectedType) != incomingId) {
            return null
        }
        return LegacyAttachmentSwapResult(
            previousAttachment = if (isVirtualOem(previousAttachment)) ItemStack.EMPTY else previousAttachment,
            requiresAmmoRefund = expectedType == AttachmentType.EXTENDED_MAG,
        )
    }

    fun unloadAttachment(gunStack: ItemStack, type: AttachmentType): LegacyAttachmentUnloadResult? {
        if (type == AttachmentType.NONE) {
            return null
        }
        val iGun = IGun.getIGunOrNull(gunStack) ?: return null
        if (iGun.hasAttachmentLock(gunStack)) {
            return null
        }
        val removed = iGun.getAttachment(gunStack, type)
        if (removed.isEmpty) {
            return null
        }
        iGun.unloadAttachment(gunStack, type)
        return LegacyAttachmentUnloadResult(
            removedAttachment = if (isVirtualOem(removed)) ItemStack.EMPTY else removed,
            requiresAmmoRefund = type == AttachmentType.EXTENDED_MAG,
        )
    }

    fun createLaserPayload(gunStack: ItemStack): LegacyLaserColorPayload {
        val iGun = IGun.getIGunOrNull(gunStack) ?: return LegacyLaserColorPayload(emptyMap(), null)
        val attachmentColors = linkedMapOf<AttachmentType, Int>()
        AttachmentType.values().filterNot { it == AttachmentType.NONE }.forEach { type ->
            val attachmentStack = iGun.getAttachment(gunStack, type)
            val iAttachment = IAttachment.getIAttachmentOrNull(attachmentStack) ?: return@forEach
            if (iAttachment.hasCustomLaserColor(attachmentStack)) {
                attachmentColors[type] = iAttachment.getLaserColor(attachmentStack)
            }
        }
        val gunColor = if (iGun.hasCustomLaserColor(gunStack)) iGun.getLaserColor(gunStack) else null
        return LegacyLaserColorPayload(attachmentColors = attachmentColors, gunColor = gunColor)
    }

    fun applyLaserPayload(gunStack: ItemStack, payload: LegacyLaserColorPayload) {
        val iGun = IGun.getIGunOrNull(gunStack) ?: return
        payload.attachmentColors.forEach { (type, color) ->
            val attachmentTag = iGun.getAttachmentTag(gunStack, type) ?: return@forEach
            attachmentTag.setInteger("LaserColor", color)
        }
        payload.gunColor?.let { color ->
            iGun.setLaserColor(gunStack, color)
        }
    }

    fun computeAmmoCapacity(gunStack: ItemStack): Int = computeAmmoCapacityParts(gunStack).second

    /**
     * A08：弹容拆分——(枪 data 基准弹容, 含扩容配件/独占覆盖弹容)。
     * 改装台属性图照上游 GunPropertyDiagrams 显示"白条到基准 + 绿色加成延伸 (+N)"需要两值分离；
     * [computeAmmoCapacity] 保持原语义（=second）。
     */
    fun computeAmmoCapacityParts(gunStack: ItemStack): Pair<Int, Int> {
        val iGun = IGun.getIGunOrNull(gunStack) ?: return 0 to 0
        val snapshot = TACZGunPackRuntimeRegistry.getSnapshot()
        val gunEntry = snapshot.guns[iGun.getGunId(gunStack)] ?: return 0 to 0
        val baseAmmoAmount = gunEntry.data.ammoAmount.coerceAtLeast(0)
        val extendedMagAmmoAmount = gunEntry.data.extendedMagAmmoAmount ?: return baseAmmoAmount to baseAmmoAmount
        val magAttachmentId = iGun.getAttachmentId(gunStack, AttachmentType.EXTENDED_MAG)
        // 兼容层 ③ C10：exclusive_attachments 命中时用独占数据的 extended_mag_level
        // （对齐上游 AttachmentDataUtils#getMagExtendLevel 的整份替换语义）
        val magData = TACZGunPropertyResolver.attachmentDataFor(
            snapshot, magAttachmentId, gunEntry.data.exclusiveAttachments,
        ) ?: return baseAmmoAmount to baseAmmoAmount
        val extendedMagLevel = magData.extendedMagLevel.coerceIn(0, 3)
        if (extendedMagLevel <= 0) {
            return baseAmmoAmount to baseAmmoAmount
        }
        val extended = extendedMagAmmoAmount.getOrNull(extendedMagLevel - 1)?.coerceAtLeast(0) ?: baseAmmoAmount
        return baseAmmoAmount to extended
    }

    fun refundLoadedAmmo(gunStack: ItemStack, creativeMode: Boolean): LegacyAmmoRefundResult {
        val iGun = IGun.getIGunOrNull(gunStack) ?: return LegacyAmmoRefundResult(emptyList())
        if (iGun.useInventoryAmmo(gunStack)) {
            return LegacyAmmoRefundResult(emptyList())
        }
        val currentAmmo = iGun.getCurrentAmmoCount(gunStack)
        if (currentAmmo <= 0) {
            return LegacyAmmoRefundResult(emptyList())
        }
        val gunData = GunDataAccessor.getGunData(iGun.getGunId(gunStack)) ?: return LegacyAmmoRefundResult(emptyList())
        if (iGun.useDummyAmmo(gunStack)) {
            iGun.setCurrentAmmoCount(gunStack, 0)
            if (!gunData.reloadType.equals("fuel", ignoreCase = true)) {
                iGun.addDummyAmmoAmount(gunStack, currentAmmo)
            }
            return LegacyAmmoRefundResult(emptyList())
        }
        if (creativeMode) {
            iGun.setCurrentAmmoCount(gunStack, computeAmmoCapacity(gunStack))
            return LegacyAmmoRefundResult(emptyList())
        }
        if (gunData.reloadType.equals("fuel", ignoreCase = true)) {
            iGun.setCurrentAmmoCount(gunStack, 0)
            return LegacyAmmoRefundResult(emptyList())
        }
        val ammoId = gunData.ammoId ?: run {
            iGun.setCurrentAmmoCount(gunStack, 0)
            return LegacyAmmoRefundResult(emptyList())
        }
        val stackSize = TACZGunPackRuntimeRegistry.getSnapshot().ammos[ammoId]?.stackSize?.coerceAtLeast(1) ?: 1
        val refundStacks = mutableListOf<ItemStack>()
        var remaining = currentAmmo
        while (remaining > 0) {
            val count = minOf(remaining, stackSize)
            val ammoStack = ItemStack(LegacyItems.AMMO, count)
            LegacyItems.AMMO.setAmmoId(ammoStack, ammoId)
            refundStacks += ammoStack
            remaining -= count
        }
        iGun.setCurrentAmmoCount(gunStack, 0)
        return LegacyAmmoRefundResult(refundStacks = refundStacks)
    }
}

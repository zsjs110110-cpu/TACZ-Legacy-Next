package com.tacz.legacy.common.item

import com.tacz.legacy.api.item.attachment.AttachmentType
import com.tacz.legacy.common.resource.TACZRuntimeSnapshot
import com.tacz.legacy.common.resource.TACZSlotAdapterIndexDefinition
import net.minecraft.init.Bootstrap
import net.minecraft.init.Items
import net.minecraft.item.ItemStack
import net.minecraft.nbt.NBTTagCompound
import net.minecraft.util.ResourceLocation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.Test

/**
 * RES-04/G10：槽位适配器（对齐上游 SlotAdapterHelper + CommonSlotAdapterIndex.allowsAttachment）。
 * 发现/匹配为纯快照数据驱动；NBT 用 ItemStack 实测。
 */
class LegacySlotAdapterHelperTest {

    companion object {
        @JvmStatic
        @BeforeClass
        fun setup() {
            Bootstrap.register()
        }

        private val GUN_ID = ResourceLocation("tacz", "ak47")
        private val ADAPTER_ID = ResourceLocation("tacz", "riser_rail_mid")
        private val OTHER_ADAPTER_ID = ResourceLocation("tacz", "riser_rail_high")
        private val SIGHT_ID = ResourceLocation("tacz", "sight_552")
        private val OTHER_SIGHT_ID = ResourceLocation("tacz", "sight_fastfire_rifle")
        private val ADAPTER_TAG = ResourceLocation("tacz", "adapter/rail_mid")
        private val SIGHT_TAG = ResourceLocation("tacz", "scope_sight")

        /** 枪 NBT：让 ItemStack 变成"枪"（item 用纸，ID 由 tag 提供——helper 读 item as? IGun）。 */
        private fun gunStack(): ItemStack = ItemStack(Items.PAPER)

        private fun snapshotWith(
            allowEntries: Set<String>,
            adapterTagContent: Set<String>,
            adapters: Map<ResourceLocation, Pair<String, List<String>>>,
        ): TACZRuntimeSnapshot {
            val indices = adapters.mapValues { (_, value) ->
                TACZSlotAdapterIndexDefinition(
                    name = "tacz.slot_adapter.test.name",
                    display = ResourceLocation("tacz", "some_adapter_display"),
                    data = ResourceLocation("tacz", "some_adapter_data"),
                    slot = value.first,
                    allowedAttachments = value.second,
                )
            }
            return TACZRuntimeSnapshot(
                packs = emptyMap(),
                packInfos = emptyMap(),
                guns = emptyMap(),
                attachments = emptyMap(),
                ammos = emptyMap(),
                blocks = emptyMap(),
                recipes = emptyMap(),
                recipeFilters = emptyMap(),
                attachmentTags = mapOf(ADAPTER_TAG to adapterTagContent, SIGHT_TAG to setOf(SIGHT_ID.toString(), OTHER_SIGHT_ID.toString())),
                allowAttachmentTags = mapOf(GUN_ID to allowEntries),
                gunDisplays = emptyMap(),
                ammoDisplays = emptyMap(),
                attachmentDisplays = emptyMap(),
                blockDisplays = emptyMap(),
                translations = emptyMap(),
                dataScripts = emptyMap(),
                slotAdapterIndices = indices,
                issues = emptyList(),
            )
        }

        /** AKM 形态：允许 #adapter/rail_mid（展开=两个 riser），适配器 riser_rail_mid 允许 #scope_sight。 */
        private fun akmSnapshot(): TACZRuntimeSnapshot = snapshotWith(
            allowEntries = setOf("#tacz:adapter/rail_mid"),
            adapterTagContent = setOf(ADAPTER_ID.toString(), OTHER_ADAPTER_ID.toString()),
            adapters = mapOf(
                ADAPTER_ID to Pair("SCOPE", listOf("#tacz:scope_sight")),
                OTHER_ADAPTER_ID to Pair("SCOPE", listOf(SIGHT_ID.toString())),
            ),
        )
    }

    // ---- NBT ----

    @Test
    fun `set and get slot adapter round-trips per type`() {
        val gun = gunStack()
        assertNull(LegacySlotAdapterHelper.getSlotAdapter(gun, AttachmentType.SCOPE))
        LegacySlotAdapterHelper.setSlotAdapter(gun, AttachmentType.SCOPE, ADAPTER_ID)
        assertEquals(ADAPTER_ID, LegacySlotAdapterHelper.getSlotAdapter(gun, AttachmentType.SCOPE))
        // 不同类型互不干扰
        assertNull(LegacySlotAdapterHelper.getSlotAdapter(gun, AttachmentType.MUZZLE))
    }

    @Test
    fun `removeSlotAdapter cleans up and removes empty compound`() {
        val gun = gunStack()
        LegacySlotAdapterHelper.setSlotAdapter(gun, AttachmentType.SCOPE, ADAPTER_ID)
        LegacySlotAdapterHelper.removeSlotAdapter(gun, AttachmentType.SCOPE)
        assertNull(LegacySlotAdapterHelper.getSlotAdapter(gun, AttachmentType.SCOPE))
        assertFalse(gun.tagCompound!!.hasKey("SlotAdapters"))
    }

    @Test
    fun `invalid stored adapter string parses to null`() {
        val gun = gunStack()
        gun.tagCompound = NBTTagCompound()
        gun.tagCompound!!.setTag("SlotAdapters", NBTTagCompound().apply { setString("SCOPE", "") })
        assertNull(LegacySlotAdapterHelper.getSlotAdapter(gun, AttachmentType.SCOPE))
    }

    // ---- 发现 ----

    @Test
    fun `available adapters expand adapter slash tags filtered by slot type`() {
        val snap = akmSnapshot()
        val available = LegacySlotAdapterHelper.getAvailableSlotAdapters(snap, GUN_ID, AttachmentType.SCOPE)
        assertEquals(2, available.size)
        assertTrue(available.any { it.first == ADAPTER_ID })
        assertTrue(available.any { it.first == OTHER_ADAPTER_ID })
        // MUZZLE 槽位无适配器（两个定义都是 SCOPE）
        assertTrue(LegacySlotAdapterHelper.getAvailableSlotAdapters(snap, GUN_ID, AttachmentType.MUZZLE).isEmpty())
    }

    @Test
    fun `gun without adapter tags has no available adapters`() {
        val snap = snapshotWith(
            allowEntries = setOf("#tacz:scope_sight"),
            adapterTagContent = setOf(ADAPTER_ID.toString()),
            adapters = mapOf(ADAPTER_ID to Pair("SCOPE", emptyList())),
        )
        assertTrue(LegacySlotAdapterHelper.getAvailableSlotAdapters(snap, gunStack(), AttachmentType.SCOPE).isEmpty())
    }

    // ---- 匹配 ----

    @Test
    fun `adapter allowed attachments match via tag and exact id`() {
        val snap = akmSnapshot()
        val definition = snap.slotAdapterIndices[ADAPTER_ID]!!
        // "#tacz:scope_sight" 展开 → sight_552 命中
        assertTrue(LegacySlotAdapterHelper.adapterAllowsAttachment(snap, definition, SIGHT_ID))
        // 同 tag 内的 fastfire 也命中
        assertTrue(LegacySlotAdapterHelper.adapterAllowsAttachment(snap, definition, OTHER_SIGHT_ID))
        // 清单外附件不命中
        assertFalse(LegacySlotAdapterHelper.adapterAllowsAttachment(snap, definition, ResourceLocation("tacz", "sight_acog_ta31")))
    }

    @Test
    fun `effective adapter requires the selected adapter to allow the attachment`() {
        val snap = akmSnapshot()
        // riser_rail_high 只允许精确 sight_552：对 sight_552 生效，对 fastfire 不生效
        assertEquals(OTHER_ADAPTER_ID, LegacySlotAdapterHelper.getEffectiveSlotAdapter(snap, GUN_ID, OTHER_ADAPTER_ID, AttachmentType.SCOPE, SIGHT_ID))
        assertNull(LegacySlotAdapterHelper.getEffectiveSlotAdapter(snap, GUN_ID, OTHER_ADAPTER_ID, AttachmentType.SCOPE, OTHER_SIGHT_ID))
    }

    @Test
    fun `allowsAttachment falls back to direct allow list without adapter`() {
        val snap = akmSnapshot()
        // 无适配器：直装语义（allow 清单只有 adapter/rail_mid，不含 sight → false）
        assertFalse(LegacySlotAdapterHelper.allowsAttachment(snap, GUN_ID, null, AttachmentType.SCOPE, SIGHT_ID))
        // 选中适配器且允许 → true
        assertTrue(LegacySlotAdapterHelper.allowsAttachment(snap, GUN_ID, ADAPTER_ID, AttachmentType.SCOPE, SIGHT_ID))
    }
}

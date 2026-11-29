package com.tacz.legacy.integration.jei.query

import com.tacz.legacy.api.item.attachment.AttachmentType
import net.minecraft.init.Bootstrap
import com.tacz.legacy.common.item.LegacyItems
import net.minecraft.item.ItemStack
import net.minecraft.util.ResourceLocation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.Test

/**
 * S5.1 四向查询数据层：对齐上游 `AttachmentQueryData.create` / `GunAmmoQueryEntry` /
 * `AmmoQueryEntry` 的构建语义（S5.1）。
 */
class LegacyJeiQueryDataTest {

    companion object {
        @JvmStatic
        @BeforeClass
        fun bootstrap() {
            Bootstrap.register()
        }

        private fun stack(label: String): ItemStack =
            ItemStack(LegacyItems.AMMO).also { it.setStackDisplayName(label) }

        /** 带 NBT ammoId 的弹药 stack（buildAmmoQueries 分组靠 IAmmo.getAmmoId(stack) 读 NBT）。 */
        private fun ammoStack(id: ResourceLocation, label: String = "ammo_${id.path}"): ItemStack =
            ItemStack(LegacyItems.AMMO).also {
                LegacyItems.AMMO.setAmmoId(it, id)
                it.setStackDisplayName(label)
            }

        private fun gun(id: String, tabType: String?, sort: Int = 0): QueryGun =
            QueryGun(ResourceLocation("tacz", id), tabType, sort, stack("gun_$id"))

        private fun attachment(id: String, type: AttachmentType, sort: Int = 0): QueryAttachment =
            QueryAttachment(ResourceLocation("tacz", id), type, sort, stack("att_$id"))
    }

    // ==================== buildQueries：基础矩阵与双向视图 ====================

    @Test
    fun `枪视图要求 gunTab 且 compatible，不要求 allowAttachmentType`() {
        // 上游注释原话：The attachment view historically does not require allowAttachmentType.
        val guns = listOf(gun("rifle_a", "rifle"))
        val attachments = listOf(attachment("scope", AttachmentType.SCOPE))
        val data = LegacyJeiQueryDataBuilder.buildQueries(
            guns, attachments,
            compatible = { _, _ -> true },
            allowsType = { _, _ -> false }, // 反向视图被禁
        )
        assertEquals(1, data.attachmentQueries.size)
        assertEquals(0, data.gunAttachmentQueries.size) // reverseEligible=false
        assertEquals(1, data.attachmentQueries[0].allowGunStacks.size)
    }

    @Test
    fun `无 tab 且类型不允许的枪两侧都不出现`() {
        val guns = listOf(gun("weird", null))
        val attachments = listOf(attachment("scope", AttachmentType.SCOPE))
        val data = LegacyJeiQueryDataBuilder.buildQueries(
            guns, attachments,
            compatible = { _, _ -> true },
            allowsType = { _, _ -> false }, // gunTab==null 且 reverseEligible=false → 两侧都跳过
        )
        assertEquals(0, data.attachmentQueries.size)
        assertEquals(0, data.gunAttachmentQueries.size)
        assertEquals(0L, data.compatibilityChecks) // gunTab==null && !reverseEligible 直接跳过
    }

    @Test
    fun `无 tab 但类型允许的枪只进反向视图`() {
        val guns = listOf(gun("weird", null))
        val attachments = listOf(attachment("scope", AttachmentType.SCOPE))
        val data = LegacyJeiQueryDataBuilder.buildQueries(
            guns, attachments,
            compatible = { _, _ -> true },
            allowsType = { _, _ -> true },
        )
        assertEquals(0, data.attachmentQueries.size)
        assertEquals(1, data.gunAttachmentQueries.size)
    }

    @Test
    fun `compatible 不过滤时两侧都为空但 checks 已计`() {
        val guns = listOf(gun("rifle_a", "rifle"))
        val attachments = listOf(attachment("scope", AttachmentType.SCOPE))
        val data = LegacyJeiQueryDataBuilder.buildQueries(
            guns, attachments,
            compatible = { _, _ -> false },
            allowsType = { _, _ -> true },
        )
        assertEquals(0, data.attachmentQueries.size)
        assertEquals(0, data.gunAttachmentQueries.size)
        assertEquals(1L, data.compatibilityChecks)
    }

    @Test
    fun `配件按 sort 加 id 排序后参与矩阵`() {
        val guns = listOf(gun("rifle_a", "rifle"))
        val attachments = listOf(
            attachment("zeta", AttachmentType.SCOPE, sort = 5),
            attachment("alpha", AttachmentType.SCOPE, sort = 5),
            attachment("mid", AttachmentType.SCOPE, sort = 1),
        )
        val data = LegacyJeiQueryDataBuilder.buildQueries(
            guns, attachments,
            compatible = { _, _ -> true },
            allowsType = { _, _ -> true },
        )
        // attachmentQueries 按配件原序输出（上游 attachments 遍历序 = 输入列表序 zeta/alpha/mid）；
        // 反向视图页内顺序=矩阵内层遍历序=sort+id 排序（mid=1 先，同 5 的 alpha 先于 zeta）
        assertEquals(3, data.attachmentQueries.size)
        val firstPageStacks = data.gunAttachmentQueries[0].attachmentStacks
        assertEquals(listOf("att_mid", "att_alpha", "att_zeta"), firstPageStacks.map { it.displayName })
    }

    // ==================== buildQueries：tab 枚举序 / 60 分割 / 54 分页 ====================

    @Test
    fun `枪视图按 tab 枚举序展开成多条 entry`() {
        // GUN_TAB_ORDER = pistol→sniper→rifle→shotgun→smg→rpg→mg→dmr（SUP-10）
        val guns = listOf(
            gun("rifle_a", "rifle"),
            gun("pistol_a", "pistol"),
        )
        val attachments = listOf(attachment("scope", AttachmentType.SCOPE))
        val data = LegacyJeiQueryDataBuilder.buildQueries(
            guns, attachments,
            compatible = { _, _ -> true },
            allowsType = { _, _ -> true },
        )
        assertEquals(2, data.attachmentQueries.size)
        // pistol 在 GUN_TAB_ORDER 中先于 rifle
        assertEquals(1, data.attachmentQueries[0].allowGunStacks.size)
        assertEquals("gun_pistol_a", data.attachmentQueries[0].allowGunStacks[0].displayName)
        assertEquals("gun_rifle_a", data.attachmentQueries[1].allowGunStacks[0].displayName)
    }

    @Test
    fun `tab 枚举序包含上游第八类 dmr`() {
        assertEquals(
            listOf("pistol", "sniper", "rifle", "shotgun", "smg", "rpg", "mg", "dmr"),
            LegacyJeiQueryDataBuilder.GUN_TAB_ORDER,
        )
    }

    @Test
    fun `枪视图超 60 把分割 extra 列表`() {
        val guns = (1..61).map { gun("g%02d".format(it), "rifle") }
        val attachments = listOf(attachment("scope", AttachmentType.SCOPE))
        val data = LegacyJeiQueryDataBuilder.buildQueries(
            guns, attachments,
            compatible = { _, _ -> true },
            allowsType = { _, _ -> true },
        )
        assertEquals(1, data.attachmentQueries.size)
        assertEquals(LegacyJeiQueryDataBuilder.MAX_GUN_SHOW_COUNT, data.attachmentQueries[0].allowGunStacks.size)
        assertEquals(1, data.attachmentQueries[0].extraAllowGunStacks.size)
    }

    @Test
    fun `反向视图 55 个配件分两页`() {
        val guns = listOf(gun("rifle_a", "rifle"))
        val attachments = (1..55).map { attachment("a%02d".format(it), AttachmentType.SCOPE) }
        val data = LegacyJeiQueryDataBuilder.buildQueries(
            guns, attachments,
            compatible = { _, _ -> true },
            allowsType = { _, _ -> true },
        )
        assertEquals(2, data.gunAttachmentQueries.size)
        assertEquals(LegacyJeiQueryDataBuilder.ATTACHMENTS_PER_PAGE, data.gunAttachmentQueries[0].attachmentStacks.size)
        assertEquals(1, data.gunAttachmentQueries[1].attachmentStacks.size)
        assertEquals(1, data.gunAttachmentQueries[0].pageNumber)
        assertEquals(2, data.gunAttachmentQueries[1].pageNumber)
        assertEquals(2, data.gunAttachmentQueries[0].pageCount)
        assertEquals(55, data.gunAttachmentQueries[0].totalAttachmentCount)
    }

    @Test
    fun `反向视图按枪 sort 加 id 序与配件类型枚举序`() {
        val guns = listOf(
            gun("zeta", "rifle", sort = 2),
            gun("alpha", "rifle", sort = 1),
        )
        val attachments = listOf(
            attachment("laser", AttachmentType.LASER),
            attachment("scope", AttachmentType.SCOPE),
        )
        val data = LegacyJeiQueryDataBuilder.buildQueries(
            guns, attachments,
            compatible = { _, _ -> true },
            allowsType = { _, _ -> true },
        )
        // 枪按 sort+id：alpha 先；类型按 AttachmentType.values()：SCOPE 先于 LASER
        assertEquals(4, data.gunAttachmentQueries.size)
        assertEquals("gun_alpha", data.gunAttachmentQueries[0].gunStack.displayName)
        assertEquals(AttachmentType.SCOPE, data.gunAttachmentQueries[0].attachmentType)
        assertEquals(AttachmentType.LASER, data.gunAttachmentQueries[1].attachmentType)
        assertEquals("gun_zeta", data.gunAttachmentQueries[2].gunStack.displayName)
    }

    @Test
    fun `NONE 类型配件不参与 allowsType 白名单`() {
        val guns = listOf(gun("rifle_a", "rifle"))
        val attachments = listOf(attachment("none_att", AttachmentType.NONE))
        val data = LegacyJeiQueryDataBuilder.buildQueries(
            guns, attachments,
            compatible = { _, _ -> true },
            allowsType = { _, _ -> true },
        )
        // NONE 不进 presentTypes → reverseEligible=false → 只剩枪视图（gunTab!=null）
        assertEquals(1, data.attachmentQueries.size)
        assertEquals(0, data.gunAttachmentQueries.size)
    }

    // ==================== buildGunAmmoQueries / buildAmmoQueries ====================

    @Test
    fun `枪弹药查询跳过无弹药与不匹配枪`() {
        val guns = listOf(
            gun("zeta", "rifle", sort = 2),
            gun("no_ammo", "rifle", sort = 1),
            gun("mismatch", "rifle", sort = 3),
        )
        val ammoId = ResourceLocation("tacz", "rifle_ammo")
        val entries = LegacyJeiQueryDataBuilder.buildGunAmmoQueries(
            guns,
            ammoIdOf = { gun ->
                when (gun.id.path) {
                    "no_ammo" -> null // 上游：getAmmoId() == null 跳过
                    "mismatch" -> ResourceLocation("tacz", "other_ammo")
                    else -> ammoId
                }
            },
            ammoStackOf = { id -> ammoStack(id) },
            isAmmoOfGun = { gun, ammo -> ammo.displayName == "ammo_rifle_ammo" }, // other_ammo 不匹配
        )
        // 按 sort+id 序输出：zeta(2) 排在 mismatch(3) 前；no_ammo 跳过；mismatch 复核不过
        assertEquals(1, entries.size)
        assertEquals("gun_zeta", entries[0].gunStack.displayName)
        assertEquals("ammo_rifle_ammo", entries[0].ammoStack.displayName)
    }

    @Test
    fun `弹药视图按 ammoOrder 序分 54 页且双向一致`() {
        val guns = (1..55).map { gun("g%02d".format(it), "rifle") }
        val ammoA = ResourceLocation("tacz", "ammo_a")
        val ammoB = ResourceLocation("tacz", "ammo_b")
        val gunAmmoEntries = LegacyJeiQueryDataBuilder.buildGunAmmoQueries(
            guns,
            ammoIdOf = { gun -> if (gun.id.path.hashCode() % 2 == 0) ammoA else ammoB },
            ammoStackOf = { id -> ammoStack(id) },
            isAmmoOfGun = { _, _ -> true },
        )
        // 55 枪分两向；ammoOrder 决定输出顺序
        val queries = LegacyJeiQueryDataBuilder.buildAmmoQueries(
            gunAmmoEntries,
            ammoOrder = listOf(ammoB, ammoA), // b 在前
            ammoStackOf = { id -> ammoStack(id) },
        )
        // 双向数据源一致：每向总数=gunAmmoEntries 对应数
        val aCount = gunAmmoEntries.count { it.ammoStack.displayName == "ammo_ammo_a" }
        val bCount = gunAmmoEntries.size - aCount
        val firstEntry = queries[0]
        assertEquals("ammo_ammo_b", firstEntry.ammoStack.displayName)
        assertEquals(bCount, firstEntry.totalGunCount)
        // 每向各自分页（54/页）
        val aEntries = queries.filter { it.ammoStack.displayName == "ammo_ammo_a" }
        val expectedAPages = (aCount + LegacyJeiQueryDataBuilder.GUNS_PER_PAGE - 1) / LegacyJeiQueryDataBuilder.GUNS_PER_PAGE
        assertEquals(expectedAPages, aEntries.size)
        assertTrue(aEntries.all { it.gunStacks.size <= LegacyJeiQueryDataBuilder.GUNS_PER_PAGE })
    }

    @Test
    fun `弹药视图跳过无匹配弹药`() {
        val gunAmmoEntries = listOf(
            LegacyGunAmmoQueryEntry(stack("gun_a"), stack("ammo_x")),
        )
        val queries = LegacyJeiQueryDataBuilder.buildAmmoQueries(
            gunAmmoEntries,
            ammoOrder = listOf(ResourceLocation("tacz", "ammo_y")), // 不在数据源
            ammoStackOf = { id -> ammoStack(id) },
        )
        assertEquals(0, queries.size)
    }

    // ==================== 双向一致性总检 ====================

    @Test
    fun `对称兼容矩阵下两向视图枪配件对一致`() {
        val guns = listOf(
            gun("rifle_a", "rifle"),
            gun("pistol_a", "pistol"),
            gun("sniper_a", "sniper"),
        )
        val attachments = listOf(
            attachment("scope", AttachmentType.SCOPE),
            attachment("laser", AttachmentType.LASER),
            attachment("grip", AttachmentType.GRIP),
        )
        // 对称矩阵：id 含 rifle 的枪 ↔ id 含 scope 的配件兼容，以此类推不做限制，全兼容
        val data = LegacyJeiQueryDataBuilder.buildQueries(
            guns, attachments,
            compatible = { _, _ -> true },
            allowsType = { _, _ -> true },
        )
        // 枪视图对数（attachment × tab 组合）与反向视图（gun × type 页）覆盖同一批 stack
        val pairsFromGunView = buildSet {
            for (query in data.attachmentQueries) {
                val att = query.attachmentStack.displayName
                for (gunStack in query.allowGunStacks + query.extraAllowGunStacks) {
                    add(att to gunStack.displayName)
                }
            }
        }
        val pairsFromReverse = buildSet {
            for (query in data.gunAttachmentQueries) {
                val gun = query.gunStack.displayName
                for (attStack in query.attachmentStacks) {
                    add(attStack.displayName to gun)
                }
            }
        }
        // 枪视图按 tab 分组（同枪可能多 entry），反向按类型分页；并集一致
        assertEquals(pairsFromGunView, pairsFromReverse)
        assertEquals(9, pairsFromGunView.size) // 3 枪 × 3 配件全兼容
    }
}

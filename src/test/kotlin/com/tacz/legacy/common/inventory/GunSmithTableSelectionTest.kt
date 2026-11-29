package com.tacz.legacy.common.inventory

import com.tacz.legacy.api.DefaultAssets
import com.tacz.legacy.api.gunsmith.GunSmithRecipes
import com.tacz.legacy.common.application.gunsmith.LegacyGunSmithingRuntime
import com.tacz.legacy.common.item.LegacyBlockItem
import com.tacz.legacy.common.item.LegacyItems
import com.tacz.legacy.common.resource.DefaultGunPackExporter
import com.tacz.legacy.common.resource.TACZGunPackRuntimeRegistry
import com.tacz.legacy.integration.jei.GunSmithJeiWorkbenches
import net.minecraft.init.Bootstrap
import net.minecraft.item.ItemStack
import net.minecraft.util.ResourceLocation
import org.junit.AfterClass
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * S5.2：工作台配方选中请求（JEI transfer 消费链的服务端部分）。
 *
 * `canSelectRecipeForBlock` 直接复用 isVisibleForWorkbench（tab 分组 + recipe filter），
 * 所以"工作台界面里看得见的配方"与"transfer 可以选中的配方"严格同源。
 * request/consume 的排队语义由工作台界面在活环境验收覆盖（Container 构造需要 World）。
 */
class GunSmithTableSelectionTest {

    companion object {
        @BeforeClass
        @JvmStatic
        fun setUp() {
            Bootstrap.register()
        }

        @AfterClass
        @JvmStatic
        fun tearDown() {
            TACZGunPackRuntimeRegistry.clearForTests()
        }

        /** "ns:path" 字符串 → ResourceLocation（配方 view 的 id/group 都是 toString 形态）。 */
        internal fun toId(raw: String): ResourceLocation {
            val ns = raw.substringBefore(':', "tacz")
            val path = if (raw.contains(':')) raw.substringAfter(':') else raw
            return ResourceLocation(ns, path)
        }
    }

    private fun withDefaultPack(block: (File) -> Unit) {
        val gameDir = Files.createTempDirectory("tacz-gunsmith-selection").toFile()
        try {
            TACZGunPackRuntimeRegistry.clearForTests()
            GunSmithRecipes.clearChanges()
            DefaultGunPackExporter.exportIfNeeded(gameDir)
            block(gameDir)
        } finally {
            GunSmithRecipes.clearChanges()
            TACZGunPackRuntimeRegistry.clearForTests()
            gameDir.deleteRecursively()
        }
    }

    private fun visibleOnDefaultWorkbench() = LegacyGunSmithingRuntime.visibleRecipes(
        blockId = DefaultAssets.DEFAULT_BLOCK_ID,
        selectedTab = null,
        selectedNamespaces = emptySet(),
        searchText = "",
        heldStack = ItemStack.EMPTY,
        byHandOnly = false,
    )

    @Test
    fun `工作台可见的配方全部可以选中`() {
        withDefaultPack {
            val visible = visibleOnDefaultWorkbench()
            assertTrue("默认包应解析出配方", visible.isNotEmpty())
            visible.take(50).forEach { recipe ->
                assertTrue(
                    "界面可见的配方应可被 transfer 选中: ${recipe.id}",
                    GunSmithTableContainer.canSelectRecipeForBlock(DefaultAssets.DEFAULT_BLOCK_ID, recipe.id),
                )
            }
        }
    }

    @Test
    fun `不存在的配方不可选中`() {
        withDefaultPack {
            assertFalse(
                "乱配方 id 不可选",
                GunSmithTableContainer.canSelectRecipeForBlock(
                    DefaultAssets.DEFAULT_BLOCK_ID,
                    ResourceLocation("tacz", "no_such_recipe"),
                ),
            )
        }
    }

    @Test
    fun jeiUsesTheSameBlockIdAsTheTableOnTheDefaultPack() {
        withDefaultPack {
            val snapshot = TACZGunPackRuntimeRegistry.getSnapshot()
            val gunTable = DefaultAssets.DEFAULT_BLOCK_ID
            val attachmentTable = ResourceLocation("tacz", "attachment_workbench")
            val ammoTable = ResourceLocation("tacz", "ammo_workbench")
            val svd = ResourceLocation("tacz", "gun/svd")
            val acog = ResourceLocation("tacz", "attachments/scope_acog_ta31")
            val catalysts = GunSmithJeiWorkbenches.catalystsByBlockId(snapshot)

            assertEquals(setOf(gunTable, attachmentTable, ammoTable), catalysts.keys)
            val attachmentStack = catalysts.getValue(attachmentTable).single()
            assertEquals(LegacyItems.WORKBENCH_C, attachmentStack.item)
            assertEquals(attachmentTable.toString(), attachmentStack.tagCompound?.getString("BlockId"))
            for ((id, stacks) in catalysts) {
                for (stack in stacks) assertEquals(id, (stack.item as LegacyBlockItem).getBlockId(stack))
            }
            assertTrue(catalysts.getValue(gunTable).any { it.item === LegacyItems.WORKBENCH_B })
            assertTrue(svd in GunSmithJeiWorkbenches.visibleRecipeIds(gunTable, snapshot))
            val attachmentRecipes = GunSmithJeiWorkbenches.visibleRecipeIds(attachmentTable, snapshot)
            assertFalse(svd in attachmentRecipes)
            assertTrue(acog in attachmentRecipes)
            assertTrue(ResourceLocation("tacz", "ammo/12g") in GunSmithJeiWorkbenches.visibleRecipeIds(ammoTable, snapshot))
        }
    }

    @Test
    fun jeiKeepsSeparateBlockIdsWhenTwoWorkbenchesShareAShell() {
        withDefaultPack {
            val snapshot = TACZGunPackRuntimeRegistry.getSnapshot()
            val attachmentTable = ResourceLocation("tacz", "attachment_workbench")
            val customTable = ResourceLocation("demo", "gun_table")
            val gunBlock = snapshot.blocks.getValue(DefaultAssets.DEFAULT_BLOCK_ID)
            val customBlock = gunBlock.copy(id = customTable, index = gunBlock.index.copy(id = LegacyItems.WORKBENCH_C.registryName!!))
            val modified = snapshot.copy(blocks = snapshot.blocks + (customTable to customBlock))
            val catalysts = GunSmithJeiWorkbenches.catalystsByBlockId(modified)
            val svd = ResourceLocation("tacz", "gun/svd")

            val first = catalysts.getValue(attachmentTable).single()
            val second = catalysts.getValue(customTable).single()
            assertEquals(LegacyItems.WORKBENCH_C, first.item)
            assertEquals(first.item, second.item)
            assertFalse(ItemStack.areItemStackTagsEqual(first, second))
            assertFalse(svd in GunSmithJeiWorkbenches.visibleRecipeIds(attachmentTable, modified))
            assertTrue(svd in GunSmithJeiWorkbenches.visibleRecipeIds(customTable, modified))
        }
    }

    @Test
    fun jeiUsesFreshRecipeDataOnReloadWithoutSwitchingWorkbench() {
        withDefaultPack { gameDir ->
            val gunTable = DefaultAssets.DEFAULT_BLOCK_ID
            val attachmentTable = ResourceLocation("tacz", "attachment_workbench")
            val svd = ResourceLocation("tacz", "gun/svd")
            val packDirectory = TACZGunPackRuntimeRegistry.getSnapshot().packs.values.single().sourceFile
            val recipe = File(packDirectory, "data/tacz/recipes/gun/svd.json")
            val original = recipe.readText()

            fun checkAmount(amount: Int) {
                val snapshot = TACZGunPackRuntimeRegistry.getSnapshot()
                assertEquals(amount, GunSmithRecipes.get(svd.toString())!!.materials.first().count)
                assertTrue(svd in GunSmithJeiWorkbenches.visibleRecipeIds(gunTable, snapshot))
                assertFalse(svd in GunSmithJeiWorkbenches.visibleRecipeIds(attachmentTable, snapshot))
            }

            checkAmount(98)
            recipe.writeText(original.replace(Regex("98(?=\\s*})"), "37"))
            TACZGunPackRuntimeRegistry.reload(gameDir)
            checkAmount(37)
            recipe.writeText(original)
            TACZGunPackRuntimeRegistry.reload(gameDir)
            checkAmount(98)
        }
    }

    @Test
    fun `配方的 id 字符串与 ResourceLocation 往返无损`() {
        // transfer 排队（ResourceLocation）与界面消费（ResourceLocation）用同一命名；
        // view.id（String，JEI 公开层）与 runtime id 的 toString 严格一致。
        withDefaultPack {
            val view = GunSmithRecipes.all().first()
            assertEquals(view.id, toId(view.id).toString())
            assertEquals(view.group, toId(view.group).toString())
            assertTrue(
                "view 层配方与 runtime 层同一 id 语义",
                GunSmithTableContainer.canSelectRecipeForBlock(DefaultAssets.DEFAULT_BLOCK_ID, toId(view.id)) ==
                    LegacyGunSmithingRuntime.isVisibleForWorkbench(
                        LegacyGunSmithingRuntime.recipes()[toId(view.id)]!!,
                        DefaultAssets.DEFAULT_BLOCK_ID,
                    ),
            )
        }
    }
}

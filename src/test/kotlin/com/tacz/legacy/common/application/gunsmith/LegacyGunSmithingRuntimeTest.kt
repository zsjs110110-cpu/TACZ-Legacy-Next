package com.tacz.legacy.common.application.gunsmith

import com.tacz.legacy.api.item.IGun
import com.tacz.legacy.api.item.attachment.AttachmentType
import com.tacz.legacy.common.item.LegacyItems
import com.tacz.legacy.common.resource.DefaultGunPackExporter
import com.tacz.legacy.common.resource.TACZGunPackRuntimeRegistry
import net.minecraft.init.Bootstrap
import net.minecraft.item.ItemStack
import net.minecraft.util.ResourceLocation
import org.junit.AfterClass
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.Test
import java.io.File
import java.io.FileOutputStream
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class LegacyGunSmithingRuntimeTest {
    companion object {
        @JvmStatic
        @BeforeClass
        fun setup() {
            Bootstrap.register()
        }

        @JvmStatic
        @AfterClass
        fun tearDown() {
            TACZGunPackRuntimeRegistry.clearForTests()
        }
    }

    @Test
    fun `default pack recipes parse tag materials and gun result groups`() {
        withDefaultPackSnapshot {
            val recipe = LegacyGunSmithingRuntime.recipes().values.firstOrNull { parsed ->
                val gun = parsed.result.item as? IGun ?: return@firstOrNull false
                gun.getGunId(parsed.result) == ResourceLocation("tacz", "ak47")
            }
            assertNotNull(recipe)
            recipe!!
            assertEquals(ResourceLocation("tacz", "rifle"), recipe.group)
            assertEquals(3, recipe.materials.size)
            // 与主代码一致显式调用 public 方法 getMatchingStacks()；属性语法 .matchingStacks 会被
            // 解析为对 private 字段的 getfield，没装 JEI（AT 不生效）时会 IllegalAccessError
            assertTrue(recipe.materials.all { it.ingredient.getMatchingStacks().isNotEmpty() })
            assertTrue(recipe.materials[0].ingredient.getMatchingStacks().any { stack -> stack.item == net.minecraft.init.Items.IRON_INGOT })
        }
    }

    @Test
    fun `gun recipe attachments fall back to direct attachment slots when allow tags are absent`() {
      withCustomSnapshot(includeAllowTags = false) {
            val recipes = LegacyGunSmithingRuntime.recipes()
            val rifleRecipe = recipes.values.first { parsed ->
                val gun = parsed.result.item as? IGun ?: return@first false
                gun.getGunId(parsed.result) == ResourceLocation("demo", "test_rifle")
            }
            assertEquals(ResourceLocation("tacz", "rifle"), rifleRecipe.group)
            assertEquals(
                ResourceLocation("demo", "test_scope"),
                LegacyItems.MODERN_KINETIC_GUN.getAttachmentId(rifleRecipe.result, AttachmentType.SCOPE),
            )
            assertTrue(rifleRecipe.result.tagCompound?.hasKey("AttachmentSCOPE") == true)
      }
    }

    @Test
    fun `by-hand filters use real ammo and attachment compatibility`() {
      withCustomSnapshot(includeAllowTags = true) {
            val heldGun = ItemStack(LegacyItems.MODERN_KINETIC_GUN)
            LegacyItems.MODERN_KINETIC_GUN.setGunId(heldGun, ResourceLocation("demo", "test_rifle"))
            val visible = LegacyGunSmithingRuntime.visibleRecipes(
                blockId = ResourceLocation("demo", "demo_table"),
                selectedTab = null,
                selectedNamespaces = emptySet(),
                searchText = "",
                heldStack = heldGun,
                byHandOnly = true,
            )
            assertTrue(visible.any { it.result.item == LegacyItems.ATTACHMENT })
            assertTrue(visible.any { it.result.item == LegacyItems.AMMO })
            assertFalse(visible.any { it.result.item == LegacyItems.MODERN_KINETIC_GUN })
        }
    }

    @Test
    fun `plan output batches splits by min of max stack size and 127`() {
        // 对齐上游 GunSmithTableMenu#quickMoveStack：stackLimit = min(maxStackSize, 127)，
        // while+split 分批——实体包/NBT 里物品数量是 byte，单批 >127 溢出
        val bigResult = ItemStack(net.minecraft.init.Items.DIAMOND, 200)
        val batches = LegacyGunSmithingRuntime.planOutputBatches(bigResult)
        assertEquals(listOf(64, 64, 64, 8), batches.map { it.count })
        // 原始 result 栈不被批处理消耗（craft 返回给 GUI 的仍是完整输出）
        assertEquals(200, bigResult.count)

        // maxStackSize > 127 的物品封顶 127：200 → 127 + 73
        val bigStackItem = net.minecraft.item.Item().setMaxStackSize(128)
        val capped = LegacyGunSmithingRuntime.planOutputBatches(ItemStack(bigStackItem, 200))
        assertEquals(listOf(127, 73), capped.map { it.count })

        // 单件结果一批
        val single = LegacyGunSmithingRuntime.planOutputBatches(ItemStack(net.minecraft.init.Items.DIAMOND, 1))
        assertEquals(listOf(1), single.map { it.count })

        // 不可堆叠（maxStackSize=1）的 200 个 → 200 批、每批 1
        val unstackable = net.minecraft.item.Item().setMaxStackSize(1)
        val many = LegacyGunSmithingRuntime.planOutputBatches(ItemStack(unstackable, 200))
        assertEquals(200, many.size)
        assertTrue(many.all { it.count == 1 })
    }

    private fun withDefaultPackSnapshot(block: () -> Unit) {
        val gameDir = Files.createTempDirectory("tacz-gunsmith-default").toFile()
        try {
            TACZGunPackRuntimeRegistry.clearForTests()
            DefaultGunPackExporter.exportIfNeeded(gameDir)
            TACZGunPackRuntimeRegistry.getSnapshot()
            block()
        } finally {
            TACZGunPackRuntimeRegistry.clearForTests()
            gameDir.deleteRecursively()
        }
    }

    private fun withCustomSnapshot(includeAllowTags: Boolean, block: () -> Unit) {
        val gameDir = Files.createTempDirectory("tacz-gunsmith-custom").toFile()
        try {
            TACZGunPackRuntimeRegistry.clearForTests()
            val root = File(gameDir, "tacz").apply { mkdirs() }
        createGunsmithDemoPack(File(root, "gunsmith_demo.zip"), includeAllowTags)
            TACZGunPackRuntimeRegistry.reload(gameDir)
            block()
        } finally {
            TACZGunPackRuntimeRegistry.clearForTests()
            gameDir.deleteRecursively()
        }
    }

    private fun createGunsmithDemoPack(target: File, includeAllowTags: Boolean) {
        FileOutputStream(target).use { output ->
            ZipOutputStream(output).use { zip ->
                writeEntry(zip, "gunpack.meta.json", """
                    {
                      "namespace": "demo"
                    }
                """.trimIndent())
                writeEntry(zip, "assets/demo/gunpack_info.json", """
                    {
                      "name": "demo.pack.name",
                      "desc": "demo.pack.desc",
                      "version": "1.0.0",
                      "license": "MIT",
                      "authors": ["Copilot"],
                      "date": "2026-03-06"
                    }
                """.trimIndent())
                writeEntry(zip, "assets/demo/lang/en_us.json", """
                    {
                      "demo.pack.name": "Demo Pack",
                      "demo.pack.desc": "Demo gunsmith pack",
                      "demo.gun.test_rifle.name": "Demo Rifle",
                      "demo.attachment.test_scope.name": "Demo Scope",
                      "demo.ammo.test_round.name": "Demo Round",
                      "demo.block.demo_table.name": "Demo Table",
                      "demo.tab.rifle": "Rifle",
                      "demo.tab.scope": "Scope",
                      "demo.tab.ammo": "Ammo"
                    }
                """.trimIndent())
                writeEntry(zip, "data/demo/index/guns/test_rifle.json", """
                    {
                      "name": "demo.gun.test_rifle.name",
                      "data": "demo:test_rifle_data",
                      "type": "rifle",
                      "item_type": "modern_kinetic"
                    }
                """.trimIndent())
                writeEntry(zip, "data/demo/data/guns/test_rifle_data.json", """
                    {
                      "ammo": "demo:test_round",
                      "fire_mode": ["auto"],
                      "ammo_amount": 30,
                      "rpm": 600,
                      "aim_time": 0.15,
                      "allow_attachment_types": ["scope"]
                    }
                """.trimIndent())
                writeEntry(zip, "data/demo/index/attachments/test_scope.json", """
                    {
                      "name": "demo.attachment.test_scope.name",
                      "data": "demo:test_scope_data",
                      "type": "scope"
                    }
                """.trimIndent())
                writeEntry(zip, "data/demo/data/attachments/test_scope_data.json", "{}")
                writeEntry(zip, "data/demo/index/ammo/test_round.json", """
                    {
                      "name": "demo.ammo.test_round.name",
                      "stack_size": 16
                    }
                """.trimIndent())
                writeEntry(zip, "data/demo/index/blocks/demo_table.json", """
                    {
                      "name": "demo.block.demo_table.name",
                      "data": "demo:demo_table_data",
                      "id": "tacz:gun_smith_table"
                    }
                """.trimIndent())
                writeEntry(zip, "data/demo/data/blocks/demo_table_data.json", """
                    {
                      "filter": "demo:default",
                      "tabs": [
                        {
                          "id": "tacz:rifle",
                          "name": "demo.tab.rifle",
                          "icon": {
                            "item": "tacz:modern_kinetic_gun",
                            "nbt": {
                              "GunId": "demo:test_rifle"
                            }
                          }
                        },
                        {
                          "id": "tacz:scope",
                          "name": "demo.tab.scope",
                          "icon": {
                            "item": "tacz:attachment",
                            "nbt": {
                              "AttachmentId": "demo:test_scope"
                            }
                          }
                        },
                        {
                          "id": "tacz:ammo",
                          "name": "demo.tab.ammo",
                          "icon": {
                            "item": "tacz:ammo",
                            "nbt": {
                              "AmmoId": "demo:test_round"
                            }
                          }
                        }
                      ]
                    }
                """.trimIndent())
                writeEntry(zip, "data/demo/recipe_filters/default.json", """
                    {
                      "whitelist": [],
                      "blacklist": []
                    }
                """.trimIndent())
                writeEntry(zip, "data/demo/recipes/craft_scope.json", """
                    {
                      "type": "tacz:gun_smith_table_crafting",
                      "materials": [
                        {
                          "item": {
                            "item": "minecraft:stick"
                          },
                          "count": 2
                        }
                      ],
                      "result": {
                        "type": "attachment",
                        "id": "demo:test_scope"
                      }
                    }
                """.trimIndent())
                writeEntry(zip, "data/demo/recipes/craft_rifle.json", """
                    {
                      "type": "tacz:gun_smith_table_crafting",
                      "materials": [
                        {
                          "item": {
                            "item": "minecraft:stick"
                          },
                          "count": 4
                        }
                      ],
                      "result": {
                        "type": "gun",
                        "id": "demo:test_rifle",
                        "attachments": {
                          "scope": "demo:test_scope"
                        }
                      }
                    }
                """.trimIndent())
                writeEntry(zip, "data/demo/recipes/craft_ammo.json", """
                    {
                      "type": "tacz:gun_smith_table_crafting",
                      "materials": [
                        {
                          "item": {
                            "tag": "forge:ingots/iron"
                          },
                          "count": 1
                        }
                      ],
                      "result": {
                        "type": "ammo",
                        "id": "demo:test_round"
                      }
                    }
                """.trimIndent())
                    if (includeAllowTags) {
                      writeEntry(zip, "data/demo/tacz_tags/allow_attachments/test_rifle.json", """
                        ["demo:test_scope"]
                      """.trimIndent())
                    }
            }
        }
    }

    private fun writeEntry(zip: ZipOutputStream, path: String, content: String) {
        zip.putNextEntry(ZipEntry(path))
        zip.write(content.toByteArray(StandardCharsets.UTF_8))
        zip.closeEntry()
    }
}

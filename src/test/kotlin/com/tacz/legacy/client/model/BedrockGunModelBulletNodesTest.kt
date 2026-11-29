package com.tacz.legacy.client.model

import com.google.gson.GsonBuilder
import com.tacz.legacy.client.model.bedrock.BedrockPart
import com.tacz.legacy.client.model.bedrock.ModelRendererWrapper
import com.tacz.legacy.client.resource.pojo.model.BedrockModelPOJO
import com.tacz.legacy.client.resource.pojo.model.BedrockVersion
import com.tacz.legacy.client.resource.pojo.model.CubesItem
import com.tacz.legacy.common.item.ModernKineticGunItem
import net.minecraft.init.Bootstrap
import net.minecraft.item.ItemStack
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.Test

/**
 * S3.2（对齐上游 BedrockGunModel 的 BULLET_IN_BARREL/BULLET_IN_MAG/BULLET_CHAIN）：
 * 三个子弹节点的 functional renderer 注册与可见性联动——膛内子弹按 hasBulletInBarrel，
 * 弹匣/弹链按 getCurrentAmmoCount > 0，非枪物品保持默认可见。
 */
class BedrockGunModelBulletNodesTest {

    private val modelGson = GsonBuilder()
        .registerTypeAdapter(CubesItem::class.java, CubesItem.Deserializer())
        .create()

    private fun newModel(): BedrockGunModel {
        val json = """
        {
          "format_version": "1.12.0",
          "minecraft:geometry": [
            {
              "description": {
                "identifier": "geometry.test_bullet_gun",
                "texture_width": 64,
                "texture_height": 64,
                "visible_bounds_width": 2.0,
                "visible_bounds_height": 1.5,
                "visible_bounds_offset": [0.0, 0.25, 0.0]
              },
              "bones": [
                { "name": "root", "pivot": [0, 0, 0] },
                { "name": "bullet_in_barrel", "parent": "root", "pivot": [0, 1, 0],
                  "cubes": [ { "origin": [-1, 1, -1], "size": [2, 2, 2], "uv": [0, 0] } ] },
                { "name": "bullet_in_mag", "parent": "root", "pivot": [0, 2, 0],
                  "cubes": [ { "origin": [-1, 2, -1], "size": [2, 2, 2], "uv": [8, 0] } ] },
                { "name": "bullet_chain", "parent": "root", "pivot": [0, 3, 0],
                  "cubes": [ { "origin": [-1, 3, -1], "size": [2, 2, 2], "uv": [16, 0] } ] }
              ]
            }
          ]
        }
        """.trimIndent()
        val pojo = modelGson.fromJson(json, BedrockModelPOJO::class.java)
        return BedrockGunModel(pojo, BedrockVersion.NEW)
    }

    private fun functionalPartOf(model: BedrockGunModel, nodeName: String): FunctionalBedrockPart {
        val mapField = com.tacz.legacy.client.model.bedrock.BedrockModel::class.java.getDeclaredField("modelMap")
        mapField.isAccessible = true
        @Suppress("UNCHECKED_CAST")
        val map = mapField.get(model) as Map<String, ModelRendererWrapper>
        val wrapper = map[nodeName]
        assertNotNull("模型应包含节点 $nodeName", wrapper)
        val part = wrapper!!.modelRenderer
        assertTrue("$nodeName 应是 FunctionalBedrockPart", part is FunctionalBedrockPart)
        return part as FunctionalBedrockPart
    }

    private fun setCurrentGunItem(model: BedrockGunModel, stack: ItemStack) {
        val field = BedrockGunModel::class.java.getDeclaredField("currentGunItem")
        field.isAccessible = true
        field.set(model, stack)
    }

    /** 触发一次该节点的 functional renderer（渲染前每帧调用），返回渲染器返回值。 */
    private fun applyRenderer(model: BedrockGunModel, nodeName: String): Any? {
        val part = functionalPartOf(model, nodeName)
        return part.functionalRenderer?.apply(part as BedrockPart)
    }

    private fun visibleOf(model: BedrockGunModel, nodeName: String): Boolean =
        (functionalPartOf(model, nodeName) as BedrockPart).visible

    @Test
    fun `bullet nodes follow ammo state`() {
        val model = newModel()
        val gunItem = ModernKineticGunItem()
        val stack = ItemStack(gunItem)

        // 空枪：膛内无弹、弹匣 0 —— 三个子弹节点全部隐藏
        gunItem.setBulletInBarrel(stack, false)
        gunItem.setCurrentAmmoCount(stack, 0)
        setCurrentGunItem(model, stack)
        listOf("bullet_in_barrel", "bullet_in_mag", "bullet_chain").forEach { node ->
            assertNull("$node 可见性渲染器应返回 null（不替换渲染）", applyRenderer(model, node))
            assertFalse("空枪时 $node 应隐藏", visibleOf(model, node))
        }

        // 装填后：膛内有弹、弹匣 5 —— 三个节点全部显示
        gunItem.setBulletInBarrel(stack, true)
        gunItem.setCurrentAmmoCount(stack, 5)
        setCurrentGunItem(model, stack)
        listOf("bullet_in_barrel", "bullet_in_mag", "bullet_chain").forEach { node ->
            applyRenderer(model, node)
            assertTrue("有弹时 $node 应显示", visibleOf(model, node))
        }

        // 闭膛待机枪打空弹匣但膛内留弹：膛内子弹仍显示，弹匣/弹链隐藏
        gunItem.setBulletInBarrel(stack, true)
        gunItem.setCurrentAmmoCount(stack, 0)
        setCurrentGunItem(model, stack)
        applyRenderer(model, "bullet_in_barrel")
        applyRenderer(model, "bullet_in_mag")
        applyRenderer(model, "bullet_chain")
        assertTrue("膛内有弹时 bullet_in_barrel 应显示", visibleOf(model, "bullet_in_barrel"))
        assertFalse("弹匣打空时 bullet_in_mag 应隐藏", visibleOf(model, "bullet_in_mag"))
        assertFalse("弹匣打空时 bullet_chain 应隐藏", visibleOf(model, "bullet_chain"))
    }

    @Test
    fun `bullet nodes keep default visibility for non gun items`() {
        val model = newModel()
        // 非枪物品（钻石）：IGun.getIGunOrNull 返回 null，渲染器不动 visible
        setCurrentGunItem(model, ItemStack(net.minecraft.init.Items.DIAMOND))
        listOf("bullet_in_barrel", "bullet_in_mag", "bullet_chain").forEach { node ->
            val before = visibleOf(model, node)
            applyRenderer(model, node)
            assertEquals("非枪物品不应改变 $node 可见性", before, visibleOf(model, node))
        }
    }

    companion object {
        @JvmStatic
        @BeforeClass
        fun setup() {
            Bootstrap.register()
        }
    }

    @Test
    fun `text show context flag defaults to false and toggles per render pass`() {
        // CL21：TextShow 只在第一人称手持上下文绘制，渲染入口负责置位/复位。
        val model = newModel()
        assertFalse(model.isFirstPersonHand)
        model.setFirstPersonHand(true)
        assertTrue(model.isFirstPersonHand)
        model.setFirstPersonHand(false)
        assertFalse(model.isFirstPersonHand)
    }
}

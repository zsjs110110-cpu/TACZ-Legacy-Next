package com.tacz.legacy.client.resource.pojo.display.gun

import com.google.gson.GsonBuilder
import com.google.gson.JsonParser
import com.google.gson.annotations.SerializedName
import com.tacz.legacy.client.resource.serialize.Vector3fSerializer
import net.minecraft.util.ResourceLocation
import org.joml.Vector3f
import org.junit.Assert.assertNotNull
import org.junit.Test

/**
 * RES-07 回归：整份 display 因某个脏字段解析失败时，逐字段回退必须保留
 * 渲染必需字段（model/texture），否则会误判“缺字段”把整把枪的 display 丢掉。
 */
class GunDisplayKeyWiseFallbackTest {

    private val gson = GsonBuilder()
        .registerTypeAdapter(ResourceLocation::class.java,
            com.google.gson.JsonDeserializer<ResourceLocation> { json, _, _ -> ResourceLocation(json.asString) })
        .registerTypeAdapter(Vector3f::class.java, Vector3fSerializer())
        .create()

    @Test
    fun `per-key fallback keeps model and texture when another field is malformed`() {
        val raw = JsonParser().parse(
            """
            {
              "model": "tacz:gun/ak47_geo",
              "texture": "tacz:gun/uv/ak47",
              "iron_zoom": "abc"
            }
            """.trimIndent()
        ).asJsonObject

        val display = GunDisplay()
        GunDisplay::class.java.declaredFields.forEach { field ->
            val key = field.getAnnotation(SerializedName::class.java)?.value ?: field.name
            val element = raw.get(key) ?: return@forEach
            try {
                // 与生产代码一致：显式 <Any?> 避免调用点强转成 Void。
                val parsed = gson.fromJson<Any?>(element, field.genericType) ?: return@forEach
                field.isAccessible = true
                field.set(display, parsed)
            } catch (ignored: Exception) {
            }
        }
        assertNotNull("model must survive per-key fallback", display.modelLocation)
        assertNotNull("texture must survive per-key fallback", display.modelTexture)
    }
}

package com.tacz.legacy.client.resource.pojo.display.attachment

import com.google.gson.GsonBuilder
import com.google.gson.JsonParser
import com.google.gson.stream.JsonReader
import net.minecraft.util.ResourceLocation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.StringReader

/**
 * B5 镜头 pass capture 链深查：按运行时同款链路重放 scope_amg_10 display 的解析。
 *
 * 运行时链路（TACZClientAssetManager.parseAttachmentDisplayDefinitions）：
 *   文本 --TACZJson(lenient JsonReader+JsonParser)--> JsonObject(def.raw)
 *     --DISPLAY_GSON.fromJson(JsonObject, AttachmentDisplay)--> POJO
 *   与既有 AttachmentDisplayParsingTest 的差异：那里直接 fromJson(String)，
 *   这里先构造 raw 树再走 **fromJson(JsonElement) 树解析路径**（运行时实际路径），
 *   并使用真实默认包文件（含 // 注释、scope_lens、sounds 字符串形式等）。
 */
class ScopeAmg10DisplayRuntimeReplayTest {

    /** 与 TACZClientAssetManager.DISPLAY_GSON 同款配置（private val 不可直读，逐项复刻）。 */
    private val displayGson = GsonBuilder()
        .registerTypeAdapter(ResourceLocation::class.java,
            com.google.gson.JsonDeserializer<ResourceLocation> { json, _, _ -> ResourceLocation(json.asString) })
        .create()

    private fun loadDisplayText(): String {
        val stream = javaClass.getResourceAsStream(
            "/assets/tacz/custom/tacz_default_gun/assets/tacz/display/attachments/scope_amg_10_display.json"
        )
        assertNotNull("默认包 scope_amg_10_display.json 必须在测试 classpath 上（main resources）", stream)
        return stream!!.bufferedReader(Charsets.UTF_8).readText()
    }

    /** 与 TACZJson.parseElement 同款：lenient JsonReader + JsonParser（注释剥离）。 */
    private fun parseToTree(text: String): com.google.gson.JsonElement {
        val reader = JsonReader(StringReader(text))
        reader.isLenient = true
        return JsonParser().parse(reader)
    }

    @Test
    fun `raw tree keeps model texture zoom after comment stripping`() {
        val raw = parseToTree(loadDisplayText()).asJsonObject
        assertEquals("tacz:attachment/scope_amg_10_geo", raw.get("model").asString)
        assertEquals("tacz:attachment/uv/scope_amg_10", raw.get("texture").asString)
        assertEquals("tacz:attachment/slot/scope_amg_10", raw.get("slot").asString)
        assertEquals(7.25, raw.getAsJsonArray("zoom")[0].asDouble, 0.0001)
        assertEquals("NORMAL", raw.getAsJsonObject("scope_lens").get("vision_mode").asString)
        assertEquals("#D8A376", raw.getAsJsonObject("scope_lens").get("tint").asString)
        // sounds 是字符串形式（S3.4 兼容旧写法）
        assertEquals("tacz:attachments/scope_general_c", raw.getAsJsonObject("sounds").get("install").asString)
    }

    @Test
    fun `runtime tree parse fills model and texture`() {
        val raw = parseToTree(loadDisplayText()).asJsonObject
        val display = displayGson.fromJson(raw, AttachmentDisplay::class.java)
        assertNotNull(display)
        assertNotNull("树解析必须填充 model", display.model)
        assertNotNull("树解析必须填充 texture", display.texture)
        assertEquals(ResourceLocation("tacz", "attachment/scope_amg_10_geo"), display.model)
        display.init()
        assertEquals(ResourceLocation("tacz", "textures/attachment/uv/scope_amg_10.png"), display.texture)
        assertTrue(display.isScope)
        assertTrue(display.isSight)
        assertNotNull(display.scopeLens)
        assertEquals("NORMAL", display.scopeLens.visionMode.name)
    }

    @Test
    fun `string parse of the same file matches tree parse`() {
        val text = loadDisplayText()
        val fromString = displayGson.fromJson(text, AttachmentDisplay::class.java)
        val fromTree = displayGson.fromJson(parseToTree(text).asJsonObject, AttachmentDisplay::class.java)
        fromString.init()
        fromTree.init()
        assertEquals(fromString.model, fromTree.model)
        assertEquals(fromString.texture, fromTree.texture)
        assertNotNull(fromString.model)
        assertNotNull(fromString.texture)
    }

    @Test
    fun `all default pack attachment displays with model and texture parse non-null`() {
        // 全默认包回归：缺 model/texture 的 28 个 display（弹药改装/扩容/OEM）是合法缺省；
        // 其余 102 个必须解析出 model+texture，否则 renderAttachment 的 model/texture 早退会全网生效。
        val expectedMissing = setOf(
            "ammo_mod_fmj_display.json", "ammo_mod_he_display.json", "ammo_mod_hp_display.json",
            "ammo_mod_i_display.json", "ammo_mod_overpressure_recoil_display.json", "ammo_mod_slug_display.json",
            "extended_mag_1_display.json", "extended_mag_2_display.json", "extended_mag_3_display.json",
            "light_extended_mag_1_display.json", "light_extended_mag_2_display.json", "light_extended_mag_3_display.json",
            "oem_barrel_cannon_display.json", "oem_grip_cover_display.json", "oem_m16a1_handguard_a2_display.json",
            "oem_m1897_bayonet_display.json", "oem_side_cover_display.json", "oem_stock_heavy_display.json",
            "oem_stock_light_display.json", "oem_stock_removed_display.json", "oem_stock_tactical_display.json",
            "oem_stock_unfolded_display.json", "shotgun_extended_mag_1_display.json", "shotgun_extended_mag_2_display.json",
            "shotgun_extended_mag_3_display.json", "sniper_extended_mag_1_display.json", "sniper_extended_mag_2_display.json",
            "sniper_extended_mag_3_display.json",
        )
        val failed = java.util.ArrayList<String>()
        for (name in javaClass.classLoader.getResources("assets/tacz/custom/tacz_default_gun/assets/tacz/display/attachments/")) {
            val dir = java.io.File(name.toURI())
            dir.listFiles { f -> f.name.endsWith(".json") }?.forEach { f ->
                val display = displayGson.fromJson(parseToTree(f.readText(Charsets.UTF_8)).asJsonObject, AttachmentDisplay::class.java)
                display.init()
                val shouldHaveModel = f.name !in expectedMissing
                if (shouldHaveModel && (display.model == null || display.texture == null)) {
                    failed.add("${f.name}: model=${display.model} texture=${display.texture}")
                }
            }
        }
        assertTrue("解析失败的 display：$failed", failed.isEmpty())
        assertFalse(failed.isNotEmpty())
    }
}

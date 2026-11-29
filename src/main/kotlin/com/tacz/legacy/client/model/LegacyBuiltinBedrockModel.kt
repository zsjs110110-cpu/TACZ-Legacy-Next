package com.tacz.legacy.client.model

import com.google.gson.GsonBuilder
import com.google.gson.stream.JsonReader
import com.tacz.legacy.TACZLegacy
import com.tacz.legacy.client.model.bedrock.BedrockModel
import com.tacz.legacy.client.resource.pojo.model.BedrockModelPOJO
import com.tacz.legacy.client.resource.pojo.model.BedrockVersion
import com.tacz.legacy.client.resource.pojo.model.CubesItem
import net.minecraft.util.ResourceLocation
import net.minecraftforge.fml.relauncher.Side
import net.minecraftforge.fml.relauncher.SideOnly
import java.io.StringReader
import java.nio.charset.StandardCharsets

/**
 * 内置 bedrock 模型加载器（target / statue / target_minecart）。
 *
 * 与枪包模型不同，这三个模型随 mod jar 提供，不经过 [com.tacz.legacy.client.resource.TACZClientAssetManager]
 * 的枪包缓存。解析路径参考 RenderKineticBullet 的内置 tracer 模型：classpath 读取 + lenient Gson +
 * [BedrockVersion.fromPojo]。解析失败只告警一次并返回 null，渲染器据此安全跳过。
 */
@SideOnly(Side.CLIENT)
internal object LegacyBuiltinBedrockModel {
    internal const val TARGET: String = "target"
    internal const val STATUE: String = "statue"
    internal const val TARGET_MINECART: String = "target_minecart"

    internal val TARGET_TEXTURE: ResourceLocation = texture("block/target")
    internal val STATUE_TEXTURE: ResourceLocation = texture("block/statue")
    internal val TARGET_MINECART_TEXTURE: ResourceLocation = texture("entity/target_minecart")

    private val gson = GsonBuilder()
        .registerTypeAdapter(CubesItem::class.java, CubesItem.Deserializer())
        .create()

    /** 已解析结果（含失败后的 null），避免每帧重复读盘与刷屏。 */
    private val cache = HashMap<String, BedrockModel?>()

    @Synchronized
    internal fun get(name: String): BedrockModel? {
        if (cache.containsKey(name)) {
            return cache[name]
        }
        val model = load(name)
        cache[name] = model
        return model
    }

    private fun load(name: String): BedrockModel? {
        val resourcePath = "assets/${TACZLegacy.MOD_ID}/models/bedrock/$name.json"
        val json = LegacyBuiltinBedrockModel::class.java.classLoader
            .getResourceAsStream(resourcePath)
            ?.bufferedReader(StandardCharsets.UTF_8)
            ?.use { it.readText() }
        if (json == null) {
            TACZLegacy.logger.warn("[BuiltinModel] Missing bundled bedrock model: {}", resourcePath)
            return null
        }
        return runCatching {
            val reader = JsonReader(StringReader(json))
            reader.isLenient = true
            val pojo = gson.fromJson<BedrockModelPOJO>(reader, BedrockModelPOJO::class.java)
            val version = BedrockVersion.fromPojo(pojo)
                ?: error("unknown bedrock format version ${pojo.formatVersion}")
            BedrockModel(pojo, version)
        }.onFailure { error ->
            TACZLegacy.logger.warn("[BuiltinModel] Failed to parse bundled bedrock model {}", resourcePath, error)
        }.getOrNull()
    }

    private fun texture(path: String): ResourceLocation = ResourceLocation(TACZLegacy.MOD_ID, "textures/$path.png")
}

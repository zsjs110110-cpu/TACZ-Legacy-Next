package com.tacz.legacy.client.resource

import com.google.gson.GsonBuilder
import com.google.gson.JsonObject
import com.google.gson.annotations.SerializedName
import com.google.gson.stream.JsonReader
import com.tacz.legacy.TACZLegacy
import com.tacz.legacy.api.vmlib.LuaAnimationConstant
import com.tacz.legacy.api.vmlib.LuaGunAnimationConstant
import com.tacz.legacy.api.vmlib.LuaLibrary
import com.tacz.legacy.client.audio.TACZAudioReference
import com.tacz.legacy.client.audio.TACZAudioRuntime
import com.tacz.legacy.client.model.BedrockAmmoModel
import com.tacz.legacy.client.sound.GunPackAssetLocator
import com.tacz.legacy.client.sound.GunPackSoundResourcePack
import com.tacz.legacy.client.resource.index.ClientAttachmentIndex
import com.tacz.legacy.client.resource.gltf.GltfAnimationData
import com.tacz.legacy.client.resource.gltf.GltfAnimationParser
import com.tacz.legacy.client.resource.pojo.animation.bedrock.AnimationKeyframes
import com.tacz.legacy.client.resource.pojo.animation.bedrock.BedrockAnimationFile
import com.tacz.legacy.client.resource.pojo.animation.bedrock.ParticleEffectKeyframes
import com.tacz.legacy.client.resource.pojo.animation.bedrock.SoundEffectKeyframes
import com.tacz.legacy.client.resource.pojo.display.ammo.AmmoDisplay
import com.tacz.legacy.client.resource.pojo.display.attachment.AttachmentDisplay
import com.tacz.legacy.client.resource.pojo.display.block.BlockDisplay
import com.tacz.legacy.client.resource.pojo.display.gun.AdsFov
import com.tacz.legacy.client.resource.pojo.display.gun.AdsPath
import com.tacz.legacy.client.resource.pojo.display.gun.DefaultAnimationType
import com.tacz.legacy.client.resource.pojo.display.gun.GunDisplay
import com.tacz.legacy.client.resource.pojo.model.BedrockModelPOJO
import com.tacz.legacy.client.resource.pojo.model.BedrockVersion
import com.tacz.legacy.client.resource.pojo.model.CubesItem
import com.tacz.legacy.client.resource.serialize.AnimationKeyframesSerializer
import com.tacz.legacy.client.resource.serialize.ParticleEffectKeyframesSerializer
import com.tacz.legacy.client.resource.serialize.SoundEffectKeyframesSerializer
import com.tacz.legacy.client.resource.serialize.Vector3fSerializer
import com.tacz.legacy.common.item.LegacyRuntimeTooltipSupport
import com.tacz.legacy.common.resource.TACZDisplayDefinition
import com.tacz.legacy.common.resource.TACZGunPackPresentation
import com.tacz.legacy.common.resource.TACZGunPackRuntimeRegistry
import com.tacz.legacy.common.resource.TACZLoadedPack
import com.tacz.legacy.common.resource.TACZRuntimeSnapshot
import net.minecraft.client.Minecraft
import net.minecraft.item.ItemStack
import net.minecraft.client.renderer.texture.DynamicTexture
import net.minecraft.client.renderer.texture.TextureManager
import net.minecraft.util.ResourceLocation
import org.apache.logging.log4j.MarkerManager
import org.luaj.vm2.*
import org.luaj.vm2.compiler.LuaC
import org.luaj.vm2.lib.Bit32Lib
import org.luaj.vm2.lib.PackageLib
import org.luaj.vm2.lib.TableLib
import org.luaj.vm2.lib.jse.*
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.File
import java.io.InputStream
import java.io.StringReader
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.util.ArrayDeque
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.zip.ZipFile
import javax.imageio.ImageIO

/**
 * Client-side asset manager for TACZ gun packs.
 *
 * Loads bedrock models (geometry JSON), textures (PNG), and parses
 * display definitions from [TACZRuntimeSnapshot] on the client.
 *
 * The manager re-opens pack files (via [TACZLoadedPack.sourceFile])
 * to load binary/model assets that the common-side runtime skips.
 */
internal object TACZClientAssetManager {
    private val MARKER = MarkerManager.getMarker("TACZClientAssets")
    private val DEFAULT_RIFLE_ANIMATION_ID = ResourceLocation(TACZLegacy.MOD_ID, "rifle_default")
    private val DEFAULT_PISTOL_ANIMATION_ID = ResourceLocation(TACZLegacy.MOD_ID, "pistol_default")

    private val MODEL_GSON = GsonBuilder()
        .registerTypeAdapter(CubesItem::class.java, CubesItem.Deserializer())
        .create()

    private val DISPLAY_GSON = GsonBuilder()
        .registerTypeAdapter(ResourceLocation::class.java,
            com.google.gson.JsonDeserializer<ResourceLocation> { json, _, _ -> ResourceLocation(json.asString) })
        .registerTypeAdapter(org.joml.Vector3f::class.java, Vector3fSerializer())
        .create()

    private val ANIMATION_GSON = GsonBuilder()
        .registerTypeAdapter(AnimationKeyframes::class.java, AnimationKeyframesSerializer())
        .registerTypeAdapter(SoundEffectKeyframes::class.java, SoundEffectKeyframesSerializer())
        .registerTypeAdapter(ParticleEffectKeyframes::class.java, ParticleEffectKeyframesSerializer())
        .create()

    /** Parsed gun display data keyed by display ResourceLocation. */
    private val gunDisplays = LinkedHashMap<ResourceLocation, GunDisplay>()

    /** Parsed ammo display data keyed by display ResourceLocation. */
    private val ammoDisplays = LinkedHashMap<ResourceLocation, AmmoDisplay>()

    /** Parsed attachment display data keyed by display ResourceLocation. */
    private val attachmentDisplays = LinkedHashMap<ResourceLocation, AttachmentDisplay>()

    /** Parsed block display data keyed by display ResourceLocation. */
    private val blockDisplays = LinkedHashMap<ResourceLocation, BlockDisplay>()

    /** Loaded bedrock model data keyed by model ResourceLocation. */
    data class ModelData(val pojo: BedrockModelPOJO, val version: BedrockVersion)
    private val models = LinkedHashMap<ResourceLocation, ModelData>()

    /** 静态方块模型（工作台等）缓存，避免每帧重新构建 BedrockModel。 */
    private val staticBlockModels = HashMap<ResourceLocation, com.tacz.legacy.client.model.bedrock.BedrockModel>()

    data class ShellRenderAsset(val model: BedrockAmmoModel, val textureLocation: ResourceLocation)

    /** Texture ResourceLocations registered with the TextureManager, keyed by pack texture path. */
    private val textures = LinkedHashMap<ResourceLocation, ResourceLocation>()

    /** 原始贴图像素缓存：光影无模板降级时生成「抠黑」分划贴图需要读像素。 */
    private val textureImages = LinkedHashMap<ResourceLocation, BufferedImage>()

    /** GUI-safe 16×16 attachment slot thumbnails keyed by original slot texture path. */
    private val guiSlotTextures = LinkedHashMap<ResourceLocation, ResourceLocation>()

    /** 取原始贴图像素（用于生成光影降级时的抠黑分划贴图）。 */
    fun getTextureImage(id: ResourceLocation): BufferedImage? = textureImages[id]

    /** Parsed bedrock animation files keyed by animation ResourceLocation. */
    private val animations = LinkedHashMap<ResourceLocation, BedrockAnimationFile>()

    /** Parsed glTF animation files keyed by animation ResourceLocation. */
    private val gltfAnimations = LinkedHashMap<ResourceLocation, GltfAnimationData>()

    /** Resolved gun pack sound resource ids referenced by displays / animation keyframes. */
    private val soundResources = LinkedHashSet<ResourceLocation>()

    /** Detailed sound reference origins for manifest / preflight. */
    private val audioReferences = LinkedHashMap<ResourceLocation, LinkedHashSet<TACZAudioReference>>()

    /** Source pack files backing the currently loaded runtime snapshot. */
    private val packSources = ArrayList<File>()

    /** Compiled Lua scripts keyed by script ResourceLocation. */
    private val scripts = LinkedHashMap<ResourceLocation, LuaTable>()

    /** Pending script sources collected during pack loading, resolved after all packs are scanned. */
    private val pendingScriptSources = LinkedHashMap<ResourceLocation, String>()

    /** Lua VM libraries injected into script globals. */
    private val luaLibraries: List<LuaLibrary> = listOf(LuaAnimationConstant(), LuaGunAnimationConstant())

    /** Cached GunDisplayInstance objects, keyed by display ResourceLocation. */
    private val gunDisplayInstances = LinkedHashMap<ResourceLocation, GunDisplayInstance>()

    /** Cached ClientAttachmentIndex objects, keyed by attachment ResourceLocation. */
    private val attachmentIndices = LinkedHashMap<ResourceLocation, ClientAttachmentIndex>()

    /** RES-03：已解析的变体/适配器 display（AttachmentDisplay 同型），keyed by display id。 */
    private val attachmentVariantDisplays = LinkedHashMap<ResourceLocation, AttachmentDisplay>()
    private val slotAdapterDisplays = LinkedHashMap<ResourceLocation, AttachmentDisplay>()

    /** RES-03：变体客户端索引，keyed by variant id。 */
    private val attachmentVariantIndices = LinkedHashMap<ResourceLocation, com.tacz.legacy.client.resource.index.ClientAttachmentVariantIndex>()

    /** RES-04：槽位适配器客户端索引，keyed by adapter id。 */
    private val slotAdapterClientIndices = LinkedHashMap<ResourceLocation, com.tacz.legacy.client.resource.index.ClientSlotAdapterIndex>()

    /** Cached shell render assets keyed by ammo ResourceLocation. */
    private val ammoShellRenderAssets = LinkedHashMap<ResourceLocation, ShellRenderAsset?>()
    private val LOGGED_SHELL_DEBUG = HashSet<ResourceLocation>()

    /** CL11：枪级抛壳模型缓存，keyed by gun display ResourceLocation。 */
    private val gunShellRenderAssets = LinkedHashMap<ResourceLocation, ShellRenderAsset>()

    fun getGunDisplay(id: ResourceLocation): GunDisplay? = gunDisplays[id]
    fun getAmmoDisplay(id: ResourceLocation): AmmoDisplay? = ammoDisplays[id]
    fun getAttachmentDisplay(id: ResourceLocation): AttachmentDisplay? = attachmentDisplays[id]
    fun getBlockDisplay(id: ResourceLocation): BlockDisplay? = blockDisplays[id]
    fun getModel(id: ResourceLocation): ModelData? = models[id]
    fun getStaticBlockModel(id: ResourceLocation): com.tacz.legacy.client.model.bedrock.BedrockModel? {
        staticBlockModels[id]?.let { return it }
        val modelData = models[id] ?: return null
        return com.tacz.legacy.client.model.bedrock.BedrockModel(modelData.pojo, modelData.version)
            .also { staticBlockModels[id] = it }
    }
    fun getTextureLocation(id: ResourceLocation): ResourceLocation? = textures[id]
    fun getGuiSlotTextureLocation(id: ResourceLocation): ResourceLocation? = guiSlotTextures[id]
    fun getAnimationFile(id: ResourceLocation): BedrockAnimationFile? = animations[id]
    fun getSharedModelIdleAnimation(display: GunDisplay): BedrockAnimationFile? {
        val model = display.modelLocation ?: return null
        val animation = gunDisplays.values.asSequence()
            .filter { it.modelLocation == model }
            .mapNotNull { it.animationLocation }
            .distinct()
            .singleOrNull() ?: return null
        return animations[animation]
    }
    fun getGltfAnimation(id: ResourceLocation): GltfAnimationData? = gltfAnimations[id]
    fun getScript(id: ResourceLocation): LuaTable? = scripts[id]
    fun getGunDisplayInstance(displayId: ResourceLocation): GunDisplayInstance? = gunDisplayInstances[displayId]
    fun getAttachmentIndex(attachmentId: ResourceLocation): ClientAttachmentIndex? = attachmentIndices[attachmentId]
    fun getAttachmentVariantDisplay(id: ResourceLocation): AttachmentDisplay? = attachmentVariantDisplays[id]
    fun getSlotAdapterDisplay(id: ResourceLocation): AttachmentDisplay? = slotAdapterDisplays[id]
    fun getAttachmentVariantIndex(variantId: ResourceLocation): com.tacz.legacy.client.resource.index.ClientAttachmentVariantIndex? =
        attachmentVariantIndices[variantId]
    fun getSlotAdapterIndex(adapterId: ResourceLocation): com.tacz.legacy.client.resource.index.ClientSlotAdapterIndex? =
        slotAdapterClientIndices[adapterId]
    fun getAmmoShellRenderAsset(ammoId: ResourceLocation): ShellRenderAsset? {
        if (ammoShellRenderAssets.containsKey(ammoId)) {
            return ammoShellRenderAssets[ammoId]
        }
        val built = buildAmmoShellRenderAsset(ammoId)
        ammoShellRenderAssets[ammoId] = built
        return built
    }
    fun hasPackAsset(id: ResourceLocation): Boolean = GunPackAssetLocator.resourceExists(packSources, id)
    fun openPackAsset(id: ResourceLocation): InputStream? = try {
        GunPackAssetLocator.openResource(packSources, id)
    } catch (_: Exception) {
        null
    }

    internal data class ClientAssetLoadPlan(
        val models: Set<ResourceLocation>,
        val textures: Set<ResourceLocation>,
        val animations: Set<ResourceLocation>,
    )

    internal fun buildAssetLoadPlan(
        gunDisplays: Collection<GunDisplay>,
        ammoDisplays: Collection<AmmoDisplay>,
        attachmentDisplays: Collection<AttachmentDisplay>,
        blockDisplays: Collection<BlockDisplay>,
    ): ClientAssetLoadPlan {
        val neededModels = LinkedHashSet<ResourceLocation>()
        val neededTextures = LinkedHashSet<ResourceLocation>()
        val neededAnimations = LinkedHashSet<ResourceLocation>()

        for (display in gunDisplays) {
            display.modelLocation?.let(neededModels::add)
            display.modelTexture?.let(neededTextures::add)
            display.gunLod?.modelLocation?.let(neededModels::add)
            display.gunLod?.modelTexture?.let(neededTextures::add)
            display.animationLocation?.let(neededAnimations::add)
            display.defaultAnimation?.let(neededAnimations::add)
            when (display.defaultAnimationType) {
                DefaultAnimationType.RIFLE -> neededAnimations.add(DEFAULT_RIFLE_ANIMATION_ID)
                DefaultAnimationType.PISTOL -> neededAnimations.add(DEFAULT_PISTOL_ANIMATION_ID)
                null -> Unit
            }
            display.slotTextureLocation?.let(neededTextures::add)
            display.hudTextureLocation?.let(neededTextures::add)
            display.hudEmptyTextureLocation?.let(neededTextures::add)
            display.muzzleFlash?.texture?.let(neededTextures::add)
            // RENEW uses particle definitions rather than the legacy display texture.
            // Register only supported built-in dependencies, using the same canonical key as rendering.
            display.muzzleFlash?.takeIf { it.isRenew }?.let { muzzle ->
                com.tacz.legacy.client.model.functional.RenewFlashAssets.textureFor(muzzle.firstPersonFlashId)?.let(neededTextures::add)
                com.tacz.legacy.client.model.functional.RenewFlashAssets.textureFor(muzzle.thirdPersonFlashId)?.let(neededTextures::add)
                com.tacz.legacy.client.particle.RenewSmokeParticle.textureFor(muzzle.firstPersonSmokeId)?.let(neededTextures::add)
                com.tacz.legacy.client.particle.RenewSmokeParticle.textureFor(muzzle.thirdPersonSmokeId)?.let(neededTextures::add)
            }
            // CL11：枪级抛壳模型/贴图也要进加载计划，否则 getGunShellRenderAsset 取不到模型/贴图，
            // 永远静默回退到弹药级壳（display 里配的 model/texture 形同虚设）。
            display.shellEjection?.modelLocation?.let(neededModels::add)
            display.shellEjection?.modelTexture?.let(neededTextures::add)
        }

        for (display in ammoDisplays) {
            display.modelLocation?.let(neededModels::add)
            display.modelTexture?.let(neededTextures::add)
            display.slotTextureLocation?.let(neededTextures::add)
            display.ammoEntity?.modelLocation?.let(neededModels::add)
            display.ammoEntity?.modelTexture?.let(neededTextures::add)
            display.shellDisplay?.modelLocation?.let(neededModels::add)
            display.shellDisplay?.modelTexture?.let(neededTextures::add)
        }

        for (display in attachmentDisplays) {
            display.model?.let(neededModels::add)
            display.texture?.let(neededTextures::add)
            display.slotTextureLocation?.let(neededTextures::add)
            display.attachmentLod?.modelLocation?.let(neededModels::add)
            display.attachmentLod?.modelTexture?.let(neededTextures::add)
        }

        for (display in blockDisplays) {
            display.modelLocation?.let(neededModels::add)
            display.modelTexture?.let(neededTextures::add)
        }

        return ClientAssetLoadPlan(
            models = neededModels,
            textures = neededTextures,
            animations = neededAnimations,
        )
    }

    /**
     * Reload all client assets from the [snapshot].
     * Called after common-side pack loading completes, on the client thread.
     */
    internal var recipeViewerRefresh: (() -> Unit)? = null

    fun reload(snapshot: TACZRuntimeSnapshot) {
        clear()
        // RES-06：分阶段计时，先量化同步 eager 加载的真实耗时构成，再决定是否做异步重构。
        val reloadStartNs = System.nanoTime()
        var phaseStartNs = reloadStartNs
        fun mark(label: String) {
            val now = System.nanoTime()
            TACZLegacy.logger.info(
                MARKER, "[ResReload] {}: {} ms (total {} ms)",
                label, (now - phaseStartNs) / 1_000_000, (now - reloadStartNs) / 1_000_000,
            )
            phaseStartNs = now
        }
        // playerAnimator 兼容层：清空旧 clip，再随每个枪包重扫 player_animator 目录。
        com.tacz.legacy.client.compat.playeranimator.PlayerAnimatorCompat.clearAllAnimationCache()
        packSources.addAll(snapshot.packs.values.map { it.sourceFile })
        parseGunDisplayDefinitions(snapshot.gunDisplays, snapshot.adsPresets)
        parseAmmoDisplayDefinitions(snapshot.ammoDisplays)
        parseAttachmentDisplayDefinitions(snapshot.attachmentDisplays)
        parseBlockDisplayDefinitions(snapshot.blockDisplays)
        parseAttachmentLikeDisplayDefinitions(snapshot.attachmentVariantDisplays, attachmentVariantDisplays, "attachment variant display")
        parseAttachmentLikeDisplayDefinitions(snapshot.slotAdapterDisplays, slotAdapterDisplays, "slot adapter display")
        mark("displays")
        // RES-03：变体/适配器 display 的模型与贴图随附件 display 一起进加载计划（同 POJO 类型）
        val loadPlan = buildAssetLoadPlan(
            gunDisplays = gunDisplays.values,
            ammoDisplays = ammoDisplays.values,
            attachmentDisplays = attachmentDisplays.values + attachmentVariantDisplays.values + slotAdapterDisplays.values,
            blockDisplays = blockDisplays.values,
        )

        mark("load-plan")
        // Load every client script, including libraries referenced only by require().
        pendingScriptSources.putAll(snapshot.clientScripts)
        // The loaders keep the first resource they find. Read packs in reverse scan
        // order so the winner matches the last-write order of the snapshot.
        for (pack in snapshot.packs.values.toList().asReversed()) {
            loadAssetsFromPack(pack.sourceFile, loadPlan.models, loadPlan.textures, loadPlan.animations)
        }
        for (pack in snapshot.packs.values) {
            com.tacz.legacy.client.compat.playeranimator.PlayerAnimatorCompat.reloadPackAssets(pack.sourceFile)
        }
        mark("pack-assets")
        loadAssetsFromClasspath(loadPlan.models, loadPlan.textures, loadPlan.animations)
        mark("classpath-assets")

        // Resolve scripts with dependency-aware retry (scripts use require() to reference each other)
        resolveAllScripts()
        mark("scripts")
        recipeViewerRefresh?.invoke()

        val audioReferenceSnapshot = LinkedHashMap<ResourceLocation, Set<TACZAudioReference>>()
        for ((soundId, references) in audioReferences) {
            audioReferenceSnapshot[soundId] = LinkedHashSet(references)
        }
        TACZAudioRuntime.reload(ArrayList(packSources), audioReferenceSnapshot)
        mark("audio")

        // Only keep the vanilla resource-pack bridge alive when explicitly running legacy fallback.
        GunPackSoundResourcePack.synchronize(soundResources, TACZAudioRuntime.shouldUseLegacyMinecraftBridge())

        buildAttachmentIndices(snapshot)
        buildAttachmentVariantIndices(snapshot)
        buildSlotAdapterIndices(snapshot)
        mark("indices")

        // S4.2：资产重建产生全新 BedrockPart 树，旧 VBO 顶点缓存整体失效——统一释放 GPU 资源。
        com.tacz.legacy.client.renderer.vbo.LegacyGunVboCache.invalidate()

        val totalDisplays = gunDisplays.size + ammoDisplays.size + attachmentDisplays.size + blockDisplays.size
        TACZLegacy.logger.info(MARKER,
            "Client assets reloaded: {} displays (gun={}, ammo={}, attach={}, block={}), {} models, {} textures, {} animations (bedrock={}, gltf={}), {} scripts",
            totalDisplays, gunDisplays.size, ammoDisplays.size, attachmentDisplays.size, blockDisplays.size,
            models.size, textures.size, animations.size + gltfAnimations.size, animations.size, gltfAnimations.size, scripts.size)

        // Build GunDisplayInstance for each gun display
        buildGunDisplayInstances()
        mark("gun-displays")
    }

    private fun buildAttachmentIndices(snapshot: TACZRuntimeSnapshot) {
        attachmentIndices.clear()
        for ((attachmentId, attachment) in snapshot.attachments) {
            val displayId = attachment.index.display ?: continue
            val display = attachmentDisplays[displayId] ?: continue
            runCatching {
                ClientAttachmentIndex.create(display, this)
            }.onSuccess { index ->
                attachmentIndices[attachmentId] = index
            }.onFailure { error ->
                TACZLegacy.logger.warn(MARKER, "Failed to build ClientAttachmentIndex for {}: {}", attachmentId, error.message)
            }
        }
        TACZLegacy.logger.info(MARKER, "Built {} client attachment indices", attachmentIndices.size)
    }

    private fun buildGunDisplayInstances() {
        for ((displayId, display) in gunDisplays) {
            try {
                val instance = GunDisplayInstance.create(display, this)
                if (instance != null) {
                    gunDisplayInstances[displayId] = instance
                }
            } catch (e: Exception) {
                // RES-07：实例构建失败=该枪无法渲染，属显示级失败；其它 display 继续构建。
                TACZLegacy.logger.error(
                    MARKER, "Failed to build GunDisplayInstance for {}: {}; this display is isolated, other displays unaffected.",
                    displayId, e.message,
                )
            }
        }
        TACZLegacy.logger.info(MARKER, "Built {} gun display instances", gunDisplayInstances.size)
    }

    fun clear() {
        // Unregister dynamic textures
        val textureManager = Minecraft.getMinecraft().textureManager
        for (texLoc in textures.values) {
            textureManager.deleteTexture(texLoc)
        }
        for (texLoc in guiSlotTextures.values) {
            textureManager.deleteTexture(texLoc)
        }
        gunDisplays.clear()
        ammoDisplays.clear()
        attachmentDisplays.clear()
        blockDisplays.clear()
        models.clear()
        staticBlockModels.clear()
        textures.clear()
        // RES-05：原始像素缓存与 GL 纹理分别释放——旧实现漏清 textureImages，
        // 移除/改名资源后 BufferedImage 仍被强引用累积。
        textureImages.clear()
        guiSlotTextures.clear()
        animations.clear()
        gltfAnimations.clear()
        soundResources.clear()
        audioReferences.clear()
        packSources.clear()
        scripts.clear()
        pendingScriptSources.clear()
        attachmentIndices.clear()
        attachmentVariantDisplays.clear()
        slotAdapterDisplays.clear()
        attachmentVariantIndices.clear()
        slotAdapterClientIndices.clear()
        gunDisplayInstances.clear()
        ammoShellRenderAssets.clear()
        gunShellRenderAssets.clear()
        TACZAudioRuntime.clear()
        // 曳光/弹药模型缓存在 RenderKineticBullet 里，键是枪包路径，换包后必须一起作废
        com.tacz.legacy.client.renderer.entity.RenderKineticBullet.resetCaches()
    }

    private fun buildAmmoShellRenderAsset(ammoId: ResourceLocation): ShellRenderAsset? {
        val snapshot = TACZGunPackRuntimeRegistry.getSnapshot()
        val displayId = TACZGunPackPresentation.resolveAmmoDisplayId(snapshot, ammoId) ?: return null
        val display = ammoDisplays[displayId] ?: return null
        val shellDisplay = display.shellDisplay ?: return null
        val modelLocation = shellDisplay.modelLocation ?: return null
        val textureLocation = shellDisplay.modelTexture?.let(::getTextureLocation) ?: return null
        val modelData = models[modelLocation] ?: return null
        return ShellRenderAsset(
            model = BedrockAmmoModel(modelData.pojo, modelData.version),
            textureLocation = textureLocation,
        )
    }

    /** CL11/API-07：按物品解析枪级抛壳资产（物品级 GunDisplayId 覆盖优先，Kotlin 侧访问 internal 快照，供 Java 渲染器调用）。 */
    fun getGunShellRenderAssetForGun(gunId: ResourceLocation, gunStack: ItemStack?): ShellRenderAsset? {
        val displayId = if (gunStack != null) {
            LegacyRuntimeTooltipSupport.resolveGunDisplayId(gunStack)
        } else {
            val snapshot = TACZGunPackRuntimeRegistry.getSnapshot()
            TACZGunPackPresentation.resolveGunDisplayId(snapshot, gunId)
        } ?: return null
        logGunShellAssetDebug(displayId)
        return getGunShellRenderAsset(displayId)
    }

    /** CL11：枪级抛壳模型优先（上游 ShellRender L57-66），缺省时回退弹药级壳模型。 */
    fun getGunShellRenderAsset(displayId: ResourceLocation): ShellRenderAsset? {
        gunShellRenderAssets[displayId]?.let { return it }
        val display = gunDisplays[displayId] ?: return null
        val shell = display.shellEjection ?: return null
        val modelLocation = shell.modelLocation ?: return null
        val textureLocation = shell.modelTexture?.let(::getTextureLocation) ?: return null
        val modelData = models[modelLocation] ?: return null
        val asset = ShellRenderAsset(
            model = BedrockAmmoModel(modelData.pojo, modelData.version),
            textureLocation = textureLocation,
        )
        gunShellRenderAssets[displayId] = asset
        return asset
    }

    /** CL11 诊断：一次性输出枪级壳解析链的各环节（focusedSmoke 时启用）。 */
    fun logGunShellAssetDebug(displayId: ResourceLocation) {
        if (!System.getProperty("tacz.focusedSmoke", "false").toBoolean()) {
            return
        }
        if (!LOGGED_SHELL_DEBUG.add(displayId)) {
            return
        }
        val display = gunDisplays[displayId]
        val shell = display?.shellEjection
        val modelLocation = shell?.modelLocation
        val textureLocation = shell?.modelTexture
        org.apache.logging.log4j.LogManager.getLogger("tacz").info(
            "[FocusedSmoke] SHELL_ASSET_DEBUG display={} displayFound={} shellFound={} model={} texture={} modelLoaded={} textureRegistered={}",
            displayId,
            display != null,
            shell != null,
            modelLocation,
            textureLocation,
            modelLocation != null && models.containsKey(modelLocation),
            textureLocation != null && getTextureLocation(textureLocation) != null,
        )
    }

    private fun registerSoundReference(
        soundId: ResourceLocation?,
        sourceType: String,
        ownerId: ResourceLocation? = null,
        key: String? = null,
    ) {
        if (soundId == null) {
            return
        }
        soundResources.add(soundId)
        audioReferences.getOrPut(soundId) { LinkedHashSet() }
            .add(TACZAudioReference(sourceType = sourceType, ownerId = ownerId, key = key))
    }

    private fun parseGunDisplayDefinitions(
        rawDisplays: Map<ResourceLocation, TACZDisplayDefinition>,
        rawAdsPresets: Map<ResourceLocation, TACZDisplayDefinition>,
    ) {
        for ((id, def) in rawDisplays) {
            // 审计 B8：整份 display 丢弃会让"第三方一个字段写错 → 这把枪彻底不可见"，
            // 失败面比上游更大（offhand_show / hotbar_show / controllable / damage_style 这些
            // 字段是移植侧新增的，上游不会因它们抛）。所以格式异常先降级成逐字段解析。
            val display = try {
                DISPLAY_GSON.fromJson(def.raw, GunDisplay::class.java)
            } catch (e: Exception) {
                TACZLegacy.logger.warn(MARKER, "Gun display {} is not fully parseable ({}); falling back to per-key parsing.", id, e.message)
                parseGunDisplayKeyWise(id, def.raw)
            }
            // CL02：ads_preset 引用合并（内联 ads_path/ads_fov 优先，preset 只补缺）。
            applyAdsPreset(display, id, rawAdsPresets)
            // RES-07：init 失败视为显示级失败（上游 DisplayManager 同名语义：丢弃该 display，
            // 不让半初始化对象进入 runtime）。其它枪的 display 不受影响。
            try {
                display.init()
            } catch (e: Exception) {
                TACZLegacy.logger.error(
                    MARKER, "Gun display {} post-init failed ({}); display dropped, other displays unaffected.",
                    id, e.message,
                )
                continue
            }
            // RES-07：进入 runtime 前校验渲染必需字段；缺失则整份 display 隔离，
            // 避免"能查到 display 但永远渲染不出来"的静默半初始化。
            val missingFields = buildList {
                if (display.getModelLocation() == null) add("model")
                if (display.getModelTexture() == null) add("texture")
            }
            if (missingFields.isNotEmpty()) {
                TACZLegacy.logger.error(
                    MARKER, "Gun display {} is missing required field(s) {}; display dropped, other displays unaffected.",
                    id, missingFields.joinToString(","),
                )
                continue
            }
            // 无论后续音效登记是否出错，display 本身必须先入表：否则这把枪彻底不可见
            gunDisplays[id] = display
            try {
                display.sounds?.forEach { (soundKey, soundData) ->
                    registerSoundReference(soundData.sound, sourceType = "gun-display", ownerId = id, key = soundKey)
                    registerSoundReference(soundData.sound, sourceType = "server-sound", ownerId = id, key = soundKey)
                }
                // preload_sounds：上游在进入世界时预加载的音效键（sounds 映射的 key）。
                // 1.12.2 的 OpenAL 后端在资产重载时会预解码 manifest 里的全部音效，
                // 这里把列表项补登记进 manifest，保证未被其它路径引用时也不会漏预加载；
                // 同时容忍直接写完整音效 ID（含命名空间）的写法。
                display.preloadSounds?.forEach { preloadKey ->
                    // 直接写完整 ID 时做一次容错解析：坏 ID 只跳过这一项，不能让整份 display 解析失败
                    val directSoundId = if (preloadKey.contains(':')) {
                        runCatching { ResourceLocation(preloadKey) }.getOrNull()
                    } else {
                        null
                    }
                    val soundId = display.sounds?.get(preloadKey)?.sound ?: directSoundId
                    if (soundId != null) {
                        registerSoundReference(soundId, sourceType = "gun-display-preload", ownerId = id, key = preloadKey)
                    }
                }
            } catch (e: Exception) {
                TACZLegacy.logger.warn(MARKER, "Failed to parse gun display: {}", id, e)
            }
        }
    }

    /**
     * CL02：display 的 ads_preset 引用合并——preset JSON 结构 { "ads_path": {...}, "ads_fov": {...} }。
     * 内联配置优先（applyPreset 只补 null 字段）；preset 缺失/坏 JSON 只记 warn 不失败。
     */
    private fun applyAdsPreset(
        display: GunDisplay,
        displayId: ResourceLocation,
        rawAdsPresets: Map<ResourceLocation, TACZDisplayDefinition>,
    ) {
        val presetId = display.getAdsPreset() ?: return
        val presetDef = rawAdsPresets[presetId]
        if (presetDef == null) {
            TACZLegacy.logger.warn(MARKER, "Gun display {} references ads preset {} but no such preset was scanned.", displayId, presetId)
            return
        }
        try {
            val presetPath = presetDef.raw.getAsJsonObject("ads_path")?.let { DISPLAY_GSON.fromJson(it, AdsPath::class.java) }
            val presetFov = presetDef.raw.getAsJsonObject("ads_fov")?.let { DISPLAY_GSON.fromJson(it, AdsFov::class.java) }
            display.applyPreset(presetPath, presetFov)
        } catch (e: Exception) {
            TACZLegacy.logger.warn(MARKER, "Gun display {} ads preset {} is malformed ({}); preset ignored.", displayId, presetId, e.message)
        }
    }

    /**
     * 审计 B8 的 fail-soft 兜底：整份解析失败时逐字段解析，坏的键只丢自己。
     *
     * 已知限制：带 `@JsonAdapter` 的字段（`controllable`）用的是**字段级**适配器，
     * 这里只能按声明类型解析，解不出来就保留默认值。该字段"仅解析保留、无消费点"，可接受。
     */
    private fun parseGunDisplayKeyWise(displayId: ResourceLocation, raw: JsonObject): GunDisplay {
        val display = GunDisplay()
        GunDisplay::class.java.declaredFields.forEach { field ->
            val key = field.getAnnotation(SerializedName::class.java)?.value ?: field.name
            val element = raw.get(key) ?: return@forEach
            try {
                // 显式 <Any?>：否则 Kotlin 在 fromJson(JsonElement, Type) 调用点会把返回值
                // 强转成意外的类型（实测 ClassCastException: ResourceLocation cannot be cast to Void），
                // 导致逐字段回退静默丢弃所有字段。
                val parsed = DISPLAY_GSON.fromJson<Any?>(element, field.genericType) ?: return@forEach
                field.isAccessible = true
                field.set(display, parsed)
            } catch (e: Exception) {
                TACZLegacy.logger.warn(
                    MARKER, "Gun display {} section '{}' is malformed ({}); that key is ignored.",
                    displayId, key, e.message,
                )
            }
        }
        return display
    }

    private fun parseAmmoDisplayDefinitions(rawDisplays: Map<ResourceLocation, TACZDisplayDefinition>) {
        for ((id, def) in rawDisplays) {
            try {
                val display = DISPLAY_GSON.fromJson(def.raw, AmmoDisplay::class.java)
                display.init()
                // RES-07 兼容性修正：弹药 display 允许只有 slot/GUI 信息而无 3D 模型
                //（默认包 22wmr/300blk 等 7 个弹药即如此），不得把"无 model/texture"当致命错误。
                ammoDisplays[id] = display
            } catch (e: Exception) {
                TACZLegacy.logger.error(MARKER, "Failed to parse ammo display: {}; display dropped, other displays unaffected.", id, e)
            }
        }
    }

    private fun parseAttachmentDisplayDefinitions(rawDisplays: Map<ResourceLocation, TACZDisplayDefinition>) {
        for ((id, def) in rawDisplays) {
            try {
                val display = DISPLAY_GSON.fromJson(def.raw, AttachmentDisplay::class.java)
                display.init()
                attachmentDisplays[id] = display
                display.sounds?.forEach { (soundKey, soundData) ->
                    registerSoundReference(soundData.sound, sourceType = "attachment-display", ownerId = id, key = soundKey)
                }
            } catch (e: Exception) {
                TACZLegacy.logger.warn(MARKER, "Failed to parse attachment display: {}", id, e)
            }
        }
    }

    /** RES-03/04：变体与适配器 display 共用 AttachmentDisplay POJO，按目标 map 落位。 */
    private fun parseAttachmentLikeDisplayDefinitions(
        rawDisplays: Map<ResourceLocation, TACZDisplayDefinition>,
        target: LinkedHashMap<ResourceLocation, AttachmentDisplay>,
        kind: String,
    ) {
        for ((id, def) in rawDisplays) {
            try {
                val display = DISPLAY_GSON.fromJson(def.raw, AttachmentDisplay::class.java)
                display.init()
                target[id] = display
            } catch (e: Exception) {
                TACZLegacy.logger.warn(MARKER, "Failed to parse {}: {}", kind, id, e)
            }
        }
    }

    /**
     * RES-03：按 snapshot 的变体索引构建客户端变体索引。
     * display 解析失败/模型缺失时该变体缺失（渲染端回退附件自身），不阻断其他变体。
     */
    private fun buildAttachmentVariantIndices(snapshot: com.tacz.legacy.common.resource.TACZRuntimeSnapshot) {
        attachmentVariantIndices.clear()
        for ((variantId, definition) in snapshot.attachmentVariantIndices) {
            val display = attachmentVariantDisplays[definition.display] ?: continue
            runCatching {
                com.tacz.legacy.client.resource.index.ClientAttachmentVariantIndex.create(variantId, display, this)
            }.onSuccess { index ->
                if (index != null) {
                    attachmentVariantIndices[variantId] = index
                }
            }.onFailure { failure ->
                TACZLegacy.logger.warn(MARKER, "Failed to build attachment variant index {}: {}", variantId, failure)
            }
        }
        if (attachmentVariantIndices.isNotEmpty()) {
            TACZLegacy.logger.info(MARKER, "Attachment variant indices built: {}", attachmentVariantIndices.size)
        }
    }

    /** RES-04：按 snapshot 的适配器索引构建客户端适配器索引（模型/贴图缺失 → 该条缺失）。 */
    private fun buildSlotAdapterIndices(snapshot: com.tacz.legacy.common.resource.TACZRuntimeSnapshot) {
        slotAdapterClientIndices.clear()
        for ((adapterId, definition) in snapshot.slotAdapterIndices) {
            val display = slotAdapterDisplays[definition.display] ?: continue
            runCatching {
                com.tacz.legacy.client.resource.index.ClientSlotAdapterIndex.create(adapterId, display, this)
            }.onSuccess { index ->
                if (index != null) {
                    slotAdapterClientIndices[adapterId] = index
                }
            }.onFailure { failure ->
                TACZLegacy.logger.warn(MARKER, "Failed to build slot adapter index {}: {}", adapterId, failure)
            }
        }
        if (slotAdapterClientIndices.isNotEmpty()) {
            TACZLegacy.logger.info(MARKER, "Slot adapter indices built: {}", slotAdapterClientIndices.size)
        }
    }

    private fun parseBlockDisplayDefinitions(rawDisplays: Map<ResourceLocation, TACZDisplayDefinition>) {
        for ((id, def) in rawDisplays) {
            try {
                val display = DISPLAY_GSON.fromJson(def.raw, BlockDisplay::class.java)
                display.init()
                // RES-07：方块 display 的模型/贴图同样是渲染必需字段。
                val missing = buildList {
                    if (display.getModelLocation() == null) add("model")
                    if (display.getModelTexture() == null) add("texture")
                }
                if (missing.isNotEmpty()) {
                    TACZLegacy.logger.error(
                        MARKER, "Block display {} is missing required field(s) {}; display dropped, other displays unaffected.",
                        id, missing.joinToString(","),
                    )
                    continue
                }
                blockDisplays[id] = display
            } catch (e: Exception) {
                TACZLegacy.logger.error(MARKER, "Failed to parse block display: {}; display dropped, other displays unaffected.", id, e)
            }
        }
    }

    private fun loadAssetsFromPack(
        packFile: File,
        neededModels: Set<ResourceLocation>,
        neededTextures: Set<ResourceLocation>,
        neededAnimations: Set<ResourceLocation>,
    ) {
        if (!packFile.exists()) return

        if (packFile.isDirectory) {
            loadFromDirectory(packFile, neededModels, neededTextures, neededAnimations)
        } else if (packFile.name.endsWith(".zip", ignoreCase = true)) {
            loadFromZip(packFile, neededModels, neededTextures, neededAnimations)
        }
    }

    private fun loadAssetsFromClasspath(
        neededModels: Set<ResourceLocation>,
        neededTextures: Set<ResourceLocation>,
        neededAnimations: Set<ResourceLocation>,
    ) {
        for (modelLoc in neededModels) {
            if (models.containsKey(modelLoc)) continue
            val resourcePath = "assets/${modelLoc.namespace}/geo_models/${modelLoc.path}.json"
            openClasspathResource(resourcePath)?.bufferedReader(StandardCharsets.UTF_8)?.use { reader ->
                loadModelFromJson(modelLoc, reader.readText())
            }
        }
        for (texLoc in neededTextures) {
            if (textures.containsKey(texLoc)) continue
            val resourcePath = "assets/${texLoc.namespace}/${texLoc.path}"
            openClasspathResource(resourcePath)?.use { stream ->
                loadTextureFromStream(texLoc, stream)
            }
        }
        for (animLoc in neededAnimations) {
            if (animations.containsKey(animLoc) || gltfAnimations.containsKey(animLoc)) continue
            val bedrockPath = "assets/${animLoc.namespace}/animations/${animLoc.path}.animation.json"
            val gltfPath = "assets/${animLoc.namespace}/animations/${animLoc.path}.gltf"
            openClasspathResource(bedrockPath)?.bufferedReader(StandardCharsets.UTF_8)?.use { reader ->
                loadAnimationFromJson(animLoc, reader.readText())
            } ?: openClasspathResource(gltfPath)?.bufferedReader(StandardCharsets.UTF_8)?.use { reader ->
                loadGltfAnimationFromJson(animLoc, reader.readText()) { uri ->
                    openClasspathResource(resolveAnimationBufferPath(animLoc, uri))?.use { it.readBytes() }
                }
            }
        }
    }

    private fun openClasspathResource(path: String): InputStream? =
        TACZClientAssetManager::class.java.classLoader.getResourceAsStream(path)

    // ------ RES-06: parallel texture decode (CPU off-thread, GL upload on main) ------

    private data class PreloadedTexture(
        val image: BufferedImage,
        val guiThumbnail: BufferedImage?,
    )

    /**
     * RES-06：贴图解码（PNG + GUI 缩略图 + 透明像素外扩）是纯 CPU 工作，按 4 线程分块后台执行；
     * `DynamicTexture` 注册/上传仍由主线程统一完成，避免跨线程 GL 调用。
     */
    private fun loadTexturesParallelFromZip(file: File, neededTextures: Set<ResourceLocation>) {
        val pending = neededTextures.filter { !textures.containsKey(it) }
        if (pending.isEmpty()) {
            return
        }
        val results = ConcurrentHashMap<ResourceLocation, PreloadedTexture>()
        val threads = Runtime.getRuntime().availableProcessors().coerceIn(1, 4).coerceAtMost(pending.size)
        val executor = Executors.newFixedThreadPool(threads) { runnable ->
            Thread(runnable, "tacz-texture-decode").apply { isDaemon = true }
        }
        val chunkSize = (pending.size + threads - 1) / threads
        try {
            val futures = pending.chunked(chunkSize).map { chunk ->
                executor.submit {
                    try {
                        ZipFile(file).use { zip ->
                            for (texLoc in chunk) {
                                val entry = zip.getEntry("assets/${texLoc.namespace}/${texLoc.path}") ?: continue
                                val bytes = zip.getInputStream(entry).use { it.readBytes() }
                                decodeTexture(texLoc, bytes)?.let { results[texLoc] = it }
                            }
                        }
                    } catch (e: Exception) {
                        TACZLegacy.logger.warn(MARKER, "Failed to decode textures from {}", file.name, e)
                    }
                }
            }
            futures.forEach { it.get() }
        } finally {
            executor.shutdown()
            runCatching { executor.awaitTermination(10, TimeUnit.SECONDS) }
        }
        pending.forEach { texLoc -> results[texLoc]?.let { registerPreloadedTexture(texLoc, it) } }
    }

    private fun loadTexturesParallelFromDirectory(root: File, neededTextures: Set<ResourceLocation>) {
        val pending = neededTextures.filter { !textures.containsKey(it) }
        if (pending.isEmpty()) {
            return
        }
        val results = ConcurrentHashMap<ResourceLocation, PreloadedTexture>()
        val threads = Runtime.getRuntime().availableProcessors().coerceIn(1, 4).coerceAtMost(pending.size)
        val executor = Executors.newFixedThreadPool(threads) { runnable ->
            Thread(runnable, "tacz-texture-decode").apply { isDaemon = true }
        }
        val chunkSize = (pending.size + threads - 1) / threads
        try {
            val futures = pending.chunked(chunkSize).map { chunk ->
                executor.submit {
                    for (texLoc in chunk) {
                        val path = root.toPath().resolve("assets/${texLoc.namespace}/${texLoc.path}")
                        if (!Files.isRegularFile(path)) continue
                        val bytes = runCatching { Files.readAllBytes(path) }.getOrNull() ?: continue
                        decodeTexture(texLoc, bytes)?.let { results[texLoc] = it }
                    }
                }
            }
            futures.forEach { it.get() }
        } finally {
            executor.shutdown()
            runCatching { executor.awaitTermination(10, TimeUnit.SECONDS) }
        }
        pending.forEach { texLoc -> results[texLoc]?.let { registerPreloadedTexture(texLoc, it) } }
    }

    private fun decodeTexture(id: ResourceLocation, bytes: ByteArray): PreloadedTexture? {
        val image = ImageIO.read(ByteArrayInputStream(bytes)) ?: run {
            TACZLegacy.logger.warn(MARKER, "Failed to decode image: {}", id)
            return null
        }
        val thumbnail = if (isAttachmentSlotTexture(id)) buildGuiSlotThumbnail(image) else null
        return PreloadedTexture(image, thumbnail)
    }

    private fun registerPreloadedTexture(id: ResourceLocation, preloaded: PreloadedTexture) {
        val textureManager: TextureManager = Minecraft.getMinecraft().textureManager
        val dynamicTexture = DynamicTexture(preloaded.image)
        textures[id] = textureManager.getDynamicTextureLocation("tacz_pack", dynamicTexture)
        textureImages[id] = preloaded.image
        if (preloaded.guiThumbnail != null) {
            val guiTexture = DynamicTexture(preloaded.guiThumbnail)
            guiSlotTextures[id] = textureManager.getDynamicTextureLocation("tacz_pack_gui_slot", guiTexture)
        }
    }

    // ------ RES-06: parallel model parse (CPU off-thread) ------

    /**
     * RES-06：geo 模型 JSON 的读取 + GSON 解析是纯 CPU 工作，按 4 线程分块后台执行；
     * 解析结果由主线程写回 `models`，不跨线程触碰模型/贴图状态。
     */
    private fun loadModelsParallelFromZip(file: File, neededModels: Set<ResourceLocation>) {
        val pending = neededModels.filter { !models.containsKey(it) }
        if (pending.isEmpty()) return
        val results = ConcurrentHashMap<ResourceLocation, ModelData>()
        val threads = Runtime.getRuntime().availableProcessors().coerceIn(1, 4).coerceAtMost(pending.size)
        val executor = Executors.newFixedThreadPool(threads) { runnable ->
            Thread(runnable, "tacz-model-parse").apply { isDaemon = true }
        }
        val chunkSize = (pending.size + threads - 1) / threads
        try {
            val futures = pending.chunked(chunkSize).map { chunk ->
                executor.submit {
                    try {
                        ZipFile(file).use { zip ->
                            for (modelLoc in chunk) {
                                val entry = zip.getEntry("assets/${modelLoc.namespace}/geo_models/${modelLoc.path}.json") ?: continue
                                val json = zip.getInputStream(entry).bufferedReader(StandardCharsets.UTF_8).use { it.readText() }
                                parseModel(modelLoc, json)?.let { results[modelLoc] = it }
                            }
                        }
                    } catch (e: Exception) {
                        TACZLegacy.logger.warn(MARKER, "Failed to parse models from {}", file.name, e)
                    }
                }
            }
            futures.forEach { it.get() }
        } finally {
            executor.shutdown()
            runCatching { executor.awaitTermination(15, TimeUnit.SECONDS) }
        }
        pending.forEach { modelLoc -> results[modelLoc]?.let { models[modelLoc] = it } }
    }

    private fun loadModelsParallelFromDirectory(root: File, neededModels: Set<ResourceLocation>) {
        val pending = neededModels.filter { !models.containsKey(it) }
        if (pending.isEmpty()) return
        val results = ConcurrentHashMap<ResourceLocation, ModelData>()
        val threads = Runtime.getRuntime().availableProcessors().coerceIn(1, 4).coerceAtMost(pending.size)
        val executor = Executors.newFixedThreadPool(threads) { runnable ->
            Thread(runnable, "tacz-model-parse").apply { isDaemon = true }
        }
        val chunkSize = (pending.size + threads - 1) / threads
        try {
            val futures = pending.chunked(chunkSize).map { chunk ->
                executor.submit {
                    for (modelLoc in chunk) {
                        val path = root.toPath().resolve("assets/${modelLoc.namespace}/geo_models/${modelLoc.path}.json")
                        if (!Files.isRegularFile(path)) continue
                        val json = runCatching {
                            Files.newBufferedReader(path, StandardCharsets.UTF_8).use { it.readText() }
                        }.getOrNull() ?: continue
                        parseModel(modelLoc, json)?.let { results[modelLoc] = it }
                    }
                }
            }
            futures.forEach { it.get() }
        } finally {
            executor.shutdown()
            runCatching { executor.awaitTermination(15, TimeUnit.SECONDS) }
        }
        pending.forEach { modelLoc -> results[modelLoc]?.let { models[modelLoc] = it } }
    }

    private fun parseModel(id: ResourceLocation, json: String): ModelData? {
        return try {
            val reader = JsonReader(StringReader(json))
            reader.isLenient = true
            val pojo = MODEL_GSON.fromJson<BedrockModelPOJO>(reader, BedrockModelPOJO::class.java)
            val version = BedrockVersion.fromPojo(pojo) ?: run {
                TACZLegacy.logger.warn(MARKER, "Unknown bedrock format version in model {}: {}", id, pojo.formatVersion)
                return null
            }
            ModelData(pojo, version)
        } catch (e: Exception) {
            TACZLegacy.logger.warn(MARKER, "Failed to parse bedrock model {}", id, e)
            null
        }
    }

    // ------ ZIP loading ------

    private fun loadFromZip(
        file: File,
        neededModels: Set<ResourceLocation>,
        neededTextures: Set<ResourceLocation>,
        neededAnimations: Set<ResourceLocation>,
    ) {
        // RES-06：贴图解码/模型解析在后台线程完成，主线程只做 DynamicTexture 注册。
        loadTexturesParallelFromZip(file, neededTextures)
        loadModelsParallelFromZip(file, neededModels)
        try {
            ZipFile(file).use { zip ->
                for (animLoc in neededAnimations) {
                    if (animations.containsKey(animLoc) || gltfAnimations.containsKey(animLoc)) continue
                    val bedrockPath = "assets/${animLoc.namespace}/animations/${animLoc.path}.animation.json"
                    val gltfPath = "assets/${animLoc.namespace}/animations/${animLoc.path}.gltf"
                    val bedrockEntry = zip.getEntry(bedrockPath)
                    val gltfEntry = zip.getEntry(gltfPath)
                    try {
                        when {
                            bedrockEntry != null -> {
                                val json = zip.getInputStream(bedrockEntry).bufferedReader(StandardCharsets.UTF_8).use { it.readText() }
                                loadAnimationFromJson(animLoc, json)
                            }
                            gltfEntry != null -> {
                                val json = zip.getInputStream(gltfEntry).bufferedReader(StandardCharsets.UTF_8).use { it.readText() }
                                loadGltfAnimationFromJson(animLoc, json) { uri ->
                                    val resolvedEntry = zip.getEntry(resolveAnimationBufferPath(animLoc, uri)) ?: return@loadGltfAnimationFromJson null
                                    zip.getInputStream(resolvedEntry).use { it.readBytes() }
                                }
                            }
                        }
                    } catch (e: Exception) {
                        TACZLegacy.logger.warn(MARKER, "Failed to load animation {} from {}", animLoc, file.name, e)
                    }
                }
            }
        } catch (e: Exception) {
            TACZLegacy.logger.warn(MARKER, "Failed to open pack zip: {}", file.name, e)
        }
    }

    // ------ Directory loading ------

    private fun loadFromDirectory(
        root: File,
        neededModels: Set<ResourceLocation>,
        neededTextures: Set<ResourceLocation>,
        neededAnimations: Set<ResourceLocation>,
    ) {
        // RES-06：贴图解码/模型解析在后台线程完成，主线程只做 DynamicTexture 注册。
        loadTexturesParallelFromDirectory(root, neededTextures)
        loadModelsParallelFromDirectory(root, neededModels)
        for (animLoc in neededAnimations) {
            if (animations.containsKey(animLoc) || gltfAnimations.containsKey(animLoc)) continue
            val bedrockPath = root.toPath().resolve("assets/${animLoc.namespace}/animations/${animLoc.path}.animation.json")
            val gltfPath = root.toPath().resolve("assets/${animLoc.namespace}/animations/${animLoc.path}.gltf")
            try {
                when {
                    Files.isRegularFile(bedrockPath) -> {
                        val json = Files.newBufferedReader(bedrockPath, StandardCharsets.UTF_8).use { it.readText() }
                        loadAnimationFromJson(animLoc, json)
                    }
                    Files.isRegularFile(gltfPath) -> {
                        val json = Files.newBufferedReader(gltfPath, StandardCharsets.UTF_8).use { it.readText() }
                        loadGltfAnimationFromJson(animLoc, json) { uri ->
                            val resolved = root.toPath().resolve(resolveAnimationBufferPath(animLoc, uri))
                            if (Files.isRegularFile(resolved)) Files.readAllBytes(resolved) else null
                        }
                    }
                }
            } catch (e: Exception) {
                TACZLegacy.logger.warn(MARKER, "Failed to load animation {} from dir {}", animLoc, root.name, e)
            }
        }
    }

    // ------ Model parsing ------

    private fun loadModelFromJson(id: ResourceLocation, json: String) {
        try {
            val reader = JsonReader(StringReader(json))
            reader.isLenient = true
            val pojo = MODEL_GSON.fromJson<BedrockModelPOJO>(reader, BedrockModelPOJO::class.java)
            val version = BedrockVersion.fromPojo(pojo) ?: run {
                TACZLegacy.logger.warn(MARKER, "Unknown bedrock format version in model {}: {}", id, pojo.formatVersion)
                return
            }
            models[id] = ModelData(pojo, version)
        } catch (e: Exception) {
            // C6：format_version 写成 "1.x.0"/"1..0" 时 BedrockVersion.isNewVersion 的
            // Integer.parseInt 会抛 NumberFormatException，上游同样会抛。
            // 一个坏模型不该让整轮资源加载中断 —— 降级为"该模型不可用"并留一条可定位的警告。
            // 异常对象作为最后一个参数传入，保留堆栈（否则 NPE 只会记成 ": null"）。
            TACZLegacy.logger.warn(MARKER, "Failed to parse bedrock model {}", id, e)
        }
    }

    // ------ Texture loading ------

    private fun loadTextureFromStream(id: ResourceLocation, stream: InputStream) {
        val image: BufferedImage = ImageIO.read(stream) ?: run {
            TACZLegacy.logger.warn(MARKER, "Failed to decode image: {}", id)
            return
        }
        val dynamicTexture = DynamicTexture(image)
        val textureManager: TextureManager = Minecraft.getMinecraft().textureManager
        // Register with a unique location under tacz_dynamic namespace to avoid collision
        val registeredLoc = textureManager.getDynamicTextureLocation("tacz_pack", dynamicTexture)
        textures[id] = registeredLoc
        textureImages[id] = image
        if (isAttachmentSlotTexture(id)) {
            val guiTexture = DynamicTexture(buildGuiSlotThumbnail(image))
            guiSlotTextures[id] = textureManager.getDynamicTextureLocation("tacz_pack_gui_slot", guiTexture)
        }
    }

    private fun isAttachmentSlotTexture(id: ResourceLocation): Boolean = id.path.startsWith("attachment/slot/")

    private fun buildGuiSlotThumbnail(source: BufferedImage): BufferedImage {
        val bled = bleedTransparentPixelRgb(source)
        val thumbnail = BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB)
        val graphics = thumbnail.createGraphics()
        graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR)
        graphics.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_SPEED)
        graphics.drawImage(bled, 0, 0, 16, 16, null)
        graphics.dispose()
        return bleedTransparentPixelRgb(thumbnail)
    }

    private fun bleedTransparentPixelRgb(source: BufferedImage): BufferedImage {
        val width = source.width
        val height = source.height
        val pixels = IntArray(width * height)
        val visited = BooleanArray(width * height)
        val queue = ArrayDeque<Int>()

        for (y in 0 until height) {
            for (x in 0 until width) {
                val index = y * width + x
                val argb = source.getRGB(x, y)
                pixels[index] = argb
                if (((argb ushr 24) and 0xFF) > 0) {
                    visited[index] = true
                    queue.addLast(index)
                }
            }
        }

        while (!queue.isEmpty()) {
            val index = queue.removeFirst()
            val x = index % width
            val y = index / width
            val rgb = pixels[index] and 0x00FFFFFF

            if (x > 0) {
                val left = index - 1
                if (!visited[left]) {
                    visited[left] = true
                    pixels[left] = rgb
                    queue.addLast(left)
                }
            }
            if (x + 1 < width) {
                val right = index + 1
                if (!visited[right]) {
                    visited[right] = true
                    pixels[right] = rgb
                    queue.addLast(right)
                }
            }
            if (y > 0) {
                val up = index - width
                if (!visited[up]) {
                    visited[up] = true
                    pixels[up] = rgb
                    queue.addLast(up)
                }
            }
            if (y + 1 < height) {
                val down = index + width
                if (!visited[down]) {
                    visited[down] = true
                    pixels[down] = rgb
                    queue.addLast(down)
                }
            }
        }

        val result = BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB)
        result.setRGB(0, 0, width, height, pixels, 0, width)
        return result
    }

    // ------ Animation parsing ------

    private fun loadAnimationFromJson(id: ResourceLocation, json: String) {
        val reader = JsonReader(StringReader(json))
        reader.isLenient = true
        val animFile = ANIMATION_GSON.fromJson<BedrockAnimationFile>(reader, BedrockAnimationFile::class.java)
        if (animFile?.animations == null || animFile.animations.isEmpty()) {
            TACZLegacy.logger.warn(MARKER, "Animation file has no animations: {}", id)
            return
        }
        animations[id] = animFile
        for ((animationName, animation) in animFile.animations) {
            val soundEffects = animation.soundEffects ?: continue
            for (entry in soundEffects.keyframes.double2ObjectEntrySet()) {
                registerSoundReference(
                    soundId = entry.value,
                    sourceType = "animation-keyframe",
                    ownerId = id,
                    key = "$animationName@${entry.doubleKey}",
                )
            }
        }
    }

    private fun loadGltfAnimationFromJson(
        id: ResourceLocation,
        json: String,
        resolver: (String) -> ByteArray?,
    ) {
        val gltfAnimation = GltfAnimationParser.parse(json) { uri -> resolver(uri) }
        if (gltfAnimation.animations.isEmpty()) {
            TACZLegacy.logger.warn(MARKER, "glTF animation file has no animations: {}", id)
            return
        }
        gltfAnimations[id] = gltfAnimation
    }

    private fun resolveAnimationBufferPath(id: ResourceLocation, uri: String): String {
        val normalized = uri.replace('\\', '/').removePrefix("./")
        if (normalized.contains(':')) {
            val resource = ResourceLocation(normalized)
            return "assets/${resource.namespace}/animations/${resource.path}"
        }
        val baseDir = id.path.substringBeforeLast('/', "")
        val resolved = if (baseDir.isEmpty()) normalized else "$baseDir/$normalized"
        return "assets/${id.namespace}/animations/$resolved"
    }

    // ------ Script loading ------

    private fun createSecureGlobals(): Globals {
        val globals = Globals()
        globals.load(JseBaseLib())
        globals.load(PackageLib())
        globals.load(Bit32Lib())
        globals.load(TableLib())
        globals.load(org.luaj.vm2.lib.StringLib())
        globals.load(JseMathLib())
        LuaC.install(globals)
        // 建立沙盒：枪包脚本只能通过 require 引用其它枪包脚本，不允许读取/执行本地文件
        globals.set("dofile", LuaValue.NIL)
        globals.set("loadfile", LuaValue.NIL)
        // S9 F01：require 搜索器截断为仅 preload——默认的文件/Java 类搜索器允许
        // require("os")/("io")/("luajava") 恢复系统库，必须摘除（安全记录 2026-11-12 F01）。
        com.tacz.legacy.common.resource.LuaSandbox.hardenRequireToPreload(globals)
        return globals
    }

    private fun loadScriptFromSource(id: ResourceLocation, source: String) {
        val globals = createSecureGlobals()
        for (lib in luaLibraries) {
            lib.install(globals)
        }
        // Install previously loaded scripts as require()-able modules.
        // Gun pack scripts use require("{namespace}_{path}") to reference each other.
        val preload = globals.get("package").get("preload")
        if (preload is LuaTable) {
            for ((scriptId, scriptTable) in scripts) {
                val requireName = "${scriptId.namespace}_${scriptId.path}"
                preload.set(requireName, object : org.luaj.vm2.lib.ZeroArgFunction() {
                    override fun call(): LuaValue = scriptTable
                })
            }
        }
        val chunk = globals.load(source, id.toString())
        val result = chunk.call()
        if (result is LuaTable) {
            // Also mirror constants onto the returned script table for compatibility
            // with scripts that access them through `self`/`this` instead of globals.
            for (lib in luaLibraries) {
                lib.install(result)
            }
            scripts[id] = result
        } else {
            TACZLegacy.logger.warn(MARKER, "Script {} did not return a table", id)
        }
    }

    /**
     * Resolve all pending script sources with a dependency-aware retry loop.
     * Scripts may require() other scripts; we load repeatedly until no progress is made.
     */
    private fun resolveAllScripts() {
        val remaining = LinkedHashMap(pendingScriptSources)
        val lastErrors = LinkedHashMap<ResourceLocation, String>()
        var lastSize = -1
        while (remaining.isNotEmpty() && remaining.size != lastSize) {
            lastSize = remaining.size
            val iterator = remaining.entries.iterator()
            while (iterator.hasNext()) {
                val (id, source) = iterator.next()
                try {
                    loadScriptFromSource(id, source)
                    iterator.remove()
                    lastErrors.remove(id)
                } catch (e: Exception) {
                    // 多数是「require 的脚本还没加载」，下一轮会重试；
                    // 但也要把最后的错误留下来，否则真正的原因（语法错、模块名不匹配）完全看不见。
                    lastErrors[id] = "${e.javaClass.simpleName}: ${e.message}"
                }
            }
        }
        if (remaining.isNotEmpty()) {
            for (id in remaining.keys) {
                TACZLegacy.logger.warn(
                    MARKER,
                    "Script {} could not be resolved (unmet require dependency): {}",
                    id,
                    lastErrors[id] ?: "no error recorded",
                )
            }
        }
        pendingScriptSources.clear()
    }
}

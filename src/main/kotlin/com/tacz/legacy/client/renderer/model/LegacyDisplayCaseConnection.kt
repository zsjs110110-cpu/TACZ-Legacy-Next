package com.tacz.legacy.client.renderer.model

import net.minecraft.block.state.IBlockState
import net.minecraft.client.renderer.block.model.BakedQuad
import net.minecraft.client.renderer.block.model.IBakedModel
import net.minecraft.client.renderer.block.model.ItemCameraTransforms
import net.minecraft.client.renderer.block.model.ItemOverrideList
import net.minecraft.client.renderer.texture.TextureAtlasSprite
import net.minecraft.client.renderer.vertex.VertexFormat
import net.minecraft.util.EnumFacing
import net.minecraft.util.ResourceLocation
import net.minecraftforge.client.model.ICustomModelLoader
import net.minecraftforge.client.model.IModel
import net.minecraftforge.client.model.ModelLoaderRegistry
import net.minecraftforge.common.model.IModelState
import net.minecraftforge.common.property.IUnlistedProperty
import net.minecraftforge.fml.relauncher.Side
import net.minecraftforge.fml.relauncher.SideOnly
import org.apache.logging.log4j.LogManager
import java.util.function.Function

/**
 * S7 换包工程：展示柜连接渲染（上游 1.2.0 的 multipart 拼接墙在 1.12.2 的等价实现）。
 *
 * 上游用 blockstate 的 left/right/up/down 四连接属性 + multipart 静态组合 16 种边框/玻璃形态。
 * 1.12.2 的 block meta 只有 4 bit（facing 2 + locked 1 + 四连接 4 = 7 bit 超预算，S5 审计 F1 已把
 * 连接数据移入 TileEntity），所以 blockstate 层无法表达连接属性。
 *
 * 等价路径（Forge 1.12 标准做法，CTM 同族）：
 * - Block 用 ExtendedBlockState 暴露 4 个 unlisted 连接属性（不占 meta、不进存档），
 *   getExtendedState 渲染时按"邻居是否同朝向展示柜"动态推导（TE 持久连接优先）；
 * - 自定义 IModel（blockstates 指向 tacz:block/gun_display_case）bake 出 [ConnectedCaseBakedModel]，
 *   getQuads 按 unlisted 连接组合边框与玻璃子模型，复刻上游 multipart 的 16 组合矩阵。
 *
 * 差异登记（UPSTREAM-DIFF §11）：连接由渲染时邻居推导+TE 持久数据（上游存 blockstate 属性）；
 * multipart 的 y 旋转语义由 blockstate 变体的 IModelState 传播进子模型 bake。
 */
@SideOnly(Side.CLIENT)
public object LegacyDisplayCaseConnection {
    private val logger = LogManager.getLogger("TACZLegacy")

    /** blockstates json 中指向的自定义模型位置（variant 裸名 gun_display_case；加载器两种路径形态都收）。 */
    public val MODEL_LOCATION: ResourceLocation = ResourceLocation("tacz", "block/gun_display_case")

    private fun isModelLocation(location: ResourceLocation): Boolean =
        location.namespace == "tacz" &&
            (location.path == "block/gun_display_case" || location.path == "gun_display_case")

    /** unlisted 连接属性（定义在 common 侧，专用服方块构造不加载客户端类；此处仅保留别名）。 */
    public val CONNECTED_LEFT: IUnlistedProperty<Boolean> =
        com.tacz.legacy.common.block.LegacyDisplayCaseConnectionProperties.CONNECTED_LEFT
    public val CONNECTED_RIGHT: IUnlistedProperty<Boolean> =
        com.tacz.legacy.common.block.LegacyDisplayCaseConnectionProperties.CONNECTED_RIGHT
    public val CONNECTED_UP: IUnlistedProperty<Boolean> =
        com.tacz.legacy.common.block.LegacyDisplayCaseConnectionProperties.CONNECTED_UP
    public val CONNECTED_DOWN: IUnlistedProperty<Boolean> =
        com.tacz.legacy.common.block.LegacyDisplayCaseConnectionProperties.CONNECTED_DOWN

    /** 恒定子模型（所有朝向都有）。 */
    private const val CORE = "display_case_core"
    private const val BACK_PANEL = "display_case_back_panel"

    /** 上游 multipart 的 16 组合边框矩阵（left/right/up/down → 边框条模型列表）。 */
    internal val FRAME_MATRIX: Map<Int, List<String>> = buildFrameMatrix()

    /** 上游 multipart 的 16 组合玻璃矩阵（locked=true 时附加的单个玻璃模型）。 */
    internal val GLASS_MATRIX: Map<Int, String> = buildGlassMatrix()

    private fun mask(left: Boolean, right: Boolean, up: Boolean, down: Boolean): Int =
        (if (left) 1 else 0) or (if (right) 2 else 0) or (if (up) 4 else 0) or (if (down) 8 else 0)

    private fun buildFrameMatrix(): Map<Int, List<String>> {
        val m = mutableMapOf<Int, List<String>>()
        fun put(left: Boolean, right: Boolean, up: Boolean, down: Boolean, vararg pieces: String) {
            m[mask(left, right, up, down)] = pieces.toList()
        }
        // 逐条翻译上游 gun_display_case.json multipart（facing=north 段，其余朝向靠变体 IModelState 旋转）。
        put(false, false, false, false, "display_case_corner_right_up", "display_case_corner_left_up", "display_case_corner_right_down", "display_case_corner_left_down")
        put(true, false, false, false, "display_case_corner_left_up", "display_case_corner_left_down")
        put(false, true, false, false, "display_case_corner_right_up", "display_case_corner_right_down")
        put(true, true, false, false, "display_case_edge_up", "display_case_edge_down")
        put(false, false, true, false, "display_case_corner_right_down", "display_case_corner_left_down")
        put(true, false, true, false, "display_case_corner_left_down")
        put(false, true, true, false, "display_case_corner_right_down")
        put(true, true, true, false, "display_case_edge_down")
        put(false, false, false, true, "display_case_corner_right_up", "display_case_corner_left_up")
        put(true, false, false, true, "display_case_corner_left_up")
        put(false, true, false, true, "display_case_corner_right_up")
        put(true, true, false, true, "display_case_edge_up")
        put(false, false, true, true, "display_case_edge_right", "display_case_edge_left")
        put(true, false, true, true, "display_case_edge_left")
        put(false, true, true, true, "display_case_edge_right")
        put(true, true, true, true)
        return m
    }

    private fun buildGlassMatrix(): Map<Int, String> {
        val m = mutableMapOf<Int, String>()
        fun put(left: Boolean, right: Boolean, up: Boolean, down: Boolean, piece: String) {
            m[mask(left, right, up, down)] = piece
        }
        // 逐条翻译上游 glass 段（locked=true 才附加；left=true 用 glass_single_right——上游如此命名，照抄）。
        put(false, false, false, false, "display_case_glass_single")
        put(true, false, false, false, "display_case_glass_single_right")
        put(false, true, false, false, "display_case_glass_single_left")
        put(true, true, false, false, "display_case_glass_single_center_horizontal")
        put(false, false, true, false, "display_case_glass_single_up")
        put(true, false, true, false, "display_case_glass_corner_left_down")
        put(false, true, true, false, "display_case_glass_corner_right_down")
        put(true, true, true, false, "display_case_glass_edge_right")
        put(false, false, false, true, "display_case_glass_single_down")
        put(true, false, false, true, "display_case_glass_corner_left_up")
        put(false, true, false, true, "display_case_glass_corner_right_up")
        put(true, true, false, true, "display_case_glass_edge_left")
        put(false, false, true, true, "display_case_glass_single_center_vertical")
        put(true, false, true, true, "display_case_glass_edge_left")
        put(false, true, true, true, "display_case_glass_edge_right")
        put(true, true, true, true, "display_case_glass_center")
        return m
    }

    /** 边框条选择（纯函数，供单测锁定上游矩阵）。 */
    internal fun framePiecesFor(left: Boolean, right: Boolean, up: Boolean, down: Boolean): List<String> =
        FRAME_MATRIX.getValue(mask(left, right, up, down))

    /** 玻璃选择（纯函数）。 */
    internal fun glassPieceFor(left: Boolean, right: Boolean, up: Boolean, down: Boolean): String =
        GLASS_MATRIX.getValue(mask(left, right, up, down))

    /** 组合出的完整子模型清单（含恒定件；玻璃按 locked 决定）。 */
    internal fun pieceIdsFor(left: Boolean, right: Boolean, up: Boolean, down: Boolean, locked: Boolean): List<String> {
        val pieces = mutableListOf(CORE, BACK_PANEL)
        pieces += framePiecesFor(left, right, up, down)
        if (locked) {
            pieces += glassPieceFor(left, right, up, down)
        }
        return pieces
    }

    private fun modelLocation(piece: String): ResourceLocation = ResourceLocation("tacz", "block/$piece")

    /** 子模型 id 全集（IModel 依赖/贴图声明与 bake 用）。 */
    private val ALL_PIECES: List<String> = buildSet {
        add(CORE)
        add(BACK_PANEL)
        FRAME_MATRIX.values.forEach { addAll(it) }
        addAll(GLASS_MATRIX.values)
    }.sorted()

    internal fun allPieceLocations(): List<ResourceLocation> = ALL_PIECES.map(::modelLocation)

    /** ICustomModelLoader：接手 tacz:block/gun_display_case 的加载。 */
    @SideOnly(Side.CLIENT)
    public class Loader : ICustomModelLoader {
        override fun onResourceManagerReload(resourceManager: net.minecraft.client.resources.IResourceManager): Unit {
            // 连接矩阵是代码常量，无需响应资源重载。
        }

        override fun accepts(modelLocation: ResourceLocation): Boolean = isModelLocation(modelLocation)

        override fun loadModel(modelLocation: ResourceLocation): IModel = ConnectedCaseModel()
    }

    /** IModel：声明子模型依赖并把 bake 交给组合模型（变体 y 旋转经 state 传播进子模型 bake）。 */
    @SideOnly(Side.CLIENT)
    public class ConnectedCaseModel : IModel {
        override fun getDependencies(): MutableCollection<ResourceLocation> =
            allPieceLocations().toMutableList()

        override fun getTextures(): MutableCollection<ResourceLocation> {
            val textures = mutableSetOf<ResourceLocation>()
            for (dep in allPieceLocations()) {
                textures.addAll(ModelLoaderRegistry.getModelOrMissing(dep).textures)
            }
            return textures
        }

        override fun bake(
            state: IModelState,
            format: VertexFormat,
            bakedTextureGetter: Function<ResourceLocation, TextureAtlasSprite>,
        ): IBakedModel {
            val baked = mutableMapOf<String, IBakedModel>()
            for (dep in allPieceLocations()) {
                val piece = dep.path.removePrefix("block/")
                baked[piece] = ModelLoaderRegistry.getModelOrMissing(dep).bake(state, format, bakedTextureGetter)
            }
            val core = baked.getValue(CORE)
            logger.info("Baked connected display case model: {} pieces, core={}", baked.size, core.javaClass.simpleName)
            return ConnectedCaseBakedModel(baked, core)
        }
    }

    /** IBakedModel：getQuads 按 unlisted 连接与 locked 动态组合子模型。 */
    @SideOnly(Side.CLIENT)
    public class ConnectedCaseBakedModel(
        private val pieces: Map<String, IBakedModel>,
        private val core: IBakedModel,
    ) : IBakedModel {
        private fun connectionMask(state: IBlockState?): Int? {
            val extended = state as? net.minecraftforge.common.property.IExtendedBlockState ?: return null
            val left = extended.getValue(CONNECTED_LEFT) ?: false
            val right = extended.getValue(CONNECTED_RIGHT) ?: false
            val up = extended.getValue(CONNECTED_UP) ?: false
            val down = extended.getValue(CONNECTED_DOWN) ?: false
            return mask(left, right, up, down)
        }

        private fun isLocked(state: IBlockState?): Boolean {
            val state = state ?: return false
            // LOCKED 是 listed property；无该属性（物品形态）时按默认锁定观感处理。
            return state.properties.keys.firstOrNull { it.name == "locked" }
                ?.let { state.getValue(it as net.minecraft.block.properties.PropertyBool) } ?: false
        }

        private fun activePieceModels(state: IBlockState?): List<IBakedModel> {
            val maskValue = connectionMask(state)
            if (maskValue == null) {
                // 无 unlisted 数据（物品等）：单柜+玻璃，与 blockstate 变体默认观感一致。
                return listOfNotNull(pieces[CORE], pieces[BACK_PANEL], pieces[GLASS_MATRIX.getValue(0)])
            }
            val locked = isLocked(state)
            val left = maskValue and 1 != 0
            val right = maskValue and 2 != 0
            val up = maskValue and 4 != 0
            val down = maskValue and 8 != 0
            return pieceIdsFor(left, right, up, down, locked).mapNotNull { pieces[it] }
        }

        override fun getQuads(state: IBlockState?, side: EnumFacing?, rand: Long): MutableList<BakedQuad> {
            val result = mutableListOf<BakedQuad>()
            for (model in activePieceModels(state)) {
                result.addAll(model.getQuads(state, side, rand))
            }
            return result
        }

        override fun isAmbientOcclusion(): Boolean = core.isAmbientOcclusion

        override fun isGui3d(): Boolean = core.isGui3d

        override fun isBuiltInRenderer(): Boolean = core.isBuiltInRenderer

        override fun getParticleTexture(): TextureAtlasSprite? = core.particleTexture

        override fun getItemCameraTransforms(): ItemCameraTransforms = core.itemCameraTransforms

        override fun getOverrides(): ItemOverrideList = core.overrides

        override fun handlePerspective(cameraTransformType: ItemCameraTransforms.TransformType): org.apache.commons.lang3.tuple.Pair<IBakedModel, javax.vecmath.Matrix4f> {
            @Suppress("UNCHECKED_CAST")
            val result = core.handlePerspective(cameraTransformType)
                as org.apache.commons.lang3.tuple.Pair<IBakedModel, javax.vecmath.Matrix4f>
            return result
        }
    }

    /** 简单 unlisted 布尔属性（1.12 Forge 无现成实现）。 */
    private class UnlistedBoolean(private val propertyName: String) : IUnlistedProperty<Boolean> {
        override fun getName(): String = propertyName

        // 必须返回装箱类型 java.lang.Boolean：Kotlin `Boolean::class.java` 是 primitive boolean.class，
        // Forge ExtendedStateImplementation.getValue 会用 Class.cast(装箱值) —— primitive Class 对装箱值
        // 直接抛 ClassCastException: Cannot cast java.lang.Boolean to boolean。
        @Suppress("PLATFORM_CLASS_MISMATCH")
        override fun getType(): Class<Boolean> = java.lang.Boolean::class.java as Class<Boolean>

        override fun isValid(value: Boolean?): Boolean = true

        override fun valueToString(value: Boolean?): String = value?.toString() ?: "null"
    }
}

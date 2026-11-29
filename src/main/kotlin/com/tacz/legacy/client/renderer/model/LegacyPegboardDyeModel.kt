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
import net.minecraftforge.common.property.IExtendedBlockState
import net.minecraftforge.common.property.IUnlistedProperty
import net.minecraftforge.fml.relauncher.Side
import net.minecraftforge.fml.relauncher.SideOnly
import java.util.function.Function

/**
 * S6 F17：挂板染色视觉（上游 dyed=true 用 grayscale 贴图 dyed 模型 + blockstate dyed 属性切换）。
 *
 * 1.12.2 的 block meta 只有 4 bit（facing 2 + shape 2 已满，S5 审计 F1 已把 DYED 属性删除），
 * blockstate 层无法区分染色态，所以染色模型切换走渲染期动态路径：
 * - Block 用 ExtendedBlockState 暴露 unlisted COLOR 属性（GunPegboardTileEntity.color，-1=未染色）；
 * - 本加载器接手 4 个挂板模型位置，bake 出正常+dyed 双份子模型；
 * - getQuads 按 COLOR：>=0 用 dyed 模型（grayscale 贴图 + faces tintindex:0），<0 用正常模型。
 * - BlockColors 按 COLOR 给 tintIndex 0 上色（未染色返回白色恒等）。
 *
 * 差异登记（UPSTREAM-DIFF §12）：上游染色是 blockstate dyed 属性直选 dyed 模型；
 * 本侧为 unlisted 属性 + BakedModel 动态切换（meta 4bit 限制），视觉等价。
 * 物品侧染色视觉（物品模型 tint）上游同样未实现（放置后才见色），不做。
 */
@SideOnly(Side.CLIENT)
public object LegacyPegboardDyeModel {

    /** Forge 解析 blockstate 的子模型路径时依次加 block/ 和 models/。 */
    private const val VARIANT_MODEL_PREFIX = "models/block/pegboard_dye/"
    private val BASE_NAMES = listOf("gun_pegboard", "gun_pegboard_corner", "glow_gun_pegboard", "glow_gun_pegboard_corner")

    /** 未染色标记（与 GunPegboardTileEntity.color 的无色语义一致）。 */
    public const val NO_COLOR: Int = -1

    /** unlisted 染色属性（定义在 LegacyGunPegboardBlock 的 common 层，渲染期由 getExtendedState 填充）。 */
    public val COLOR: net.minecraftforge.common.property.IUnlistedProperty<Int> =
        com.tacz.legacy.common.block.LegacyGunPegboardBlock.PEGBOARD_COLOR

    private fun variantBase(location: ResourceLocation): String? {
        if (location.namespace != "tacz" || !location.path.startsWith(VARIANT_MODEL_PREFIX)) {
            return null
        }
        return location.path.removePrefix(VARIANT_MODEL_PREFIX).takeIf(BASE_NAMES::contains)
    }

    private fun modelLocation(base: String): ResourceLocation = ResourceLocation("tacz", "block/$base")

    internal fun dyedLocation(base: String): ResourceLocation = modelLocation("${base}_dyed")

    @SideOnly(Side.CLIENT)
    public class Loader : ICustomModelLoader {
        override fun onResourceManagerReload(resourceManager: net.minecraft.client.resources.IResourceManager): Unit {
        }

        // 让 Forge 先解析方块变体，再把旋转状态传给染色子模型。
        override fun accepts(modelLocation: ResourceLocation): Boolean = variantBase(modelLocation) != null

        override fun loadModel(modelLocation: ResourceLocation): IModel =
            PegboardDyeModel(requireNotNull(variantBase(modelLocation)))
    }

    /** IModel：依赖=自身正常模型（保留原 json 语义）+dyed 模型。 */
    @SideOnly(Side.CLIENT)
    public class PegboardDyeModel(private val base: String) : IModel {
        public val normalLocation: ResourceLocation = modelLocation(base)
        public val dyedLocation: ResourceLocation = dyedLocation(base)

        override fun getDependencies(): MutableCollection<ResourceLocation> =
            mutableListOf(normalLocation, dyedLocation)

        override fun getTextures(): MutableCollection<ResourceLocation> {
            val textures = mutableSetOf<ResourceLocation>()
            for (dep in getDependencies()) {
                textures.addAll(ModelLoaderRegistry.getModelOrMissing(dep).textures)
            }
            return textures
        }

        override fun bake(
            state: IModelState,
            format: VertexFormat,
            bakedTextureGetter: Function<ResourceLocation, TextureAtlasSprite>,
        ): IBakedModel {
            val normal = ModelLoaderRegistry.getModelOrMissing(normalLocation).bake(state, format, bakedTextureGetter)
            val dyed = ModelLoaderRegistry.getModelOrMissing(dyedLocation).bake(state, format, bakedTextureGetter)
            return PegboardDyeBakedModel(base, normal, dyed)
        }
    }

    /** IBakedModel：按 unlisted COLOR 在正常/dyed 间切换。 */
    @SideOnly(Side.CLIENT)
    public class PegboardDyeBakedModel(
        private val base: String,
        private val normal: IBakedModel,
        private val dyed: IBakedModel,
    ) : IBakedModel {

        private fun colorOf(state: IBlockState?): Int {
            val extended = state as? IExtendedBlockState ?: return NO_COLOR
            return extended.getValue(COLOR) ?: NO_COLOR
        }

        override fun getQuads(state: IBlockState?, side: EnumFacing?, rand: Long): MutableList<BakedQuad> {
            val model = if (colorOf(state) >= 0) dyed else normal
            return model.getQuads(state, side, rand)
        }

        override fun isAmbientOcclusion(): Boolean = normal.isAmbientOcclusion

        override fun isGui3d(): Boolean = normal.isGui3d

        override fun isBuiltInRenderer(): Boolean = normal.isBuiltInRenderer

        override fun getParticleTexture(): TextureAtlasSprite? = normal.particleTexture

        override fun getItemCameraTransforms(): ItemCameraTransforms = normal.itemCameraTransforms

        override fun getOverrides(): ItemOverrideList = normal.overrides

        override fun handlePerspective(cameraTransformType: ItemCameraTransforms.TransformType): org.apache.commons.lang3.tuple.Pair<IBakedModel, javax.vecmath.Matrix4f> {
            @Suppress("UNCHECKED_CAST")
            return normal.handlePerspective(cameraTransformType)
                as org.apache.commons.lang3.tuple.Pair<IBakedModel, javax.vecmath.Matrix4f>
        }
    }
}

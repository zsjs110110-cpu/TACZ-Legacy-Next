package com.tacz.legacy.integration.jei

import com.tacz.legacy.common.inventory.GunSmithTableContainer
import mezz.jei.api.gui.IRecipeLayout
import mezz.jei.api.recipe.transfer.IRecipeTransferError
import mezz.jei.api.recipe.transfer.IRecipeTransferHandler
import mezz.jei.api.recipe.transfer.IRecipeTransferHandlerHelper
import net.minecraft.client.resources.I18n
import net.minecraft.entity.player.EntityPlayer
import net.minecraft.inventory.Container

/**
 * S5.2：工作台配方的 JEI transfer（对齐上游 GunSmithTableTransferHandler 的"只选中"语义）。
 *
 * 上游（JEI 15）在 doTransfer 里调 `container.requestRecipeSelection(recipeId)`，配方选中请求
 * 由工作台界面在 JEI 恢复父屏时消费；本侧 JEI 4.x 的 [IRecipeTransferHandler.transferRecipe]
 * 同样发生在配方页（JEI 处理完返回后回到容器界面），因此等价落地：
 * - 工作台从玩家背包合成，transfer **不搬物品**，只排队选中请求并返回 null（JEI 关闭配方页）；
 * - 配方不在该工作台的 tab 里时返回 userError（jei.tacz.gun_smith_table.recipe_unavailable）。
 *
 * 分类绑定布局与配方 ID，允许显示结果相同的配方分别选中。
 */
@Suppress("UNCHECKED_CAST")
public class GunSmithTableTransferHandler(
    private val transferHelper: IRecipeTransferHandlerHelper,
) : IRecipeTransferHandler<Container> {

    override fun getContainerClass(): Class<Container> = GunSmithTableContainer::class.java as Class<Container>

    override fun transferRecipe(
        container: Container,
        recipeLayout: IRecipeLayout,
        player: EntityPlayer,
        maxTransfer: Boolean,
        doTransfer: Boolean,
    ): IRecipeTransferError? {
        val tableContainer = container as? GunSmithTableContainer ?: return transferHelper.createInternalError()
        val recipeId = GunSmithTableCategory.getRecipeId(recipeLayout) ?: return transferHelper.createInternalError()
        if (!tableContainer.canSelectRecipe(recipeId)) {
            return transferHelper.createUserErrorWithTooltip(I18n.format(RECIPE_UNAVAILABLE_KEY))
        }
        if (doTransfer) {
            tableContainer.requestRecipeSelection(recipeId)
        }
        return null
    }

    private companion object {
        private const val RECIPE_UNAVAILABLE_KEY: String = "jei.tacz.gun_smith_table.recipe_unavailable"
    }
}

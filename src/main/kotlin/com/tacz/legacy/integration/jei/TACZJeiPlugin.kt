package com.tacz.legacy.integration.jei

import com.tacz.legacy.api.gunsmith.GunSmithRecipes
import com.tacz.legacy.api.DefaultAssets
import com.tacz.legacy.common.item.LegacyItems
import com.tacz.legacy.client.resource.TACZClientAssetManager
import com.tacz.legacy.common.resource.TACZGunPackRuntimeRegistry
import com.tacz.legacy.integration.jei.query.*
import mezz.jei.api.IJeiRuntime
import mezz.jei.api.IModPlugin
import mezz.jei.api.recipe.IRecipeWrapper
import net.minecraft.util.ResourceLocation
import mezz.jei.api.IModRegistry
import mezz.jei.api.ISubtypeRegistry
import mezz.jei.api.recipe.IRecipeCategoryRegistration
import mezz.jei.api.JEIPlugin
import net.minecraft.item.ItemStack
import net.minecraft.nbt.NBTTagCompound

/**
 * JEI / HEI 兼容。
 *
 * 枪械、弹药、配件、弹药盒与工作台都只用一个物品 ID，具体种类保存在 NBT 中。
 * 不注册子类型时 JEI 会把它们全部当作同一个物品合并显示（列表中只剩一把枪/一种弹药）。
 * 只有安装了 JEI/HEI 时该类才会被加载。
 */
@JEIPlugin
public class TACZJeiPlugin : IModPlugin {
    override fun registerItemSubtypes(subtypeRegistry: ISubtypeRegistry) {
        subtypeRegistry.registerSubtypeInterpreter(LegacyItems.MODERN_KINETIC_GUN) { stack ->
            LegacyItems.MODERN_KINETIC_GUN.getGunId(stack).toString()
        }
        subtypeRegistry.registerSubtypeInterpreter(LegacyItems.AMMO) { stack ->
            LegacyItems.AMMO.getAmmoId(stack).toString()
        }
        subtypeRegistry.registerSubtypeInterpreter(LegacyItems.ATTACHMENT) { stack ->
            LegacyItems.ATTACHMENT.getAttachmentId(stack).toString()
        }
        subtypeRegistry.registerSubtypeInterpreter(LegacyItems.AMMO_BOX) { stack ->
            ammoBoxSubtype(stack)
        }
        GunSmithJeiWorkbenches.shellItems.forEach { item ->
            subtypeRegistry.registerSubtypeInterpreter(item) { stack -> item.getBlockId(stack).toString() }
        }
    }

    private fun ammoBoxSubtype(stack: ItemStack): String {
        val item = LegacyItems.AMMO_BOX
        return when {
            item.isAllTypeCreative(stack) -> "all_type_creative"
            item.isCreative(stack) -> "creative"
            else -> "level_${item.getAmmoLevel(stack)}"
        }
    }

    private data class Workbench(val blockId: ResourceLocation, val catalysts: List<ItemStack>) {
        val uid = if (blockId == DefaultAssets.DEFAULT_BLOCK_ID) GunSmithTableCategory.UID
            else "tacz.workbench.$blockId"
    }

    private var benches = emptyList<Workbench>()
    private data class RecipeKey(val uid: String, val content: List<Any?>)

    private var installed: Set<RecipeKey> = emptySet()
    private val knownWrappers = HashMap<RecipeKey, IRecipeWrapper>()

    override fun registerCategories(categoryRegistration: IRecipeCategoryRegistration) {
        val guiHelper = categoryRegistration.jeiHelpers.guiHelper
        val snapshot = TACZGunPackRuntimeRegistry.getSnapshot()
        benches = GunSmithJeiWorkbenches.catalystsByBlockId(snapshot).map { (id, stacks) -> Workbench(id, stacks) }
        for (bench in benches) {
            categoryRegistration.addRecipeCategories(
                GunSmithTableCategory(guiHelper, bench.uid) { bench.catalysts.first().displayName },
            )
        }
        categoryRegistration.addRecipeCategories(
            com.tacz.legacy.integration.jei.query.LegacyAttachmentQueryCategory(guiHelper),
            com.tacz.legacy.integration.jei.query.LegacyGunAttachmentQueryCategory(guiHelper),
            com.tacz.legacy.integration.jei.query.LegacyGunAmmoQueryCategory(guiHelper),
            com.tacz.legacy.integration.jei.query.LegacyAmmoQueryCategory(guiHelper),
        )
    }

    override fun register(registry: IModRegistry) {
        val recipes = collectRecipes()
        knownWrappers.clear()
        knownWrappers.putAll(recipes)
        installed = recipes.keys
        for ((uid, entries) in recipes.entries.groupBy { it.key.uid }) {
            registry.addRecipes(entries.map { it.value }, uid)
        }
        val transfer = GunSmithTableTransferHandler(registry.jeiHelpers.recipeTransferHandlerHelper())
        for (bench in benches) {
            for (stack in bench.catalysts) registry.addRecipeCatalyst(stack.copy(), bench.uid)
            registry.recipeTransferRegistry.addRecipeTransferHandler(transfer, bench.uid)
        }
    }

    override fun onRuntimeAvailable(runtime: IJeiRuntime) {
        TACZClientAssetManager.recipeViewerRefresh = {
            val next = collectRecipes()
            val registry = runtime.recipeRegistry
            for (key in installed - next.keys) {
                registry.hideRecipe(knownWrappers.getValue(key), key.uid)
            }
            for (key in next.keys - installed) {
                val old = knownWrappers[key]
                if (old == null) {
                    val wrapper = next.getValue(key)
                    registry.addRecipe(wrapper, key.uid)
                    knownWrappers[key] = wrapper
                } else {
                    registry.unhideRecipe(old, key.uid)
                }
            }
            // JEI 4 retains hidden entries. Reuse them when switching back to a previously seen recipe.
            installed = next.keys
        }
    }

    private fun ItemStack.content(): NBTTagCompound = writeToNBT(NBTTagCompound())

    private fun contents(wrapper: IRecipeWrapper): List<Any?> = when (wrapper) {
        is GunSmithRecipeWrapper -> wrapper.view.let { view ->
            listOf(view.id, view.group, view.result.content(), view.materials.map {
                listOf(it.count, it.missingTag, it.options.map { stack -> stack.content() })
            })
        }
        is LegacyAttachmentQueryWrapper -> wrapper.entry.let {
            listOf(it.attachmentStack.content(), it.allowGunStacks.map { stack -> stack.content() },
                it.extraAllowGunStacks.map { stack -> stack.content() })
        }
        is LegacyGunAttachmentQueryWrapper -> wrapper.entry.let {
            listOf(it.gunStack.content(), it.attachmentType, it.totalAttachmentCount, it.pageNumber, it.pageCount,
                it.attachmentStacks.map { stack -> stack.content() })
        }
        is LegacyGunAmmoQueryWrapper -> listOf(wrapper.entry.gunStack.content(), wrapper.entry.ammoStack.content())
        is LegacyAmmoQueryWrapper -> wrapper.entry.let {
            listOf(it.ammoStack.content(), it.totalGunCount, it.pageNumber, it.pageCount,
                it.gunStacks.map { stack -> stack.content() })
        }
        else -> error("Unknown TaCZ JEI recipe wrapper")
    }

    private fun collectRecipes(): Map<RecipeKey, IRecipeWrapper> {
        val snapshot = TACZGunPackRuntimeRegistry.getSnapshot()
        val views = GunSmithRecipes.all().associateBy { ResourceLocation(it.id) }
        val availableBenches = GunSmithJeiWorkbenches.catalystsByBlockId(snapshot)
        val result = linkedMapOf<String, List<IRecipeWrapper>>()
        for (bench in benches) {
            if (bench.blockId !in availableBenches) continue
            result[bench.uid] = GunSmithJeiWorkbenches.visibleRecipeIds(bench.blockId, snapshot)
                .mapNotNull { id -> views[id]?.let(::GunSmithRecipeWrapper) }
        }
        val data = LegacyJeiQuerySnapshotAdapter.buildAll(snapshot)
        result[LegacyAttachmentQueryCategory.UID] = data.attachmentQueries.map(::LegacyAttachmentQueryWrapper)
        result[LegacyGunAttachmentQueryCategory.UID] = data.gunAttachmentQueries.map(::LegacyGunAttachmentQueryWrapper)
        result[LegacyGunAmmoQueryCategory.UID] = data.gunAmmoQueries.map(::LegacyGunAmmoQueryWrapper)
        result[LegacyAmmoQueryCategory.UID] = data.ammoQueries.map(::LegacyAmmoQueryWrapper)
        return buildMap {
            for ((uid, wrappers) in result) {
                for (wrapper in wrappers) put(RecipeKey(uid, contents(wrapper)), wrapper)
            }
        }
    }
}

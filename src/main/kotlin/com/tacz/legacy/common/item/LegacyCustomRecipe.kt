package com.tacz.legacy.common.item

import net.minecraft.item.crafting.IRecipe
import net.minecraft.util.ResourceLocation

/**
 * 1.12 的 IRecipe 继承 IForgeRegistryEntry（注册表条目）——自定义配方必须自带注册名 plumbing
 * （审计 §22：GameRegistry.register 在该 Forge 版本为 private，公开通道是 ForgeRegistries.RECIPES）。
 */
internal abstract class LegacyCustomRecipe : IRecipe {
    private var registryName: ResourceLocation? = null

    override fun setRegistryName(name: ResourceLocation): IRecipe {
        this.registryName = name
        return this
    }

    override fun getRegistryName(): ResourceLocation? = registryName

    override fun getRegistryType(): Class<IRecipe> = IRecipe::class.java
}
package com.tacz.legacy.mixin.minecraft;

import net.minecraft.entity.EntityLivingBase;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/**
 * 1.12 的 {@code EntityLivingBase.isJumping} 是 protected（1.20 为 public），
 * 趴下判定要对齐上游 canCrawl() 的 jumping 排除项，只能走 accessor（施工图 S1）。
 */
@Mixin(EntityLivingBase.class)
public interface EntityLivingBaseAccessor {
    @Accessor("isJumping")
    boolean tacz$isJumping();
}

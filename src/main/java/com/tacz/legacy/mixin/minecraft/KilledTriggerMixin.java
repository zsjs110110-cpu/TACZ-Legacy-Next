package com.tacz.legacy.mixin.minecraft;

import com.tacz.legacy.common.advancement.LegacyPlayerKilledEntityTrigger;
import net.minecraft.advancements.CriteriaTriggers;
import net.minecraft.advancements.critereon.KilledTrigger;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.util.DamageSource;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(KilledTrigger.class)
public abstract class KilledTriggerMixin {
    @Inject(method = "trigger", at = @At("TAIL"))
    private void tacz$triggerPlayerKilledEntity(EntityPlayerMP player, Entity victim, DamageSource source, CallbackInfo ci) {
        if ((Object) this == CriteriaTriggers.PLAYER_KILLED_ENTITY) {
            LegacyPlayerKilledEntityTrigger.trigger(player, victim, source);
        }
    }
}

package com.tacz.legacy.common.advancement;

import com.google.common.collect.Lists;
import com.google.common.collect.Maps;
import com.google.gson.JsonDeserializationContext;
import com.google.gson.JsonObject;
import net.minecraft.advancements.ICriterionTrigger;
import net.minecraft.advancements.PlayerAdvancements;
import net.minecraft.advancements.critereon.AbstractCriterionInstance;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.util.ResourceLocation;

import javax.annotation.Nonnull;
import java.util.List;
import java.util.Map;

/**
 * S7（§9.3 advancements 基线补齐）：上游 1.2.0 默认包 advancement "tacz:gun_refit"
 * （craft_first_attachment.json：首次完成配件改装）的 1.12.2 自定义 CriteriaTrigger 等价。
 * 触发点：服务器侧改装保存（枪械改装完成）时 {@link #trigger}。
 */
public class GunRefitTrigger implements ICriterionTrigger<GunRefitTrigger.Instance> {
    public static final ResourceLocation ID = new ResourceLocation("tacz", "gun_refit");
    private static final GunRefitTrigger INSTANCE = new GunRefitTrigger();
    private final Map<PlayerAdvancements, List<Listener<Instance>>> listeners = Maps.newHashMap();

    public static void register() {
        net.minecraft.advancements.CriteriaTriggers.register(INSTANCE);
    }

    public static GunRefitTrigger get() {
        return INSTANCE;
    }

    @Nonnull
    @Override
    public ResourceLocation getId() {
        return ID;
    }

    @Override
    public void addListener(@Nonnull PlayerAdvancements advancements, @Nonnull Listener<Instance> listener) {
        List<Listener<Instance>> list = this.listeners.computeIfAbsent(advancements, k -> Lists.newArrayList());
        if (!list.contains(listener)) {
            list.add(listener);
        }
    }

    @Override
    public void removeListener(@Nonnull PlayerAdvancements advancements, @Nonnull Listener<Instance> listener) {
        List<Listener<Instance>> list = this.listeners.get(advancements);
        if (list != null) {
            list.remove(listener);
            if (list.isEmpty()) {
                this.listeners.remove(advancements);
            }
        }
    }

    @Override
    public void removeAllListeners(@Nonnull PlayerAdvancements advancements) {
        this.listeners.remove(advancements);
    }

    @Nonnull
    @Override
    public Instance deserializeInstance(@Nonnull JsonObject json, @Nonnull JsonDeserializationContext context) {
        return new Instance();
    }

    /** 服务器侧完成一次改装（保存改装结果）时调用。 */
    public void trigger(EntityPlayerMP player) {
        List<Listener<Instance>> list = this.listeners.get(player.getAdvancements());
        if (list == null || list.isEmpty()) {
            return;
        }
        for (Listener<Instance> listener : Lists.newArrayList(list)) {
            listener.grantCriterion(player.getAdvancements());
        }
    }

    public static class Instance extends AbstractCriterionInstance {
        public Instance() {
            super(GunRefitTrigger.ID);
        }
    }
}

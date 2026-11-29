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
 * S7（§9.3 advancements 基线补齐）：上游 1.2.0 默认包 advancement 使用的
 * "minecraft:recipe_crafted" trigger 是 1.20 新增，1.12.2 不存在（加载直接失败）。
 * 本类是 1.12.2 等价：工作台配方合成成功时触发，conditions.recipe_id 匹配合成配方 id。
 * JSON 中 trigger 写 "tacz:gun_recipe_crafted"，conditions 保持上游 {"recipe_id": "..."} 结构。
 */
public class GunRecipeCraftedTrigger implements ICriterionTrigger<GunRecipeCraftedTrigger.Instance> {
    public static final ResourceLocation ID = new ResourceLocation("tacz", "gun_recipe_crafted");
    private static final GunRecipeCraftedTrigger INSTANCE = new GunRecipeCraftedTrigger();
    private final Map<PlayerAdvancements, List<Listener<Instance>>> listeners = Maps.newHashMap();

    public static void register() {
        net.minecraft.advancements.CriteriaTriggers.register(INSTANCE);
    }

    public static GunRecipeCraftedTrigger get() {
        return INSTANCE;
    }

    public boolean hasListeners(EntityPlayerMP player) {
        return listeners.containsKey(player.getAdvancements());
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
        String recipeId = json.has("recipe_id") ? json.get("recipe_id").getAsString() : null;
        return new Instance(recipeId);
    }

    /** 服务器侧工作台配方合成成功时调用：匹配 recipe_id 条件则授予。 */
    public void trigger(EntityPlayerMP player, ResourceLocation recipeId) {
        List<Listener<Instance>> list = this.listeners.get(player.getAdvancements());
        if (list == null || list.isEmpty()) {
            return;
        }
        for (Listener<Instance> listener : Lists.newArrayList(list)) {
            if (listener.getCriterionInstance().matches(recipeId)) {
                listener.grantCriterion(player.getAdvancements());
            }
        }
    }

    public static class Instance extends AbstractCriterionInstance {
        @javax.annotation.Nullable
        private final String recipeId;

        public Instance(@javax.annotation.Nullable String recipeId) {
            super(GunRecipeCraftedTrigger.ID);
            this.recipeId = recipeId;
        }

        public boolean matches(ResourceLocation recipeId) {
            return this.recipeId == null || this.recipeId.equals(recipeId.toString());
        }
    }
}

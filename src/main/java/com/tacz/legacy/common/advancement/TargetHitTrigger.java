package com.tacz.legacy.common.advancement;

import com.google.common.collect.Lists;
import com.google.common.collect.Maps;
import com.google.common.collect.Sets;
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
import java.util.Set;

/**
 * S7（§9.3 advancements 基线补齐）：上游 1.2.0 默认包 advancement "tacz:target_hit"
 * （128 米外命中标靶，target_hit.json，conditions.distance.min）的 1.12.2 自定义 CriteriaTrigger 等价。
 * 触发点：服务器侧子弹命中人形标靶（TargetBlock/StatueBlock）时 {@link #trigger}。
 */
public class TargetHitTrigger implements ICriterionTrigger<TargetHitTrigger.Instance> {
    public static final ResourceLocation ID = new ResourceLocation("tacz", "target_hit");
    private static final TargetHitTrigger INSTANCE = new TargetHitTrigger();
    private final Map<PlayerAdvancements, List<Listener<Instance>>> listeners = Maps.newHashMap();

    public static void register() {
        net.minecraft.advancements.CriteriaTriggers.register(INSTANCE);
    }

    public static TargetHitTrigger get() {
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
        // SUP-11：对齐 1.20 MinMaxBounds.Doubles.fromJson——支持数字简写（min=max）与 {min,max} 对象，
        // 全程 double，避免 float 精度截断。
        double min = 0.0D;
        double max = Double.MAX_VALUE;
        if (json.has("distance")) {
            com.google.gson.JsonElement element = json.get("distance");
            if (element.isJsonPrimitive() && element.getAsJsonPrimitive().isNumber()) {
                double exact = element.getAsDouble();
                min = exact;
                max = exact;
            } else if (element.isJsonObject()) {
                JsonObject distance = element.getAsJsonObject();
                if (distance.has("min")) {
                    min = distance.get("min").getAsDouble();
                }
                if (distance.has("max")) {
                    max = distance.get("max").getAsDouble();
                }
            }
        }
        return new Instance(min, max);
    }

    /** 服务器侧命中标靶时调用：遍历该玩家监听器，满足距离条件则授予。 */
    public void trigger(EntityPlayerMP player, double distanceSq) {
        List<Listener<Instance>> list = this.listeners.get(player.getAdvancements());
        if (list == null || list.isEmpty()) {
            return;
        }
        double distance = Math.sqrt(distanceSq);
        for (Listener<Instance> listener : Lists.newArrayList(list)) {
            if (listener.getCriterionInstance().matches(distance)) {
                listener.grantCriterion(player.getAdvancements());
            }
        }
    }

    public static class Instance extends AbstractCriterionInstance {
        private final double minDistance;
        private final double maxDistance;

        public Instance(double minDistance, double maxDistance) {
            super(TargetHitTrigger.ID);
            this.minDistance = minDistance;
            this.maxDistance = maxDistance;
        }

        public boolean matches(double distance) {
            return distance >= this.minDistance && distance <= this.maxDistance;
        }
    }
}

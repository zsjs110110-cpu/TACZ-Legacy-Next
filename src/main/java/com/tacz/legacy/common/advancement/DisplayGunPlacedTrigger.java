package com.tacz.legacy.common.advancement;

import com.google.common.collect.Lists;
import com.google.common.collect.Maps;
import com.google.gson.JsonDeserializationContext;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import net.minecraft.advancements.ICriterionTrigger;
import net.minecraft.advancements.PlayerAdvancements;
import net.minecraft.advancements.critereon.AbstractCriterionInstance;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.item.ItemStack;
import net.minecraft.util.ResourceLocation;

import javax.annotation.Nonnull;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

/**
 * S7（§9.3 advancements 基线补齐）：上游 1.2.0 默认包 advancement 使用的
 * "minecraft:item_used_on_block" trigger 是 1.17 新增，1.12.2 不存在。
 * 本类是 1.12.2 语义等价：用枪对挂板/展示柜放置成功时触发
 * （上游用 item_used_on_block 表达"用枪对方块使用"的成就——挂板挂枪/展示柜放枪）。
 * JSON 中 trigger 写 "tacz:display_gun_placed"，无 conditions。
 */
public class DisplayGunPlacedTrigger implements ICriterionTrigger<DisplayGunPlacedTrigger.Instance> {
    public static final ResourceLocation ID = new ResourceLocation("tacz", "display_gun_placed");
    private static final DisplayGunPlacedTrigger INSTANCE = new DisplayGunPlacedTrigger();
    private final Map<PlayerAdvancements, List<Listener<Instance>>> listeners = Maps.newHashMap();

    public static void register() {
        net.minecraft.advancements.CriteriaTriggers.register(INSTANCE);
    }

    public static DisplayGunPlacedTrigger get() {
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
        Predicate<ResourceLocation> target = blockPredicate(json);
        return new Instance(target, LegacyItemCriterion.deserialize(json.get("item")));
    }

    private static Predicate<ResourceLocation> blockPredicate(JsonObject json) {
        if (!json.has("location")) {
            return id -> true;
        }
        List<List<ResourceLocation>> checks = Lists.newArrayList();
        for (JsonElement element : json.getAsJsonArray("location")) {
            JsonObject check = element.getAsJsonObject();
            if (!check.has("condition") || !"minecraft:location_check".equals(check.get("condition").getAsString())
                    || !check.has("predicate") || check.entrySet().size() != 2) {
                throw new JsonParseException("Unsupported display placement location condition: " + check);
            }
            JsonObject predicate = check.getAsJsonObject("predicate");
            JsonObject block = predicate.getAsJsonObject("block");
            if (block == null || predicate.entrySet().size() != 1 || block.entrySet().size() != 1 || !block.has("blocks")) {
                throw new JsonParseException("Display placement location must specify block IDs: " + predicate);
            }
            List<ResourceLocation> blocks = Lists.newArrayList();
            for (JsonElement id : block.getAsJsonArray("blocks")) {
                blocks.add(new ResourceLocation(id.getAsString()));
            }
            checks.add(blocks);
        }
        return id -> checks.stream().allMatch(blocks -> blocks.contains(id));
    }

    public void trigger(EntityPlayerMP player, ResourceLocation block, ItemStack placed) {
        List<Listener<Instance>> list = this.listeners.get(player.getAdvancements());
        if (list == null || list.isEmpty()) {
            return;
        }
        for (Listener<Instance> listener : Lists.newArrayList(list)) {
            if (listener.getCriterionInstance().test(block, placed)) {
                listener.grantCriterion(player.getAdvancements());
            }
        }
    }

    public static class Instance extends AbstractCriterionInstance {
        private final Predicate<ResourceLocation> block;
        private final Predicate<ItemStack> item;

        private Instance(Predicate<ResourceLocation> block, Predicate<ItemStack> item) {
            super(DisplayGunPlacedTrigger.ID);
            this.block = block;
            this.item = item;
        }

        private boolean test(ResourceLocation id, ItemStack placed) {
            return block.test(id) && item.test(placed);
        }
    }
}

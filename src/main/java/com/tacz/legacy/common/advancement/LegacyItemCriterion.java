package com.tacz.legacy.common.advancement;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.minecraft.advancements.critereon.ItemPredicate;
import net.minecraft.item.ItemStack;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

final class LegacyItemCriterion {
    private LegacyItemCriterion() {}

    static Predicate<ItemStack> deserialize(@Nullable JsonElement element) {
        if (element == null || !element.isJsonObject() || !element.getAsJsonObject().has("items")) {
            ItemPredicate predicate = ItemPredicate.deserialize(element);
            return predicate::test;
        }

        JsonObject object = element.getAsJsonObject();
        List<ItemPredicate> alternatives = new ArrayList<>();
        for (JsonElement item : object.getAsJsonArray("items")) {
            JsonObject predicate = new JsonObject();
            for (Map.Entry<String, JsonElement> field : object.entrySet()) {
                if (!field.getKey().equals("items")) {
                    predicate.add(field.getKey(), field.getValue());
                }
            }
            predicate.add("item", item);
            alternatives.add(ItemPredicate.deserialize(predicate));
        }
        return stack -> alternatives.stream().anyMatch(predicate -> predicate.test(stack));
    }
}

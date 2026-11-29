package com.tacz.legacy.common.advancement;

import com.google.gson.JsonDeserializationContext;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.minecraft.advancements.CriteriaTriggers;
import net.minecraft.advancements.ICriterionTrigger;
import net.minecraft.advancements.PlayerAdvancements;
import net.minecraft.advancements.critereon.AbstractCriterionInstance;
import net.minecraft.advancements.critereon.DamageSourcePredicate;
import net.minecraft.advancements.critereon.EntityPredicate;
import net.minecraft.advancements.critereon.NBTPredicate;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.inventory.EntityEquipmentSlot;
import net.minecraft.item.ItemStack;
import net.minecraft.util.DamageSource;
import net.minecraft.util.ResourceLocation;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;

public final class LegacyPlayerKilledEntityTrigger implements ICriterionTrigger<LegacyPlayerKilledEntityTrigger.Instance> {
    private static final LegacyPlayerKilledEntityTrigger INSTANCE = new LegacyPlayerKilledEntityTrigger();
    private static final ResourceLocation ID = new ResourceLocation("tacz", "player_killed_entity");
    private final Map<PlayerAdvancements, Set<Listener<Instance>>> listeners = new HashMap<>();

    public static void register() {
        CriteriaTriggers.register(INSTANCE);
    }

    public static void trigger(EntityPlayerMP player, Entity victim, DamageSource source) {
        PlayerAdvancements advancements = player.getAdvancements();
        Set<Listener<Instance>> registered = INSTANCE.listeners.get(advancements);
        if (registered == null) {
            return;
        }
        for (Listener<Instance> listener : new ArrayList<>(registered)) {
            if (listener.getCriterionInstance().test(player, victim, source)) {
                listener.grantCriterion(advancements);
            }
        }
    }

    @Override
    public ResourceLocation getId() {
        return ID;
    }

    @Override
    public void addListener(PlayerAdvancements advancements, Listener<Instance> listener) {
        listeners.computeIfAbsent(advancements, key -> new LinkedHashSet<>()).add(listener);
    }

    @Override
    public void removeListener(PlayerAdvancements advancements, Listener<Instance> listener) {
        Set<Listener<Instance>> registered = listeners.get(advancements);
        if (registered != null) {
            registered.remove(listener);
            if (registered.isEmpty()) {
                listeners.remove(advancements);
            }
        }
    }

    @Override
    public void removeAllListeners(PlayerAdvancements advancements) {
        listeners.remove(advancements);
    }

    @Override
    public Instance deserializeInstance(JsonObject json, JsonDeserializationContext context) {
        return new Instance(EntityPredicate.deserialize(json.get("entity")),
                DamageSourcePredicate.deserialize(json.get("killing_blow")), playerPredicate(json.get("player")));
    }

    private static Predicate<EntityPlayerMP> playerPredicate(@Nullable JsonElement player) {
        if (player == null || player.isJsonNull()) {
            return entity -> true;
        }
        JsonObject conditions = player.getAsJsonObject();
        NBTPredicate nbt = NBTPredicate.deserialize(conditions.get("nbt"));
        Map<EntityEquipmentSlot, Predicate<ItemStack>> equipment = new EnumMap<>(EntityEquipmentSlot.class);
        if (conditions.has("equipment")) {
            for (Map.Entry<String, JsonElement> entry : conditions.getAsJsonObject("equipment").entrySet()) {
                equipment.put(EntityEquipmentSlot.fromString(entry.getKey()), LegacyItemCriterion.deserialize(entry.getValue()));
            }
        }
        return entity -> nbt.test(entity) && equipment.entrySet().stream()
                .allMatch(entry -> entry.getValue().test(entity.getItemStackFromSlot(entry.getKey())));
    }

    public static final class Instance extends AbstractCriterionInstance {
        private final EntityPredicate victim;
        private final DamageSourcePredicate damage;
        private final Predicate<EntityPlayerMP> killer;

        private Instance(EntityPredicate victim, DamageSourcePredicate damage, Predicate<EntityPlayerMP> killer) {
            super(ID);
            this.victim = victim;
            this.damage = damage;
            this.killer = killer;
        }

        private boolean test(EntityPlayerMP player, Entity entity, DamageSource source) {
            return damage.test(player, source) && victim.test(player, entity) && killer.test(player);
        }
    }
}

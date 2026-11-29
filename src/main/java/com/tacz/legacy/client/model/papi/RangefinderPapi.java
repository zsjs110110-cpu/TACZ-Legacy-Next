package com.tacz.legacy.client.model.papi;

import com.tacz.legacy.client.resource.pojo.display.gun.RangefinderManager;
import net.minecraft.item.ItemStack;

import java.util.function.Function;

/**
 * `%rangefinder%` placeholder. Port of upstream TACZ RangefinderPapi.
 */
public class RangefinderPapi implements Function<ItemStack, String> {
    public static final String NAME = "rangefinder";

    @Override
    public String apply(ItemStack stack) {
        return RangefinderManager.getText(stack);
    }
}

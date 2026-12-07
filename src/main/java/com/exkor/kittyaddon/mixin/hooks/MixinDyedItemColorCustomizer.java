package com.exkor.kittyaddon.mixin.hooks;

import com.exkor.kittyaddon.features.impl.misc.ItemCustomizer;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.DyedItemColor;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(DyedItemColor.class)
public class MixinDyedItemColorCustomizer {
    @ModifyReturnValue(method = "getOrDefault", at = @At("RETURN"))
    private static int kittyaddon$customDye(int original, ItemStack stack, int defaultColor) {
        return ItemCustomizer.dye(stack, original);
    }
}

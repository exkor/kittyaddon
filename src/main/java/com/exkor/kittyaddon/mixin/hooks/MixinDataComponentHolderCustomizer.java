package com.exkor.kittyaddon.mixin.hooks;

import com.exkor.kittyaddon.features.impl.misc.ItemCustomizer;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import net.minecraft.core.component.DataComponentHolder;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(DataComponentHolder.class)
public interface MixinDataComponentHolderCustomizer {
    // Item Customization's trim, head skin and glint
    @ModifyReturnValue(method = "get", at = @At("RETURN"))
    private <T> T kittyaddon$customComponent(T original, DataComponentType<? extends T> type) {
        return (Object) this instanceof ItemStack stack ? ItemCustomizer.component(stack, type, original) : original;
    }
}

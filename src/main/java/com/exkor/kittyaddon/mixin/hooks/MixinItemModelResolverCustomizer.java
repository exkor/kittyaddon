package com.exkor.kittyaddon.mixin.hooks;

import com.exkor.kittyaddon.features.impl.misc.ItemCustomizer;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.client.renderer.item.ItemModelResolver;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(ItemModelResolver.class)
public class MixinItemModelResolverCustomizer {
    // The item model id the stack is drawn with
    @ModifyExpressionValue(method = {"appendItemLayers", "shouldPlaySwapAnimation"},
        at = @At(value = "INVOKE", target = "Lnet/minecraft/world/item/ItemStack;get(Lnet/minecraft/core/component/DataComponentType;)Ljava/lang/Object;"))
    private Object kittyaddon$customModel(Object original, @Local(argsOnly = true) ItemStack stack) {
        return ItemCustomizer.itemModel(stack, original);
    }
}

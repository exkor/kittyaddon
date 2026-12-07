package com.exkor.kittyaddon.mixin.hooks;

import com.exkor.kittyaddon.features.impl.misc.ItemCustomizer;
import com.exkor.kittyaddon.skyblock.KittyItemUuid;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import net.minecraft.core.component.DataComponentMap;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(ItemStack.class)
public abstract class MixinItemStackCustomizer implements KittyItemUuid {
    @Shadow public abstract DataComponentMap getComponents();

    // The uuid is read from custom data, which only gets copied out again when it's replaced
    @Unique private CustomData kittyaddon$uuidFrom;
    @Unique private String kittyaddon$uuid = "";

    @Override
    public String kittyaddon$uuid() {
        CustomData data = getComponents().get(DataComponents.CUSTOM_DATA);
        if (data != kittyaddon$uuidFrom) {
            kittyaddon$uuidFrom = data;
            kittyaddon$uuid = data == null ? "" : data.copyTag().getStringOr("uuid", "");
        }
        return kittyaddon$uuid;
    }

    // Another player's shared changes, set just before they're drawn
    @Unique private Object kittyaddon$remote;

    @Override
    public Object kittyaddon$remote() {
        return kittyaddon$remote;
    }

    @Override
    public void kittyaddon$setRemote(Object remote) {
        kittyaddon$remote = remote;
    }

    // The renderer draws copies of worn armor, so the mark goes with them
    @ModifyReturnValue(method = "copy", at = @At("RETURN"))
    private ItemStack kittyaddon$keepRemote(ItemStack copy) {
        if (kittyaddon$remote != null && !copy.isEmpty() && copy != (Object) this) ((KittyItemUuid) (Object) copy).kittyaddon$setRemote(kittyaddon$remote);
        return copy;
    }

    @ModifyReturnValue(method = "getHoverName", at = @At("RETURN"))
    private Component kittyaddon$customName(Component original) {
        return ItemCustomizer.name((ItemStack) (Object) this, original);
    }
}

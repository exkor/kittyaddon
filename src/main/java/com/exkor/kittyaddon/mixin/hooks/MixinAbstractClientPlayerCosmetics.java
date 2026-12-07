package com.exkor.kittyaddon.mixin.hooks;

import com.exkor.kittyaddon.features.impl.misc.CosmeticsSync;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.world.entity.player.PlayerSkin;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(AbstractClientPlayer.class)
public class MixinAbstractClientPlayerCosmetics {
    @ModifyReturnValue(method = "getSkin", at = @At("RETURN"))
    private PlayerSkin kittyaddon$cape(PlayerSkin original) {
        return CosmeticsSync.skin((AbstractClientPlayer) (Object) this, original);
    }
}

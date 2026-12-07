package com.exkor.kittyaddon.mixin.hooks;

import com.exkor.kittyaddon.event.EventBus;
import com.exkor.kittyaddon.event.impl.MainThreadPacketReceivedEvent;
import com.exkor.kittyaddon.event.impl.MessageSentEvent;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.brigadier.CommandDispatcher;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.PacketListener;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.*;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ClientPacketListener.class)
public class MixinClientPacketListener {
    @WrapOperation(
        method = "handleBundlePacket",
        at = @At(
            value = "INVOKE",
            target = "Lnet/minecraft/network/protocol/Packet;handle(Lnet/minecraft/network/PacketListener;)V"
        )
    )
    private void wrapPacketHandle(Packet packet, PacketListener listener, Operation<Void> original) {
        if (EventBus.post(new MainThreadPacketReceivedEvent.Pre(packet))) return;
        original.call(packet, listener);
        EventBus.post(new MainThreadPacketReceivedEvent.Post(packet));
    }

    @WrapMethod(method = "sendChat")
    private void onSendChat(String content, Operation<Void> original) {
        var event = new MessageSentEvent(content, false);
        if (EventBus.post(event)) return;
        original.call(event.getMessage());
    }

    @WrapMethod(method = "sendCommand")
    private void onSendCommand(String command, Operation<Void> original) {
        var event = new MessageSentEvent(command, true);
        if (EventBus.post(event)) return;
        original.call(event.getMessage());
    }
}
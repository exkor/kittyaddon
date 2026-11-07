package com.exkor.kittyaddon.mixin;

import com.exkor.kittyaddon.features.Events;
import io.netty.channel.ChannelHandlerContext;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.Packet;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Shows incoming packets to features before vanilla handles them (block changes, particles, sounds). */
@Mixin(Connection.class)
public class ConnectionMixin {
	@Inject(method = "channelRead0(Lio/netty/channel/ChannelHandlerContext;Lnet/minecraft/network/protocol/Packet;)V",
			at = @At(value = "INVOKE", target = "Lnet/minecraft/network/Connection;genericsFtw(Lnet/minecraft/network/protocol/Packet;Lnet/minecraft/network/PacketListener;)V"),
			cancellable = true)
	private void kittyaddon$packet(ChannelHandlerContext context, Packet<?> packet, CallbackInfo ci) {
		try {
			if (Events.packet(packet)) {
				ci.cancel();
			}
		} catch (Throwable t) {
			com.exkor.kittyaddon.KittyAddon.LOGGER.warn("Packet listener failed", t);
		}
	}
}

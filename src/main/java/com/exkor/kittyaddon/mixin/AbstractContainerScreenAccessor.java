package com.exkor.kittyaddon.mixin;

import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Where a container screen's window is, to draw next to it and over its slots. */
@Mixin(AbstractContainerScreen.class)
public interface AbstractContainerScreenAccessor {
	@Accessor("leftPos")
	int kittyaddon$leftPos();

	@Accessor("topPos")
	int kittyaddon$topPos();

	@Accessor("imageWidth")
	int kittyaddon$imageWidth();

	@Accessor("hoveredSlot")
	net.minecraft.world.inventory.Slot kittyaddon$hoveredSlot();
}

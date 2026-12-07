package com.exkor.kittyaddon.skyblock;

/**
 * Added to ItemStack by a mixin: the SkyBlock item uuid, cached until the stack's custom data changes ("" when none),
 * and another player's shared item changes when the stack is on them (kept by copies).
 */
public interface KittyItemUuid {
    String kittyaddon$uuid();
    Object kittyaddon$remote();
    void kittyaddon$setRemote(Object remote);
}

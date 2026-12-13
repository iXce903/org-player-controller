package com.ixce.orgplayercontroller.mixin;

import carpet.helpers.EntityPlayerActionPack.Action;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(value = Action.class, remap = false)
public interface ActionAccessor {
    @Accessor("isContinuous")
    boolean opc$isContinuous();
}

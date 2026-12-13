package com.ixce.orgplayercontroller.mixin;

import carpet.helpers.EntityPlayerActionPack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

import java.util.Map;

@Mixin(value = EntityPlayerActionPack.class, remap = false)
public interface ActionPackAccessor {
    @Accessor("forward")
    float opc$getForward();

    @Accessor("strafing")
    float opc$getStrafing();

    @Accessor("actions")
    Map<EntityPlayerActionPack.ActionType, EntityPlayerActionPack.Action> opc$getActions();
}

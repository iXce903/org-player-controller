package com.ixce.orgplayercontroller.mixin;

import org.carpetorgaddition.periodic.fakeplayer.FakePlayerSerializer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(value = FakePlayerSerializer.class, remap = false)
public interface AutoLoginAccessor {
    @Accessor("autologin")
    boolean opc$isAutoLogin();
}

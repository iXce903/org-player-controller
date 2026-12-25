package com.ixce.orgplayercontroller.mixin;

import boat.carpetorgaddition.periodic.task.schedule.DelayedLoginTask;
import boat.carpetorgaddition.periodic.task.schedule.DelayedLogoutTask;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(value = {DelayedLoginTask.class, DelayedLogoutTask.class}, remap = false)
public interface DelayedScheduleAccessor {
    @Accessor("delayed")
    long opc$getRemainingTicks();
}

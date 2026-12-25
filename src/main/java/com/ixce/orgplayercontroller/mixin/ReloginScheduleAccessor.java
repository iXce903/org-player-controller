package com.ixce.orgplayercontroller.mixin;

import boat.carpetorgaddition.periodic.task.schedule.ReLoginTask;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(value = ReLoginTask.class, remap = false)
public interface ReloginScheduleAccessor {
    @Accessor("remainingTick")
    int opc$getRemainingTicks();
}

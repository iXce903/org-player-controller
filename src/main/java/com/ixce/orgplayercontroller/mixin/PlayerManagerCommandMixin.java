package com.ixce.orgplayercontroller.mixin;

import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.exceptions.SimpleCommandExceptionType;
import net.minecraft.network.chat.Component;
import boat.carpetorgaddition.command.PlayerManagerCommand;
import boat.carpetorgaddition.periodic.fakeplayer.FakePlayerSerializer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(value = PlayerManagerCommand.class, remap = false)
abstract class PlayerManagerCommandMixin {
    @Redirect(method = "addToGroup", at = @At(value = "INVOKE", remap = false,
            target = "Lboat/carpetorgaddition/periodic/fakeplayer/FakePlayerSerializer;addToGroup(Ljava/lang/String;)Z"))
    private boolean opc$addToSingleGroup(FakePlayerSerializer player, String group) throws CommandSyntaxException {
        if (group.isBlank()) {
            throw new SimpleCommandExceptionType(Component.translatable("gui.org-player-controller.group_blank")).create();
        }
        if (player.getGroups().stream().anyMatch(existing -> existing != null && !existing.isBlank() && !existing.equals(group))) {
            throw new SimpleCommandExceptionType(Component.translatable("gui.org-player-controller.group_already_joined")).create();
        }
        return player.addToGroup(group);
    }
}

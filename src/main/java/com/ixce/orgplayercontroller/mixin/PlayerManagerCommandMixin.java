package com.ixce.orgplayercontroller.mixin;

import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.exceptions.SimpleCommandExceptionType;
import net.minecraft.text.Text;
import org.carpetorgaddition.command.PlayerManagerCommand;
import org.carpetorgaddition.periodic.fakeplayer.FakePlayerSerializer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(value = PlayerManagerCommand.class, remap = false)
abstract class PlayerManagerCommandMixin {
    @Redirect(method = "addToGroup", at = @At(value = "INVOKE", remap = false,
            target = "Lorg/carpetorgaddition/periodic/fakeplayer/FakePlayerSerializer;addToGroup(Ljava/lang/String;)V"))
    private void opc$addToSingleGroup(FakePlayerSerializer player, String group) throws CommandSyntaxException {
        if (group.isBlank()) {
            throw new SimpleCommandExceptionType(Text.translatable("gui.org-player-controller.group_blank")).create();
        }
        if (player.getGroups().stream().anyMatch(existing -> existing != null && !existing.isBlank() && !existing.equals(group))) {
            throw new SimpleCommandExceptionType(Text.translatable("gui.org-player-controller.group_already_joined")).create();
        }
        player.addToGroup(group);
    }
}

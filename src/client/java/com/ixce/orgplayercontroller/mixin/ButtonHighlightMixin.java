package com.ixce.orgplayercontroller.mixin;

import com.ixce.orgplayercontroller.client.screen.PlayerListScreen;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.widget.PressableWidget;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(PressableWidget.class)
abstract class ButtonHighlightMixin {
    @Redirect(method = "renderWidget", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/gui/widget/PressableWidget;isSelected()Z"))
    private boolean opc$renderHoverHighlight(PressableWidget button) {
        var client = MinecraftClient.getInstance();
        return !client.getNavigationType().isKeyboard() && PlayerListScreen.usesHoverOnlyButtons(client.currentScreen)
                ? button.isHovered() : button.isSelected();
    }
}

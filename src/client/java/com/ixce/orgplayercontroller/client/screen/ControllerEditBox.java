package com.ixce.orgplayercontroller.client.screen;

import java.util.function.Predicate;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.network.chat.Component;

final class ControllerEditBox extends EditBox {
    private Predicate<String> filter = value -> true;

    ControllerEditBox(Font font, int x, int y, int width, int height, Component label) {
        super(font, x, y, width, height, label);
    }

    void setTextPredicate(Predicate<String> filter) {
        this.filter = filter;
    }

    @Override
    public void setResponder(java.util.function.Consumer<String> responder) {
        super.setResponder(new java.util.function.Consumer<>() {
            private String accepted = getValue();

            @Override
            public void accept(String value) {
                if (!filter.test(value)) {
                    setValue(accepted);
                    return;
                }
                accepted = value;
                responder.accept(value);
            }
        });
    }
}

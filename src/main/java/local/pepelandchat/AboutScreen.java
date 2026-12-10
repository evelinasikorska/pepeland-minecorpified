package local.pepelandchat;

import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.MultiLineTextWidget;
import net.minecraft.client.gui.components.StringWidget;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

final class AboutScreen extends Screen {
    private final Screen parent;

    AboutScreen(Screen parent) {
        super(Component.literal("Pepeland Minecorpified"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        int panelWidth = Math.min(340, width - 24);
        int left = (width - panelWidth) / 2;
        int top = Math.max(8, (height - 150) / 2);
        addRenderableWidget(new StringWidget(left, top, panelWidth, 16, getTitle(), font));
        var memory = addRenderableWidget(new MultiLineTextWidget(left, top + 24,
            Component.translatable("pepeland_chat_customizer.about.memory"), font).setMaxWidth(panelWidth));
        var purpose = addRenderableWidget(new MultiLineTextWidget(left, memory.getY() + memory.getHeight() + 8,
            Component.translatable("pepeland_chat_customizer.about.purpose"), font).setMaxWidth(panelWidth));
        addRenderableWidget(Button.builder(Component.translatable("gui.back"), button -> onClose())
            .bounds((width - 116) / 2, Math.min(height - 25, purpose.getY() + purpose.getHeight() + 16), 116, 20)
            .build());
    }

    @Override
    public void onClose() {
        minecraft.gui.setScreen(parent);
    }
}

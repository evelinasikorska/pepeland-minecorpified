package local.pepelandchat;

import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.StringWidget;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.List;
import java.util.function.Consumer;

final class ChoiceScreen extends Screen {
    record Option(String id, String label) {}

    private final Screen parent;
    private final List<Option> options;
    private final Consumer<String> selection;
    private int page;

    ChoiceScreen(Screen parent, String title, List<Option> options, Consumer<String> selection) {
        super(Component.literal(title));
        this.parent = parent;
        this.options = List.copyOf(options);
        this.selection = selection;
    }

    @Override
    protected void init() {
        int availableWidth = Math.min(350, width - 16);
        int left = (width - availableWidth) / 2;
        int half = availableWidth / 2;
        int rows = Math.clamp((height - 66) / 22, 1, 8);
        int perPage = rows * 2;
        int totalPages = Math.max(1, Math.ceilDiv(options.size(), perPage));
        page = Math.min(page, totalPages - 1);

        addRenderableWidget(new StringWidget(left, 9, availableWidth, 16, getTitle(), font)
            .setMaxWidth(availableWidth));
        for (int i = 0; i < perPage && page * perPage + i < options.size(); i++) {
            Option option = options.get(page * perPage + i);
            addRenderableWidget(Button.builder(Component.literal(option.label()), button -> {
                onClose();
                selection.accept(option.id());
            }).bounds(left + (i % 2) * half, 29 + (i / 2) * 22, half - 2, 20).build());
        }

        int third = availableWidth / 3;
        var previous = addRenderableWidget(Button.builder(Component.literal("‹"), button -> {
            page--;
            rebuildWidgets();
        }).bounds(left, height - 26, third - 2, 20).build());
        previous.active = page > 0;
        addRenderableWidget(Button.builder(Component.literal("Назад · " + (page + 1) + "/" + totalPages),
            button -> onClose()).bounds(left + third, height - 26, third - 2, 20).build());
        var next = addRenderableWidget(Button.builder(Component.literal("›"), button -> {
            page++;
            rebuildWidgets();
        }).bounds(left + third * 2, height - 26, third - 2, 20).build());
        next.active = page + 1 < totalPages;
    }

    @Override
    public void onClose() {
        minecraft.gui.setScreen(parent);
    }
}

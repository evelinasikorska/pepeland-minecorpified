package local.pepelandchat;

import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.StringWidget;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import java.util.regex.Pattern;

final class PaintImportScreen extends Screen {
    private static final Pattern COLORED_RUN = Pattern.compile("(?i)(&(?:#[0-9a-f]{6}|[0-9a-f]))([^&]+)");
    private final Screen parent;
    private final Consumer<List<String>> apply;

    PaintImportScreen(Screen parent, Consumer<List<String>> apply) {
        super(Component.literal("Вставить строку из ItemEdit"));
        this.parent = parent;
        this.apply = apply;
    }

    @Override
    protected void init() {
        int size = Math.min(350, width - 16);
        int left = (width - size) / 2;
        int top = Math.max(8, (height - 108) / 2);
        addRenderableWidget(new StringWidget(left, top, size, 14, getTitle(), font).setMaxWidth(size));
        var entry = addRenderableWidget(new EditBox(font, left, top + 23, size, 20, getTitle()));
        entry.setMaxLength(256);
        entry.setHint(Component.literal("&#55CDFCm&#79C5EDe…"));
        var status = addRenderableWidget(new StringWidget(left, top + 48, size, 13, Component.empty(), font).setMaxWidth(size));
        int half = size / 2;
        addRenderableWidget(Button.builder(Component.literal("Отмена"), button -> onClose())
            .bounds(left, top + 68, half - 2, 20).build());
        addRenderableWidget(Button.builder(Component.literal("Импортировать"), button -> {
            try {
                apply.accept(parseColors(entry.getValue()));
            } catch (IllegalArgumentException error) {
                status.setMessage(Component.literal(error.getMessage()).withColor(0xFF5555));
            }
        }).bounds(left + half, top + 68, size - half, 20).build());
        setInitialFocus(entry);
    }

    @Override
    public void onClose() {
        minecraft.gui.setScreen(parent);
    }

    static List<String> parseColors(String input) {
        String value = input.strip();
        var parsed = COLORED_RUN.matcher(value);
        var colors = new ArrayList<String>();
        int cursor = 0;
        while (parsed.find() && parsed.start() == cursor) {
            String raw = parsed.group(1);
            String color = raw.startsWith("&#") ? raw.substring(1).toUpperCase(Locale.ROOT) : raw.toLowerCase(Locale.ROOT);
            String text = parsed.group(2);
            int count = text.codePointCount(0, text.length());
            if (colors.size() + count > ChatConfig.MAX_PAINT_COLORS) {
                throw new IllegalArgumentException("Вставь раскраску длиной до " + ChatConfig.MAX_PAINT_COLORS + " символов.");
            }
            for (int i = 0; i < count; i++) {
                colors.add(color);
            }
            cursor = parsed.end();
        }
        if (colors.isEmpty() || cursor < value.length()) {
            throw new IllegalArgumentException("Нужна строка вида &#55CDFCm&#79C5EDe.");
        }
        return List.copyOf(colors);
    }
}

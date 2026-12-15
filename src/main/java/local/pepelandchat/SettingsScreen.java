package local.pepelandchat;

import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.StringWidget;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.io.IOException;
import java.util.Arrays;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.Consumer;

import static local.pepelandchat.ChatMessage.*;

final class SettingsScreen extends Screen {
    private enum Page {
        APPEARANCE("Оформление"), WORLDS("Миры"), RANKS("Ранги"),
        PLAYERS("Игроки"), NICK_COLOR("Моя раскраска"), NOTIFICATIONS("Уведомления");
        final String label;
        Page(String label) { this.label = label; }
    }

    private final Screen parent;
    private ChatConfig draft;
    private Page page = Page.APPEARANCE;
    private String selectedRank = "operator";
    private String selectedPlayer;
    private String paintTarget;
    private Runnable commitPage = () -> {};
    private StringWidget status;
    private StringWidget preview;
    private int left;
    private int size;

    SettingsScreen(Screen parent, ChatConfig draft) {
        super(Component.literal("Pepeland Minecorpified"));
        this.parent = parent;
        this.draft = draft;
    }

    @Override
    protected void init() {
        commitPage = () -> {};
        if (selectedPlayer == null) {
            selectedPlayer = ownNick();
        }
        size = Math.min(350, width - 16);
        left = (width - size) / 2;
        int cell = size / 3;
        for (int index = 0; index < Page.values().length; index++) {
            Page target = Page.values()[index];
            var tab = addRenderableWidget(Button.builder(Component.literal(target.label), button -> {
                try {
                    commitPage.run();
                    paintTarget = null;
                    page = target;
                    rebuildWidgets();
                } catch (IllegalArgumentException error) {
                    showError(error);
                }
            }).bounds(left + index % 3 * cell, contentY(8 + index / 3 * 22), cell - 2, rowHeight()).build());
            tab.active = target != page || (target == Page.NICK_COLOR && paintTarget != null);
        }
        status = text(height - 40);
        preview = text(height - 55);
        switch (page) {
            case APPEARANCE -> appearance();
            case WORLDS -> worlds();
            case RANKS -> ranks();
            case PLAYERS -> players();
            case NICK_COLOR -> paintEditor(paintTarget == null ? ownNick() : paintTarget);
            case NOTIFICATIONS -> notifications();
        }
        int third = size / 3;
        footerAction("Сбросить", left, third - 2, () -> {
            draft = new ChatConfig();
            selectedRank = "operator";
            rebuildWidgets();
            status.setMessage(Component.literal("Настройки сброшены в черновике."));
        });
        footerAction("Отмена", left + third, third - 2, this::onClose);
        footerAction("Сохранить", left + 2 * third, third - 2, () -> {
            try {
                commitPage.run();
                ChatClient.save(draft);
                onClose();
            } catch (IllegalArgumentException error) {
                showError(error);
            } catch (IOException | RuntimeException error) {
                status.setMessage(Component.literal("Не удалось сохранить настройки."));
            }
        });
    }

    private void appearance() {
        toggle("Оформление чата", 57, draft.formatChat, value -> draft.formatChat = value);
        toggle("Алиас !", 80, draft.globalAlias, value -> draft.globalAlias = value);
        toggle("Буквы рангов", 103, draft.rankLetters, value -> draft.rankLetters = value);
        action("Цвет ника: " + nickModeLabel(), left, 126, size, () -> {
            draft.nickMode = cycle(draft.nickMode, ChatConfig.NickMode.values());
            rebuildWidgets();
        });
        action("О моде", left, 148, size, () -> minecraft.gui.setScreen(new AboutScreen(this)));
        preview.setMessage(example("PWGoood", "build1"));
        status.setMessage(Component.literal("Оформление Global и Local на PepeLand."));
    }

    private void worlds() {
        action("Миры: " + draft.worldMode, left, 54, size, () -> {
            draft.worldMode = cycle(draft.worldMode, ChatConfig.WorldMode.values());
            rebuildWidgets();
        });
        int half = size / 2;
        EditBox id = field("ID мира", left, 76, half - 2, 40);
        EditBox tag = field("Тег", left + half, 76, half, 30);
        EditBox name = field("Полное название", left, 98, half - 2, 80);
        EditBox color = field("#RRGGBB или &0–&f", left + half, 98, half, 8);
        Runnable load = () -> {
            var world = draft.worlds.get(id.getValue().strip());
            if (world != null) {
                tag.setValue(world.tag());
                name.setValue(world.name());
                color.setValue(world.color());
                preview.setMessage(example("PWGoood", id.getValue().strip()));
            }
        };
        var keys = List.copyOf(draft.worlds.keySet());
        action("Следующий мир", left, 120, half - 2, () -> {
            if (!keys.isEmpty()) {
                id.setValue(keys.get((keys.indexOf(id.getValue()) + 1) % keys.size()));
                load.run();
            }
        });
        action("Применить мир", left + half, 120, half, () -> apply(() -> {
            String key = id.getValue().strip();
            ChatConfig.requireId(key);
            var existing = draft.worlds.get(key);
            var world = new ChatConfig.World(name.getValue().strip(), tag.getValue().strip(), color.getValue().strip(),
                existing == null ? null : existing.glyph());
            world.validate();
            draft.worlds.put(key, world);
            load.run();
        }));
        id.setResponder(value -> load.run());
        if (!keys.isEmpty()) {
            id.setValue(keys.getFirst());
        }
        toggle("Дополнять мир из TAB", 142, draft.inferWorldFromTab, value -> draft.inferWorldFromTab = value);
    }

    private void ranks() {
        action("Палитра: " + draft.palette, left, 54, size, () -> {
            draft.palette = cycle(draft.palette, ChatConfig.Palette.values());
            rebuildWidgets();
        });
        int half = size / 2;
        action(selectedRank.isEmpty() ? "Новый ранг" : rankLabel(selectedRank), left, 76, half - 2, () -> {
            var choices = rankChoices();
            choices.addFirst(new ChoiceScreen.Option("default", "Обычный игрок"));
            choose("Список рангов", choices, id -> selectedRank = id);
        });
        action("Создать ранг", left + half, 76, half, () -> {
            selectedRank = "";
            rebuildWidgets();
        });
        var current = draft.ranks.get(selectedRank);
        boolean canRename = !selectedRank.equals("default");
        EditBox name = field("Название ранга", left, 98, size, 80);
        name.setValue(current == null ? (canRename ? "" : "Обычный игрок") : current.label());
        name.setEditable(canRename);
        int third = size / 3;
        int right = size - 2 * third;
        labelledColumn("Буква", left, 120, third - 2);
        labelledColumn("Цвет буквы", left + third, 120, third - 2);
        labelledColumn("Цвет ника", left + 2 * third, 120, right);
        EditBox symbol = field("Буква ранга", left, 134, third - 2, 2);
        symbol.setValue(current == null ? "" : current.symbol());
        symbol.setEditable(canRename);
        EditBox prefix = field("Цвет буквы", left + third, 134, third - 2, 8);
        String prefixColor = draft.prefixColor(selectedRank);
        prefix.setValue(prefixColor == null ? "" : prefixColor);
        prefix.setEditable(canRename);
        prefix.setTooltip(Tooltip.create(Component.literal("Цвет буквы во всех палитрах. Пустое поле восстанавливает цвет по умолчанию.")));
        EditBox color = field("Цвет ника", left + 2 * third, 134, right, 8);
        color.setTooltip(Tooltip.create(Component.literal("Цвет ника для выбранной палитры.")));
        color.setValue(draft.rankColors.getOrDefault(draft.palette, Map.of()).getOrDefault(selectedRank, ""));
        boolean[] staff = {draft.isStaffRank(selectedRank)};
        var staffButton = addRenderableWidget(Button.builder(Component.literal("Ранг персонала" + state(staff[0])), button -> {
            staff[0] = !staff[0];
            button.setMessage(Component.literal("Ранг персонала" + state(staff[0])));
        }).bounds(left, contentY(156), half - 2, rowHeight()).build());
        staffButton.active = canRename;
        action("Применить ранг", left + half, 156, half, () -> apply(() -> {
            String hex = color.getValue().strip();
            String letterHex = prefix.getValue().strip();
            if (!hex.isEmpty()) {
                ChatConfig.rgb(hex);
            }
            if (canRename && !letterHex.isEmpty()) {
                ChatConfig.rgb(letterHex);
            }
            if (canRename) {
                var rank = new ChatConfig.Rank(name.getValue().strip(), symbol.getValue().strip(), staff[0]);
                rank.validate();
                if (selectedRank.isEmpty()) {
                    int number = 1;
                    while (draft.ranks.containsKey("custom-" + number)) {
                        number++;
                    }
                    selectedRank = "custom-" + number;
                }
                draft.ranks.put(selectedRank, rank);
                if (letterHex.isEmpty()) {
                    draft.rankPrefixColors.remove(selectedRank);
                } else {
                    draft.rankPrefixColors.put(selectedRank, letterHex);
                }
            }
            var palette = draft.rankColors.computeIfAbsent(draft.palette, unused -> new java.util.LinkedHashMap<>());
            if (hex.isEmpty()) {
                palette.remove(selectedRank);
            } else {
                palette.put(selectedRank, hex);
            }
            rebuildWidgets();
        }));
    }

    private void labelledColumn(String label, int x, int y, int width) {
        addRenderableWidget(new StringWidget(x, contentY(y), width, 12, Component.literal(label), font).setMaxWidth(width));
    }

    private void players() {
        int half = size / 2;
        EditBox player = field("Исходный ник", left, 54, half - 2, 16);
        player.setValue(selectedPlayer);
        action("Список игроков", left + half, 54, half, () -> {
            var names = new TreeMap<String, String>(String.CASE_INSENSITIVE_ORDER);
            draft.playerRanks.keySet().forEach(nick -> names.put(nick, nick));
            draft.playerPaints.keySet().forEach(nick -> names.put(nick, nick));
            var connection = minecraft.getConnection();
            if (connection != null && ChatClient.onPepeland()) {
                connection.getOnlinePlayers().forEach(info -> {
                    String nick = info.getProfile().name();
                    names.put(nick, nick);
                });
            }
            names.put(ownNick(), ownNick());
            choose("Игроки", names.values().stream().map(nick -> new ChoiceScreen.Option(nick, nick)).toList(),
                nick -> selectedPlayer = nick);
        });
        var rank = addRenderableWidget(Button.builder(Component.empty(), button -> apply(() -> {
            String nick = validatedNick(player.getValue());
            var choices = rankChoices();
            choices.addFirst(new ChoiceScreen.Option("", "Без локального ранга"));
            choose("Ранг для " + nick, choices, id -> {
                selectedPlayer = nick;
                String key = ChatConfig.playerKey(nick);
                if (id.isEmpty()) {
                    draft.playerRanks.remove(key);
                } else {
                    draft.playerRanks.put(key, id);
                }
            });
        })).bounds(left, contentY(76), size, rowHeight()).build());
        Consumer<String> update = nick -> {
            selectedPlayer = nick;
            String id = draft.playerRanks.get(ChatConfig.playerKey(nick.strip()));
            rank.setMessage(Component.literal(id == null ? "Назначить ранг" : "Ранг: " + rankLabel(id)));
            preview.setMessage(nick.isBlank() ? Component.empty() : example(nick.strip(), "build1"));
        };
        player.setResponder(update);
        update.accept(selectedPlayer);
        action("Раскраска выбранного игрока", left, 98, size, () -> apply(() -> {
            paintTarget = validatedNick(player.getValue());
            page = Page.NICK_COLOR;
            rebuildWidgets();
        }));
        action("Выбрать свой ник", left, 120, size, () -> player.setValue(ownNick()));
    }

    private void paintEditor(String nick) {
        String key = ChatConfig.playerKey(nick);
        var saved = draft.playerPaints.get(key);
        var title = text(contentY(53));
        int half = size / 2;
        int quarter = size / 4;

        class Editor {
            final ArrayList<String> stops = new ArrayList<>(saved == null ? List.of() : saved.colors());
            final Button[] swatches = new Button[ChatConfig.MAX_PAINT_COLORS];
            final EditBox color = field("Цвет (HEX или &0–&f)", left, 116, half - 2, 8);
            final Button add;
            final Button remove;
            final Button earlier;
            final Button later;
            final Button modeButton;
            ChatConfig.ColorMode mode = saved == null ? ChatConfig.ColorMode.GRADIENT : saved.mode();
            int selected = stops.isEmpty() ? -1 : 0;

            Editor() {
                int cell = size / 8;
                for (int i = 0; i < swatches.length; i++) {
                    int index = i;
                    swatches[i] = action("", left + i % 8 * cell, 72 + i / 8 * 22, cell - 2, () -> select(index));
                }
                color.setTooltip(Tooltip.create(Component.literal("Например, #FFAA00, &#FFAA00 или &6.")));
                add = action("+ Цвет", left + half, 116, quarter - 2, () -> {
                    stops.add("");
                    select(stops.size() - 1);
                    setInitialFocus(color);
                });
                remove = action("Удалить", left + half + quarter, 116, size - half - quarter, () -> {
                    stops.remove(selected);
                    select(Math.min(selected, stops.size() - 1));
                });
                modeButton = action(modeLabel(mode), left, 138, half - 2, () -> {
                    mode = cycle(mode, ChatConfig.ColorMode.values());
                    refresh();
                });
                earlier = action("← Раньше", left + half, 138, quarter - 2, () -> move(-1));
                later = action("Позже →", left + half + quarter, 138, size - half - quarter, () -> move(1));
                action("Радуга", left, 160, quarter - 2,
                    () -> preset(ChatConfig.ColorMode.GRADIENT, List.of("&c", "&6", "&e", "&a", "&b", "&9", "&d")));
                action("Монохром", left + quarter, 160, quarter - 2,
                    () -> preset(ChatConfig.ColorMode.GRADIENT, List.of("&7", "&f")));
                action("Чередование", left + 2 * quarter, 160, quarter - 2,
                    () -> preset(ChatConfig.ColorMode.ALTERNATING, List.of("&b", "&d")));
                action("Очистить", left + 3 * quarter, 160, size - 3 * quarter, () -> preset(mode, List.of()));
                action("Вставить строку из ItemEdit", left, 182, size, () -> {
                    var parent = SettingsScreen.this;
                    minecraft.gui.setScreen(new PaintImportScreen(parent, colors -> {
                        setPaint(draft, key, paintFromStops(ChatConfig.ColorMode.GRADIENT, colors));
                        minecraft.gui.setScreen(parent);
                        rebuildWidgets();
                    }));
                });
                color.setResponder(value -> {
                    if (selected >= 0) {
                        stops.set(selected, value);
                        refresh();
                    }
                });
                select(selected);
            }

            void select(int index) {
                selected = index;
                color.setValue(index < 0 ? "" : stops.get(index));
                refresh();
            }

            void move(int offset) {
                int target = selected + offset;
                java.util.Collections.swap(stops, selected, target);
                select(target);
            }

            void preset(ChatConfig.ColorMode newMode, List<String> values) {
                mode = newMode;
                stops.clear();
                stops.addAll(values);
                select(stops.isEmpty() ? -1 : 0);
            }

            void commit() {
                setPaint(draft, key, paintFromStops(mode, stops));
            }

            void refresh() {
                title.setMessage(Component.literal(nick + " · цветов " + stops.size() + "/" + swatches.length));
                color.visible = selected >= 0;
                add.active = stops.size() < swatches.length;
                remove.active = selected >= 0;
                earlier.active = selected > 0;
                later.active = selected >= 0 && selected < stops.size() - 1;
                modeButton.setMessage(Component.literal(modeLabel(mode)));
                for (int i = 0; i < swatches.length; i++) {
                    var button = swatches[i];
                    button.visible = i < stops.size();
                    if (button.visible) {
                        String number = Integer.toString(i + 1);
                        var swatch = Component.literal("■ ");
                        String value = stops.get(i);
                        try {
                            swatch.withColor(ChatConfig.rgb(value.strip()));
                        } catch (IllegalArgumentException error) {
                            swatch.withColor(0xFF5555);
                        }
                        button.setMessage(Component.empty().append(swatch).append(i == selected ? "[" + number + "]" : number));
                        button.setTooltip(Tooltip.create(Component.literal(value.isBlank() ? "Введите цвет" : value)));
                    }
                }
                try {
                    commit();
                    var sample = draft.copy();
                    sample.formatChat = true;
                    preview.setMessage(example(nick, "build1", sample));
                    status.setMessage(Component.empty());
                } catch (IllegalArgumentException error) {
                    showError(error);
                }
            }
        }

        var editor = new Editor();
        commitPage = editor::commit;
    }

    static ChatConfig.Paint paintFromStops(ChatConfig.ColorMode mode, List<String> stops) {
        if (stops.isEmpty()) {
            return null;
        }
        var colors = stops.stream().map(String::strip).toList();
        for (int i = 0; i < colors.size(); i++) {
            try {
                ChatConfig.rgb(colors.get(i));
            } catch (IllegalArgumentException error) {
                throw new IllegalArgumentException("Проверь цвет " + (i + 1) + ". Пример: #55CDFC, &#55CDFC или &b.");
            }
        }
        var paint = new ChatConfig.Paint(mode, colors);
        paint.validate();
        return paint;
    }

    private static void setPaint(ChatConfig config, String key, ChatConfig.Paint paint) {
        if (paint == null) {
            config.playerPaints.remove(key);
        } else {
            config.playerPaints.put(key, paint);
        }
    }

    private String ownNick() {
        return minecraft.getUser().getName();
    }

    private static String validatedNick(String input) {
        String nick = input.strip();
        ChatConfig.requirePlayer(ChatConfig.playerKey(nick));
        return nick;
    }

    private String rankLabel(String id) {
        var rank = draft.ranks.get(id);
        return rank == null ? "Обычный игрок" : rank.symbol() + " " + rank.label();
    }

    private ArrayList<ChoiceScreen.Option> rankChoices() {
        var choices = new ArrayList<ChoiceScreen.Option>();
        draft.ranks.keySet().stream().sorted(Comparator.comparing(id -> draft.ranks.get(id).label(), String.CASE_INSENSITIVE_ORDER))
            .forEach(id -> choices.add(new ChoiceScreen.Option(id, rankLabel(id))));
        return choices;
    }

    private void choose(String title, List<ChoiceScreen.Option> choices, Consumer<String> select) {
        minecraft.gui.setScreen(new ChoiceScreen(this, title, choices, id -> {
            select.accept(id);
            rebuildWidgets();
        }));
    }

    private void notifications() {
        toggle("Входы", 57, draft.showJoin, value -> draft.showJoin = value);
        toggle("Выходы", 80, draft.showQuit, value -> draft.showQuit = value);
        int half = size / 2;
        toggle("Друзья", left, 103, half - 2, draft.showFriends, value -> draft.showFriends = value);
        toggle("Сообщения о смерти", left + half, 103, half, draft.showDeaths, value -> draft.showDeaths = value);
        text(contentY(126)).setMessage(Component.literal("Всегда показывать вход этих игроков"));
        var exceptions = field("Ники через запятую", left, 141, size, 250);
        exceptions.setValue(String.join(", ", draft.presenceExceptions));
        exceptions.setTooltip(Tooltip.create(Component.literal("Например, PWGoood. Их входы видны даже при выключенных уведомлениях о входе.")));
        commitPage = () -> {
            var names = Arrays.stream(exceptions.getValue().split(",")).map(String::strip)
                .filter(value -> !value.isEmpty()).map(ChatConfig::playerKey).distinct().toList();
            try {
                names.forEach(ChatConfig::requirePlayer);
            } catch (IllegalArgumentException error) {
                throw new IllegalArgumentException("Проверьте список ников.");
            }
            draft.presenceExceptions = names;
        };
    }

    private Component example(String username, String world) {
        return example(username, world, draft);
    }

    private Component example(String username, String world, ChatConfig config) {
        var identity = new Identity(username, null);
        var source = Component.literal(username + ": Привет!");
        var name = new Name(identity, Component.literal(username), PaintStatus.NONE, true);
        return new ChatFormatter().format(new ChatMessage(source, Channel.GLOBAL, Kind.PLAYER, world, null,
            identity, null, name, List.of(), List.of(), List.of(new BodyPart(Component.literal("Привет!"), true))), config);
    }

    private void apply(Runnable edit) {
        try {
            edit.run();
            status.setMessage(Component.literal("Применено в черновике."));
        } catch (IllegalArgumentException error) {
            showError(error);
        }
    }

    private void showError(IllegalArgumentException error) {
        status.setMessage(Component.literal(error.getMessage()).withColor(0xFF5555));
    }

    private String nickModeLabel() {
        return switch (draft.nickMode) {
            case RANK -> "цвет ранга для персонала";
            case SERVER -> "серверная раскраска";
            case TEAL -> "&3 с сохранением покупных покрасок";
        };
    }

    private static String modeLabel(ChatConfig.ColorMode mode) {
        return mode == ChatConfig.ColorMode.GRADIENT ? "Градиент" : "Чередование";
    }

    private static <T extends Enum<T>> T cycle(T current, T[] values) {
        return values[(current.ordinal() + 1) % values.length];
    }

    private void toggle(String label, int y, boolean initial, Consumer<Boolean> change) {
        toggle(label, left, y, size, initial, change);
    }

    private void toggle(String label, int x, int y, int width, boolean initial, Consumer<Boolean> change) {
        addRenderableWidget(Button.builder(Component.literal(label + state(initial)), button -> {
            try {
                commitPage.run();
                change.accept(!initial);
                rebuildWidgets();
            } catch (IllegalArgumentException error) {
                showError(error);
            }
        }).bounds(x, contentY(y), width, rowHeight()).build());
    }

    private static String state(boolean value) {
        return value ? " · вкл." : " · выкл.";
    }

    private Button action(String text, int x, int y, int width, Runnable action) {
        return addRenderableWidget(Button.builder(Component.literal(text), button -> action.run())
            .bounds(x, contentY(y), width, rowHeight()).build());
    }

    private void footerAction(String text, int x, int width, Runnable action) {
        addRenderableWidget(Button.builder(Component.literal(text), button -> action.run())
            .bounds(x, height - 24, width, 20).build());
    }

    private StringWidget text(int y) {
        return addRenderableWidget(new StringWidget(left, y, size, 12, Component.empty(), font).setMaxWidth(size));
    }

    private EditBox field(String hint, int x, int y, int width, int length) {
        var box = new EditBox(font, x, contentY(y), width, rowHeight(), Component.literal(hint));
        box.setMaxLength(length);
        box.setHint(Component.literal(hint));
        return addRenderableWidget(box);
    }

    private int contentY(int y) {
        return Math.round(y * contentScale());
    }

    private int rowHeight() {
        return Math.round(20 * contentScale());
    }

    private float contentScale() {
        float contentHeight = switch (page) {
            case NICK_COLOR -> 204.0f;
            case RANKS -> 178.0f;
            case APPEARANCE -> 170.0f;
            default -> 162.0f;
        };
        return Math.clamp((height - 58) / contentHeight, 0.6f, 1.0f);
    }

    @Override
    public void onClose() {
        minecraft.gui.setScreen(parent);
    }
}

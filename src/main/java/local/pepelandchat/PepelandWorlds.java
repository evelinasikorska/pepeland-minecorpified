package local.pepelandchat;

import net.minecraft.network.chat.Component;

import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

final class PepelandWorlds {
    private static final Map<String, String> IDS = Map.ofEntries(
        Map.entry("постройки #1", "build1"), Map.entry("мир построек 1", "build1"),
        Map.entry("постройки #2", "build2"), Map.entry("мир построек 2", "build2"),
        Map.entry("фермы", "farms"), Map.entry("мир ферм", "farms"),
        Map.entry("торговля", "trade"), Map.entry("торговая зона", "trade"), Map.entry("мир торговли", "trade"),
        Map.entry("ресурсы #1", "resources1"), Map.entry("мир ресурсов 1", "resources1"),
        Map.entry("ресурсы #2", "resources2"), Map.entry("мир ресурсов 2", "resources2"),
        Map.entry("лобби", "lobby")
    );
    private static final Pattern TAB_WORLD = Pattern.compile(
        "(?iu)^(?:(?:текущий\\h+)?мир\\h*:\\h*|вы находитесь в мире\\h*:\\h*)(.+)$");

    private PepelandWorlds() {}

    static String id(String label) {
        return label == null ? null : IDS.get(label.strip().toLowerCase(Locale.ROOT));
    }

    static String fromTab(Component header, Component footer) {
        String found = null;
        for (Component component : new Component[]{header, footer}) {
            if (component == null) {
                continue;
            }
            for (String line : component.getString().lines().toList()) {
                String value = line.strip();
                if (value.startsWith("[") && value.endsWith("]")) {
                    value = value.substring(1, value.length() - 1);
                }
                var match = TAB_WORLD.matcher(value);
                boolean labelled = match.matches();
                String id = id(labelled ? match.group(1) : value);
                if (!labelled && id == null) {
                    continue;
                }
                if (id == null || found != null && !found.equals(id)) {
                    return null;
                }
                found = id;
            }
        }
        return found;
    }
}

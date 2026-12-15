package local.pepelandchat;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.fabricmc.loader.api.FabricLoader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

final class ChatConfig {
    private static final Logger LOGGER = LoggerFactory.getLogger("PepeLand Chat Customizer");
    private static final Gson JSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
    private static final String FILE = "pepeland-chat-customizer.json";
    private static final World LOBBY = new World("Лобби", "Лобби", "#3B82F6", "\uE007");
    static final int MAX_PAINT_COLORS = 16;
    private static final Set<String> DEFAULT_STAFF_RANKS = Set.of("helper", "builder", "tester", "judge", "operator");
    private static final Map<String, String> DEFAULT_PREFIX_COLORS = Map.of(
        "admin", "&c", "moder", "&9", "creative", "&b", "vip", "&a", "helper", "&e",
        "builder", "&7", "tester", "&5", "judge", "&4", "operator", "&6"
    );

    enum WorldMode { ICON, TAG }
    enum Palette { CLASSIC, CLASSIC_ALTERNATE, CREATIVE }
    enum NickMode { RANK, SERVER, TEAL }
    enum ColorMode { GRADIENT, ALTERNATING }

    record Rank(String label, String symbol, Boolean staff) {
        Rank(String label, String symbol) {
            this(label, symbol, null);
        }

        void validate() {
            requireText(label);
            if (symbol == null || symbol.isBlank() || symbol.codePointCount(0, symbol.length()) != 1) {
                throw new IllegalArgumentException("A rank requires one symbol");
            }
        }
    }

    boolean isStaffRank(String id) {
        Rank rank = id == null ? null : ranks.get(id);
        return rank != null && (rank.staff() != null ? rank.staff() : DEFAULT_STAFF_RANKS.contains(id));
    }

    record World(String name, String tag, String color, String glyph) {
        void validate() {
            requireText(name);
            requireText(tag);
            rgb(color);
            if (glyph != null && !glyph.matches("[\uE001-\uE007]")) {
                throw new IllegalArgumentException("Unknown world glyph");
            }
        }
    }

    record Paint(ColorMode mode, List<String> colors) {
        void validate() {
            Objects.requireNonNull(mode);
            if (colors.isEmpty() || colors.size() > MAX_PAINT_COLORS) {
                throw new IllegalArgumentException("Можно задать от 1 до " + MAX_PAINT_COLORS + " цветов.");
            }
            colors.forEach(ChatConfig::rgb);
        }
    }

    int schemaVersion = 1;
    boolean formatChat = true;
    boolean globalAlias = true;
    boolean rankLetters = true;
    boolean showJoin = false;
    boolean showQuit = false;
    boolean showFriends = true;
    boolean showDeaths = true;
    boolean inferWorldFromTab = true;
    WorldMode worldMode = WorldMode.ICON;
    Palette palette = Palette.CLASSIC;
    NickMode nickMode = NickMode.RANK;
    List<String> presenceExceptions = List.of("pwgoood");
    Map<String, Rank> ranks = new LinkedHashMap<>(Map.of(
        "admin", new Rank("Admin", "Ⓐ"), "moder", new Rank("Moder", "Ⓜ"),
        "creative", new Rank("Creative", "Ⓒ"), "vip", new Rank("VIP", "Ⓥ"),
        "helper", new Rank("Helper", "Ⓗ"), "builder", new Rank("Builder", "Ⓑ"),
        "tester", new Rank("Tester", "Ⓣ"), "judge", new Rank("Judge", "Ⓙ"),
        "operator", new Rank("Operator", "Ⓞ")
    ));
    Map<String, String> playerRanks = new LinkedHashMap<>(Map.of(
        "pwgoood", "operator", "pooshka", "judge", "gwinsen", "judge",
        "rilaveon", "judge", "dremoavnd", "judge"
    ));
    Map<String, String> rankPrefixColors = new LinkedHashMap<>();
    Map<Palette, Map<String, String>> rankColors = new LinkedHashMap<>(Map.of(
        Palette.CLASSIC, new LinkedHashMap<>(Map.of("operator", "&6", "moder", "&e", "judge", "&4", "default", "&3")),
        Palette.CLASSIC_ALTERNATE, new LinkedHashMap<>(Map.of("operator", "&6", "moder", "&9", "judge", "&4", "default", "&3")),
        Palette.CREATIVE, new LinkedHashMap<>(Map.of("operator", "&2", "moder", "&9", "judge", "&4", "default", "&3"))
    ));
    Map<String, Paint> playerPaints = new LinkedHashMap<>();
    Map<String, World> worlds = new LinkedHashMap<>();

    ChatConfig() {
        worlds.put("build1", new World("Мир построек 1 (средневековый)", "МП1", "&e", "\uE001"));
        worlds.put("build2", new World("Мир построек 2", "МП2", "&b", "\uE002"));
        worlds.put("farms", new World("Мир ферм", "Фермы", "&a", "\uE003"));
        worlds.put("trade", new World("Торговая зона", "ТЗ", "&6", "\uE004"));
        worlds.put("resources1", new World("Мир ресурсов 1", "МР1", "&7", "\uE005"));
        worlds.put("resources2", new World("Мир ресурсов 2", "МР2", "&9", "\uE006"));
        worlds.put("lobby", LOBBY);
    }

    static Path path() {
        return FabricLoader.getInstance().getConfigDir().resolve(FILE);
    }

    static ChatConfig load(Path path) {
        if (Files.notExists(path)) {
            return new ChatConfig();
        }
        try (var reader = Files.newBufferedReader(path)) {
            ChatConfig config = JSON.fromJson(reader, ChatConfig.class);
            config.worlds.putIfAbsent("lobby", LOBBY);
            // Correct the old defaults without overwriting an explicit rank or a custom exception list.
            if ("operator".equals(config.playerRanks.get("pwgood")) && !config.playerRanks.containsKey("pwgoood")) {
                config.playerRanks.remove("pwgood");
                config.playerRanks.put("pwgoood", "operator");
            }
            if (config.presenceExceptions.equals(List.of("pwgood"))) {
                config.presenceExceptions = List.of("pwgoood");
            }
            config.validate();
            return config;
        } catch (IOException | RuntimeException error) {
            LOGGER.warn("Could not read {}. Using defaults for this session.", path, error);
            return new ChatConfig();
        }
    }

    ChatConfig copy() {
        return JSON.fromJson(JSON.toJson(this), ChatConfig.class);
    }

    void save(Path path) throws IOException {
        validate();
        Files.createDirectories(path.getParent());
        Path pending = Files.createTempFile(path.getParent(), FILE, ".tmp");
        try {
            Files.writeString(pending, JSON.toJson(this) + System.lineSeparator());
            try {
                Files.move(pending, path, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException error) {
                Files.move(pending, path, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(pending);
        }
    }

    void validate() {
        if (schemaVersion != 1) {
            throw new IllegalArgumentException("Unsupported config schema version");
        }
        Objects.requireNonNull(worldMode);
        Objects.requireNonNull(palette);
        Objects.requireNonNull(nickMode);
        presenceExceptions.forEach(ChatConfig::requirePlayer);
        ranks.forEach((id, rank) -> { requireId(id); rank.validate(); });
        for (var assignment : playerRanks.entrySet()) {
            requirePlayer(assignment.getKey());
            if (!ranks.containsKey(assignment.getValue())) {
                throw new IllegalArgumentException("Unknown rank: " + assignment.getValue());
            }
        }
        rankPrefixColors.forEach((id, color) -> {
            requireId(id);
            rgb(color);
        });
        rankColors.forEach((key, colors) -> {
            Objects.requireNonNull(key);
            colors.forEach((id, color) -> {
                requireId(id);
                rgb(color);
            });
        });
        playerPaints.forEach((name, paint) -> { requirePlayer(name); paint.validate(); });
        worlds.forEach((id, world) -> { requireId(id); world.validate(); });
    }

    String prefixColor(String rankId) {
        return rankPrefixColors.getOrDefault(rankId, DEFAULT_PREFIX_COLORS.get(rankId));
    }

    static String playerKey(String value) {
        return value.toLowerCase(Locale.ROOT);
    }

    static void requirePlayer(String value) {
        if (!value.matches("[a-z0-9_]{1,16}")) {
            throw new IllegalArgumentException("Expected a Minecraft nickname");
        }
    }

    static void requireId(String value) {
        if (!value.matches("[a-z0-9_-]{1,40}")) {
            throw new IllegalArgumentException("Expected a lowercase ID");
        }
    }

    private static void requireText(String value) {
        if (value.isBlank() || value.length() > 80 || value.codePoints().anyMatch(Character::isISOControl)) {
            throw new IllegalArgumentException("Expected a short text label");
        }
    }

    static int rgb(String value) {
        if (value.matches("&?#[0-9a-fA-F]{6}")) {
            return Integer.parseInt(value.substring(value.indexOf('#') + 1), 16);
        }
        if (value.matches("&[0-9a-fA-F]")) {
            return MC_COLORS[Character.digit(value.charAt(1), 16)];
        }
        throw new IllegalArgumentException("Expected #RRGGBB, &#RRGGBB or Minecraft color &0–&f");
    }

    private static final int[] MC_COLORS = {
        0x000000, 0x0000AA, 0x00AA00, 0x00AAAA, 0xAA0000, 0xAA00AA, 0xFFAA00, 0xAAAAAA,
        0x555555, 0x5555FF, 0x55FF55, 0x55FFFF, 0xFF5555, 0xFF55FF, 0xFFFF55, 0xFFFFFF
    };
}

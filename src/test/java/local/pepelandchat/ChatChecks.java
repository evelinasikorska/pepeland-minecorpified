package local.pepelandchat;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.authlib.GameProfile;
import com.mojang.serialization.JsonOps;
import net.minecraft.SharedConstants;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentSerialization;
import net.minecraft.network.chat.FontDescription;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.contents.objects.PlayerSprite;
import net.minecraft.resources.Identifier;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.item.component.ResolvableProfile;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.imageio.ImageIO;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static local.pepelandchat.ChatMessage.*;
import static org.junit.jupiter.api.Assertions.assertThrows;

final class ChatChecks {
    @BeforeAll
    static void initializeMinecraft() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test
    void inputRoutes() {
        route("Привет", true, InputRouter.Action.PASS, "Привет");
        route("!Привет", true, InputRouter.Action.COMMAND, "g Привет");
        route("! Привет", true, InputRouter.Action.COMMAND, "g Привет");
        route("!!Привет", true, InputRouter.Action.CHAT, "!Привет");
        route("!!", true, InputRouter.Action.CHAT, "!");
        route("!", true, InputRouter.Action.EMPTY, "");
        route("!   ", true, InputRouter.Action.EMPTY, "");
        route("/g", true, InputRouter.Action.PASS, "/g");
        route("/g Привет", true, InputRouter.Action.PASS, "/g Привет");
        route("!Привет", false, InputRouter.Action.PASS, "!Привет");
    }

    @Test
    void serverScope() {
        for (String address : List.of("play.pepeland.net", "alt.pepeland.net", "alt2.pepeland.net", "ALT2.PEPELAND.NET:25565",
            "rescue.pepeland.net", "RESCUE.PEPELAND.NET:25566", "alt3.pepeland.net", "eu-1.play.pepeland.net.")) {
            check(ChatClient.isPepelandAddress(address), "PepeLand address: " + address);
        }
        for (String address : List.of("", "pepeland.net", ".pepeland.net", "play.pepeland.net.example.org",
            "fakepepeland.net", "play.fakepepeland.net", "play..pepeland.net", "bad host.pepeland.net",
            "example.org", "127.0.0.1", "play.pepeland.net:bad", "rescue.pepeland.net:65536")) {
            check(!ChatClient.isPepelandAddress(address), "Out-of-scope address: " + address);
        }
        check(!ChatClient.isPepelandAddress(null), "No server address");
    }

    @Test
    void crossWorldCompletionsUseTheMentionRange() {
        String text = "!скажи @floX тут";
        var token = MentionText.tokenAt(text, text.indexOf('X'));
        check(token.prefix().equals("flo"), "Mention prefix at the cursor");
        var suggestions = ChatClient.mentionResults(token, List.of("FloLocal", "flouri_"),
            List.of("Flouri_", "FloRemote", "WrongPrefix", "@FloBad"));
        check(suggestions.getList().stream().map(com.mojang.brigadier.suggestion.Suggestion::getText).toList()
            .equals(List.of("FloLocal", "FloRemote", "flouri_")), "Merge server and local names without duplicates");
        check(suggestions.getList().get(1).apply(text).equals("!скажи @FloRemote тут"), "Preserve the rest of the draft");
        check(MentionText.tokenAt("/msg @flo", 9) == null && MentionText.tokenAt("a@flo", 5) == null,
            "Keep commands and emails on the normal completion path");
    }

    @Test
    void mentionUsesTheTargetPlayersColors() {
        var config = new ChatConfig();
        config.playerPaints.put("fixture", new ChatConfig.Paint(ChatConfig.ColorMode.GRADIENT, List.of("#135790", "#FDECEF")));
        var fixture = new Name(new Identity("Fixture", null), Component.literal("Fixture"), PaintStatus.NONE, true);
        var paid = new Name(new Identity("Alice", null), Component.literal("Al").withColor(0x112233)
            .append(Component.literal("ice").withColor(0xABCDEF)), PaintStatus.SERVER, true);
        java.util.function.Function<String, int[]> palette = name -> {
            if (name.equalsIgnoreCase("Fixture")) {
                return ChatFormatter.mentionColors(fixture, config);
            }
            return name.equalsIgnoreCase("Alice") ? ChatFormatter.mentionColors(paid, config) : null;
        };
        String text = "Привет @fixture, Alice! NotFixture Alice.org hi@Alice";
        int[] colors = MentionText.colors(text, palette);
        check(colors[text.indexOf('@')] == 0x135790 && colors[text.indexOf("fixture") + 6] == 0xFDECEF,
            "Explicit mention keeps the local gradient");
        check(colors[text.indexOf("Alice")] == 0x112233 && colors[text.indexOf("Alice") + 3] == 0xABCDEF,
            "Bare mention keeps the server gradient");
        check(colors[text.indexOf("Alice.org")] < 0 && colors[text.lastIndexOf("Alice")] < 0,
            "Leave domains and email alone");
        var reply = new ClickEvent.SuggestCommand("/msg Alice ");
        var alreadyStyled = Component.literal("@Alice").withStyle(style -> style.withColor(0x55FF55).withClickEvent(reply));
        var message = new ChatMessage(Component.literal("raw"), Channel.GLOBAL, Kind.PLAYER, null, null,
            fixture.identity(), null, fixture, List.of(), List.of(),
            List.of(new BodyPart(Component.literal("Привет @fixture "), true), new BodyPart(alreadyStyled, false)));
        var rendered = new ChatFormatter().formatPublicChat(new PepelandParser.Parsed(message, null, null, null), config, palette);
        check(rgb(rendered, "@f") == 0x135790 && rgb(rendered, "Привет ") == 0xFFAA00, "Tint mention in displayed chat");
        check(rgb(rendered, "@Al") == 0x112233 && style(rendered, "@Al").getClickEvent().equals(reply),
            "Keep the original action on a server-highlighted mention");

        var tooltip = new HoverEvent.ShowText(Component.literal("Click to message!"));
        var nativeStyle = Style.EMPTY.withColor(0xFFAA00).withClickEvent(reply).withHoverEvent(tooltip);
        var link = new ClickEvent.OpenUrl(java.net.URI.create("https://example.org/Alice"));
        var split = new ChatMessage(Component.literal("raw"), Channel.LOCAL, Kind.PLAYER, null, null,
            fixture.identity(), null, fixture, List.of(), List.of(), List.of(
                new BodyPart(Component.literal("@").withColor(0xFFFFFF), false),
                new BodyPart(Component.literal("Al").setStyle(nativeStyle), false),
                new BodyPart(Component.literal("ice").setStyle(nativeStyle.withBold(true)), false),
                new BodyPart(Component.literal(" ").withColor(0xFFFFFF), true),
                new BodyPart(Component.literal("Fixture").setStyle(nativeStyle), false),
                new BodyPart(Component.literal(" ").withColor(0xFFFFFF), true),
                new BodyPart(Component.literal("Alice").setStyle(Style.EMPTY.withColor(0xFFAA00).withClickEvent(link)), false)));
        var splitRendered = new ChatFormatter().formatPublicChat(new PepelandParser.Parsed(split, null, null, null), config, palette);
        check(rgb(splitRendered, "@") == 0x112233 && rgb(splitRendered, "Al") == 0x112233 && rgb(splitRendered, "ice") == 0xABCDEF,
            "Apply one palette to separate marker and nickname components");
        check(style(splitRendered, "ice").isBold() && style(splitRendered, "Al").getHoverEvent().equals(tooltip)
            && style(splitRendered, "Al").getClickEvent().equals(reply), "Keep each run's interaction and style");
        check(splitRendered.getSiblings().getLast().getString().equals("@Alice Fixture Alice"), "Preserve tagged message text");
        check(rgb(splitRendered.getSiblings().getLast(), "F") == 0x135790
            && style(splitRendered.getSiblings().getLast(), "F").getHoverEvent().equals(tooltip),
            "A clickable bare nickname uses the local gradient");
        check(rgb(splitRendered, "Alice") == 0xFFAA00 && style(splitRendered, "Alice").getClickEvent().equals(link),
            "Keep URL links and their colors");
    }

    @Test
    void operatorInTab(@TempDir Path folder) throws Exception {
        var path = folder.resolve("config.json");
        Files.writeString(path, """
            {"playerRanks":{"pwgood":"operator","rilaveon":"judge","gwinsen":"judge"},
             "presenceExceptions":["pwgood"]}
            """);
        var row = Component.literal("∞ ♜ ").append(Component.literal("PWG").withColor(0xFFAA00))
            .append(Component.literal("oood").withColor(0xFFFFFF));
        for (var config : List.of(new ChatConfig(), ChatConfig.load(path))) {
            for (var profile : List.of("PWGoood", "|slot_11")) {
                var formatted = TabNames.format(row, profile, config);
                check(formatted.getString().equals("∞ ♜ ⓄPWGoood") && rgb(formatted, "Ⓞ") == 0xFFAA00,
                    "Operator prefix after both badges");
            }
            for (var judge : List.of("rilaveon", "Gwinsen")) {
                check(TabNames.format(Component.literal(judge), judge, config).getString().equals("Ⓙ" + judge),
                    "Keep judge prefixes");
            }
            check(!config.playerRanks.containsKey("pwgood"), "Do not rank a different account");
            check(config.presenceExceptions.contains("pwgoood"), "Use the same account for the default join exception");
            config.rankLetters = false;
            check(TabNames.format(row, "PWGoood", config).getString().equals(row.getString()), "Respect hidden ranks");
        }

        Files.writeString(path, """
            {"playerRanks":{"pwgood":"operator","pwgoood":"vip"},"presenceExceptions":["fixture"]}
            """);
        var custom = ChatConfig.load(path);
        check("vip".equals(custom.playerRanks.get("pwgoood")) && custom.presenceExceptions.equals(List.of("fixture")),
            "Keep explicit settings");
    }

    @Test
    void tabUsesLocalPrefixAndPaintWithoutReplacingServerBadge() {
        var config = new ChatConfig();
        config.playerRanks.put("fixture", "vip");
        config.playerPaints.put("fixture", new ChatConfig.Paint(ChatConfig.ColorMode.GRADIENT, List.of("&c", "&b")));
        var badge = Component.literal("♦").withColor(0xFFAA00);
        var click = new ClickEvent.SuggestCommand("/msg Fixture ");
        var name = Component.literal("Fix").withStyle(style -> style.withColor(0x123456).withClickEvent(click))
            .append(Component.literal("ture").withColor(0xABCDEF));
        var tabRow = Component.empty().append(badge).append(" ").append(name);
        for (String profile : List.of("Fixture", "|slot_11")) {
            Component formatted = TabNames.format(tabRow, profile, config);
            check(formatted.getString().equals("♦ ⓋFixture"), "Add the rank to the proper TAB name");
            check(rgb(formatted, "♦") == 0xFFAA00 && rgb(formatted, "Ⓥ") == 0x55FF55
                && rgb(formatted, "F") == 0xFF5555 && rgb(formatted, "e") == 0x55FFFF, "Preserve badge and apply the nickname gradient");
            check(style(formatted, "F").getClickEvent().equals(click), "Retain the existing nickname action");
        }
        var ambiguous = Component.literal("Fixture and Someone");
        check(TabNames.format(ambiguous, "|slot_11", config) == ambiguous, "Keep synthetic rows of unknown purpose");
    }

    @Test
    void restoredChatKeepsPepeLandScopeWithoutPlayer() {
        check(!ChatClient.formattingScope(() -> false), "Inactive without a connection");
        ChatClient.withChatRestoreScope("rescue.pepeland.net:25565", () -> {
            check(ChatClient.formattingScope(() -> false), "Reconfiguration formats history before the player exists");
            ChatClient.withChatRestoreScope("example.org", () ->
                check(!ChatClient.formattingScope(() -> true), "An unrelated restore cannot inherit the old player connection"));
            check(ChatClient.formattingScope(() -> false), "Restore scope remains active until the outer restore finishes");
        });
        assertThrows(IllegalStateException.class, () -> ChatClient.withChatRestoreScope("alt2.pepeland.net", () -> {
            throw new IllegalStateException("fixture");
        }));
        check(!ChatClient.formattingScope(() -> false), "Scope is cleared after a failed restore");
    }

    @Test
    void customPaintEditor() {
        var mode = ChatConfig.ColorMode.GRADIENT;
        check(SettingsScreen.paintFromStops(mode, List.of()) == null, "Empty editor resets the override");
        check(SettingsScreen.paintFromStops(mode, List.of("&a")).colors().equals(List.of("&a")), "Single color");
        check(SettingsScreen.paintFromStops(mode, List.of("#102030", "#C0D0E0")).colors()
            .equals(List.of("#102030", "#C0D0E0")), "Two-color gradient");
        check(SettingsScreen.paintFromStops(mode, List.of("&c", " &6 ", "&e", "#C0D0E0")).colors()
            .equals(List.of("&c", "&6", "&e", "#C0D0E0")), "Multiple ordered stops");
        var allColors = java.util.stream.IntStream.range(0, 16).mapToObj(index -> "&" + Integer.toHexString(index)).toList();
        check(SettingsScreen.paintFromStops(mode, allColors).colors().equals(allColors), "Sixteen color stops");
        assertThrows(IllegalArgumentException.class, () -> SettingsScreen.paintFromStops(mode, List.of("", "&c")));
        assertThrows(IllegalArgumentException.class, () -> SettingsScreen.paintFromStops(mode, java.util.Collections.nCopies(17, "&c")));
    }

    @Test
    void itemEditImportRetainsEveryHexColor() {
        var text = "&#55CDFCm&#79C5EDe&#9DBDDEl&#C1B4CFa&#E5ACC0n&#F9BBC8h&#FCE2E7o&#FDECEFl&#E5ACC0y&#55CDFCy";
        var colors = PaintImportScreen.parseColors(text);
        check(colors.equals(List.of("#55CDFC", "#79C5ED", "#9DBDDE", "#C1B4CF", "#E5ACC0", "#F9BBC8",
            "#FCE2E7", "#FDECEF", "#E5ACC0", "#55CDFC")), "Retain the example's exact color sequence");
        check(ChatConfig.rgb("&#55CDFC") == ChatConfig.rgb("#55CDFC"), "Both direct HEX spellings work");
        check(PaintImportScreen.parseColors("&bme&#55cdfcl").equals(List.of("&b", "&b", "#55CDFC")),
            "Keep legacy colors and repeated colored runs");
        assertThrows(IllegalArgumentException.class, () -> PaintImportScreen.parseColors("n&#55CDFCi"));
        assertThrows(IllegalArgumentException.class, () -> PaintImportScreen.parseColors("&#55CDFC01234567890123456"));
        var samples = colors.stream().mapToInt(ChatConfig::rgb).toArray();
        for (int i = 0; i < samples.length; i++) {
            check(ChatFormatter.colorAt(samples, ChatConfig.ColorMode.GRADIENT, i, samples.length) == samples[i],
                "Same-length nick uses the imported RGB exactly");
        }
    }

    @Test
    void privateChatInBothDirections() {
        var parser = new PepelandParser();
        var formatter = new ChatFormatter();
        var config = new ChatConfig();
        var click = new ClickEvent.SuggestCommand("/tell FixturePeer ");
        var hover = new HoverEvent.ShowText(Component.literal("Original private hint"));
        var peer = Component.literal("FixturePeer").withStyle(style -> style.withColor(0x22DDEE)
            .withClickEvent(click).withHoverEvent(hover).withInsertion("/tell FixturePeer "));
        var badgeFont = new FontDescription.Resource(Identifier.fromNamespaceAndPath("figura", "badges"));
        var figura = Component.literal("ᚸ").withStyle(style -> style.withFont(badgeFont));
        var ordinary = Component.literal("fixture private").withColor(0xFFFFFF);
        var linked = Component.literal(" link").withStyle(style -> style.withColor(0xAAAAAA).withClickEvent(click));
        for (boolean outgoing : List.of(false, true)) {
            var raw = Component.empty().append("✉✉✉ ").append(outgoing ? "[Вы → " : "[")
                .append(peer).append(" ").append(figura).append(outgoing ? "]: " : " → Вы]: ")
                .append(ordinary).append(linked);
            var parsed = parser.parse(raw, "FixtureSelf", "build1");
            check(parsed != null && parsed.message().channel() == Channel.PRIVATE, "Private envelope parsed");
            check(parsed.message().sender().username().equals(outgoing ? "FixtureSelf" : "FixturePeer")
                && parsed.message().recipient().username().equals(outgoing ? "FixturePeer" : "FixtureSelf"),
                "Private sender and recipient");
            var result = formatter.formatPublicChat(parsed, config);
            String prefix = outgoing ? "[ЛС] Я → " : "[ЛС] ";
            check(result.getString().equals(prefix + "FixturePeer ᚸ ➠ fixture private link"), "MineCorp private template");
            check(rgb(result, prefix) == 0xFF55FF && rgb(result, "➠") == 0xFF55FF
                && rgb(result, "fixture private") == 0xFF55FF, "Private body color");
            check(rgb(result, "FixturePeer") == 0x22DDEE && style(result, "FixturePeer").getClickEvent().equals(click)
                && ((HoverEvent.ShowText) style(result, "FixturePeer").getHoverEvent()).value().getString().contains("Original private hint"),
                "Private name style and interaction");
            check(style(result, " link").getClickEvent().equals(click) && rgb(result, " link") == 0xAAAAAA,
                "Private link retained");
        }
        check(parser.parse(Component.literal("✉✉✉ [FixturePeer → Someone]: hi"), "FixtureSelf", null) == null,
            "Unknown private direction is left alone");
    }

    @Test
    void outgoingPrivateChatAcceptsHeadImmediatelyAfterServerArrow() {
        var sprite = new PlayerSprite(ResolvableProfile.createResolved(new GameProfile(
            UUID.fromString("00000000-0000-0000-0000-000000000100"), "FixturePeer")), true);
        var originalHead = Component.object(sprite);
        var literalHead = Component.literal("\uFFFC").withStyle(style -> style.withFont(sprite.fontDescription()));
        var click = new ClickEvent.SuggestCommand("/msg FixturePeer ");
        var parser = new PepelandParser();
        for (Component head : List.of(originalHead, literalHead)) {
            var source = Component.empty().append("✉✉✉ [Вы →").append(head).append(" ")
                .append(Component.literal("FixturePeer").withStyle(style ->
                    style.withColor(0x22D3EE).withBold(true).withClickEvent(click)))
                .append("]: fixture");
            var parsed = parser.parse(source, "FixtureSelf", null);
            check(parsed != null && parsed.message().kind() == Kind.PRIVATE_OUT, "Recognize the outgoing format seen in Prism");
            check(parsed.message().recipient().username().equals("FixturePeer"), "Identify the recipient");
            check(parsed.nameHead().getContents().equals(head.getContents())
                && parsed.nameHead().getStyle().equals(head.getStyle()), "Retain the head and its style");
            var result = new ChatFormatter().formatPublicChat(parsed, new ChatConfig());
            check(result.getString().startsWith("[ЛС] Я → ") && result.getString().endsWith("FixturePeer ➠ fixture"),
                "Format the outgoing private line");
            check(style(result, "F").getClickEvent().equals(click) && rgb(result, "fixture") == 0xFF55FF,
                "Keep recipient click and recolor body");
        }
        check(parser.parse(Component.literal("✉✉✉ [Вы →\uFFFC FixturePeer]: fixture"), "FixtureSelf", null) == null,
            "A placeholder without a player sprite is not a head");
    }

    @Test
    void privateOrdinaryTextWithCopyAndReplyStylesIsPink() {
        var uniform = new FontDescription.Resource(Identifier.fromNamespaceAndPath("minecraft", "uniform"));
        var copy = new ClickEvent.CopyToClipboard("123");
        var reply = new ClickEvent.SuggestCommand("/msg FixturePeer ");
        var hover = new HoverEvent.ShowText(Component.literal("Copy or reply"));
        var link = new ClickEvent.OpenUrl(java.net.URI.create("https://example.org/"));
        var linkHover = new HoverEvent.ShowText(Component.literal("URL tooltip"));
        for (boolean outgoing : List.of(false, true)) {
            var raw = Component.empty().append(outgoing ? "✉✉✉ [Вы → FixturePeer]: " : "✉✉✉ [FixturePeer → Вы]: ")
                .append(Component.literal("123\uF804").withStyle(style -> style.withColor(0xFFFFFF).withFont(uniform)
                    .withClickEvent(copy).withHoverEvent(hover).withInsertion("123")))
                .append(Component.literal(" reply").withStyle(style -> style.withColor(0xFFFFFF)
                    .withClickEvent(reply).withInsertion("/msg FixturePeer ")))
                .append(Component.literal(" link").withStyle(style -> style.withColor(0xFFFFFF)
                    .withClickEvent(link).withHoverEvent(linkHover)));
            var parsed = new PepelandParser().parse(raw, "FixtureSelf", null);
            var result = new ChatFormatter().formatPublicChat(parsed, new ChatConfig());
            check(rgb(result, "123") == 0xFF55FF && rgb(result, " reply") == 0xFF55FF, "Apply pink to ordinary PM text");
            check(style(result, "123").getClickEvent().equals(copy) && style(result, "123").getHoverEvent().equals(hover)
                && style(result, "123").getFont().equals(uniform), "Retain ordinary PM actions and font");
            check(rgb(result, "\uF804") == 0xFFFFFF && rgb(result, " link") == 0xFFFFFF
                && style(result, " link").getClickEvent().equals(link), "Keep the glyph and external link unchanged");
        }
    }

    @Test
    void privateMessageUsesNormalNameRulesForNativeDecoration() {
        var parser = new PepelandParser();
        var formatter = new ChatFormatter();
        var config = new ChatConfig();
        var click = new ClickEvent.SuggestCommand("/tell FixturePeer ");
        var originalHover = new HoverEvent.ShowText(Component.literal("Reply tooltip"));
        var nativeName = Component.literal("FixturePeer").withStyle(style ->
            style.withColor(0x22D3EE).withBold(true).withClickEvent(click).withHoverEvent(originalHover));
        for (boolean outgoing : List.of(false, true)) {
            var source = Component.empty().append(outgoing ? "✉✉✉ [Вы → " : "✉✉✉ [")
                .append(nativeName).append(outgoing ? "]: fixture" : " → Вы]: fixture");
            var parsed = parser.parse(source, "FixtureSelf", null);
            check(parsed.message().name().paintStatus() == PaintStatus.PRIVATE_DECORATION, "Recognize exact native nickname styling");
            var normal = formatter.formatPublicChat(parsed, config);
            check(rgb(normal, "F") == 0x00AAAA && !style(normal, "F").isBold(), "Normal private nickname");
            check(style(normal, "F").getClickEvent().equals(click), "Retain reply click");
            var tooltip = (HoverEvent.ShowText) style(normal, "F").getHoverEvent();
            check(tooltip.value().getString().contains("Reply tooltip") && style(tooltip.value(), "FixturePeer").isBold(),
                "Retain server tooltip and original nickname style in details");
            config.playerRanks.put("fixturepeer", "judge");
            check(rgb(formatter.formatPublicChat(parsed, config), "F") == 0xAA0000, "Use staff color in PM");
            config.playerPaints.put("fixturepeer", new ChatConfig.Paint(ChatConfig.ColorMode.GRADIENT, List.of("&e", "&b")));
            var local = formatter.formatPublicChat(parsed, config);
            check(rgb(local, "F") == 0xFFFF55 && !style(local, "F").isBold(), "Use explicit gradient in PM");
            config.playerPaints.clear();
            config.playerRanks.clear();
        }
        check(nativeName.getStyle().isBold() && rgb(nativeName, "FixturePeer") == 0x22D3EE, "Source still intact");
        var ordinary = formatter.format(line("FixturePeer", nativeName, PaintStatus.SERVER, true), config);
        check(rgb(ordinary, "FixturePeer") == 0x22D3EE && style(ordinary, "FixturePeer").isBold(), "Preserve genuine public styling");
    }

    @Test
    void tabWorldFillsOnlyAbsentLabels() throws Exception {
        var parser = new PepelandParser();
        var header = Component.literal("PepeLand\nТекущий мир: Постройки #2");
        String world = PepelandWorlds.fromTab(header, Component.literal("Статистика"));
        check("build2".equals(world), "Parse an explicit TAB world");
        check(PepelandWorlds.fromTab(header, Component.literal("Мир: Фермы")) == null, "Conflicting TAB worlds");
        check(PepelandWorlds.fromTab(header, Component.literal("Мир: Мир артов")) == null, "Unknown TAB world");
        check("lobby".equals(PepelandWorlds.fromTab(null, Component.literal("Мир: Лобби"))), "Lobby in TAB");
        check(PepelandWorlds.fromTab(Component.literal("Список: Постройки #2"), null) == null, "No inference from mentions");
        check("trade".equals(PepelandWorlds.fromTab(null, Component.literal("PepeLand\nТорговая зона"))),
            "Accept an unambiguous dedicated world line");
        check(parser.parse(captured("local"), "FixtureSelf", world).message().worldId().equals("build2"),
            "Local with no label gets the saved world");
        var global = Component.empty().append("[Мир: Фермы] ").append(captured("global"));
        check(parser.parse(global, "FixtureSelf", world).message().worldId().equals("farms"), "Explicit chat world wins");
        var lobby = Component.empty().append("[Мир: Лобби] ").append(captured("global"));
        var lobbyMessage = parser.parse(lobby, "FixtureSelf", world).message();
        check("lobby".equals(lobbyMessage.worldId()) && lobbyMessage.originalWorld().getString().equals("[Мир: Лобби]"),
            "Explicit lobby overrides the saved world");
        var art = Component.empty().append("[Мир: Мир артов] ").append(captured("global"));
        var artMessage = parser.parse(art, "FixtureSelf", world).message();
        check(artMessage.worldId() == null && artMessage.originalWorld().getString().equals("[Мир: Мир артов]"),
            "Unknown chat label stays untouched");
    }

    @Test
    void presenceVisibilityAndExceptions() {
        var config = new ChatConfig();
        var join = PresenceNotice.parse(Component.literal("[+] \uFFFCOrdinaryPlayer"));
        var leave = PresenceNotice.parse(Component.literal("[-]\uFFFC OrdinaryPlayer △"));
        var friend = PresenceNotice.parse(Component.literal("[Друзья] Friend зашёл на PepeLand."));
        var operator = PresenceNotice.parse(Component.literal("[+] PWGoood"));
        check(join.kind() == Kind.JOIN && leave.kind() == Kind.QUIT, "Recognize ordinary notices with heads and suffixes");
        check(!join.visible(config) && !leave.visible(config), "Hide ordinary join and quit by default");
        check(friend.visible(config) && operator.visible(config), "Keep friends and exception");
        check(!PresenceNotice.parse(Component.literal("[-] PWGoood")).visible(config), "The exception is for joins only");
        config.showJoin = true;
        config.showFriends = false;
        check(join.visible(config) && !leave.visible(config) && !friend.visible(config), "Independent filters");
        check(PresenceNotice.parse(Component.literal("Fixture: [+] OrdinaryPlayer")) == null, "Player text is not hidden");
        check(PresenceNotice.parse(Component.literal("[+] OrdinaryPlayer opened a chest")) == null, "Leave unsupported system text visible");
    }

    @Test
    void adjacentPresenceBadgesAreBlockedBeforeHud() {
        var config = new ChatConfig();
        var raw = Component.empty().append("[-] ").append(Component.literal("FixturePlayer").withColor(0xFFAA00))
            .append(" ").append(Component.literal("△").withColor(0xAA5500))
            .append(Component.literal("🛡").withColor(0x55AAFF));
        var displayed = Component.literal("[-] \uFFFCFixturePlayer △🛡");
        check(!ChatClient.visibleServerMessage(raw, config), "Block the raw notice before it can animate");
        check(!ChatClient.visibleServerMessage(displayed, config), "Recognize the observed glyph sequence");
        check(!ChatClient.visibleServerMessage(Component.literal("[+] OrdinaryPlayer △ 🛡"), config),
            "Keep supporting spaced badges");
        check(ChatClient.visibleServerMessage(Component.literal("[+] PWGoood △🛡"), config), "Exception still works with badges");
        check(ChatClient.visibleServerMessage(Component.literal("[Друзья] Friend зашёл на PepeLand."), config), "Friends remain visible");
        check(ChatClient.visibleServerMessage(Component.literal("FixturePlayer: [-] FixturePlayer △🛡"), config), "Ordinary chat remains visible");
        check(ChatClient.visibleServerMessage(Component.literal("[+] FixturePlayer a"), config), "Do not hide text suffixes");
        config.showQuit = true;
        check(ChatClient.visibleServerMessage(raw, config), "The show-quit switch still works");
    }

    @Test
    void capturedPublicChat() throws Exception {
        var parser = new PepelandParser();
        var formatter = new ChatFormatter();
        var config = new ChatConfig();
        for (Channel channel : List.of(Channel.GLOBAL, Channel.LOCAL)) {
            String kind = channel.name().toLowerCase(java.util.Locale.ROOT);
            Component source = captured(kind);
            var parsed = parser.parse(source);
            check(parsed != null && parsed.message().channel() == channel, "Captured " + channel);
            check(parsed.message().sender().username().equals("FixturePlayer"), "Identity from insertion");
            Component formatted = formatter.formatPublicChat(parsed, config);
            String body = "Fixture " + kind;
            check(formatted.getString().equals("FixturePlayer ♦ ➠ " + body), "Parsed layout for " + channel);
            check(rgb(formatted, "F") == 0x00AAAA && rgb(formatted, "♦") == 0xFFAB1A
                && rgb(formatted, body) == channel.color, "Captured style colors");
            check(style(formatted, "F").getInsertion().equals("/tell FixturePlayer "), "Private-message shortcut");
            check(style(formatted, "F").getClickEvent() instanceof ClickEvent.OpenUrl, "Server cosmetics link");
            check(style(formatted, "F").getHoverEvent() instanceof HoverEvent.ShowText hover
                && hover.value().getString().contains("Стандартная покраска"), "Server name hover");
            check(parsed.message().body().getLast().component().getStyle().getHoverEvent() instanceof HoverEvent.ShowText,
                "Hidden server metadata retained");
            check(source.getString().endsWith(": " + body), "Original unchanged");
        }
        check(parser.parse(Component.literal("[G] FixturePlayer: plain")) == null, "Unverified lookalike unchanged");
        check(parser.parse(Component.literal("[?] ").append(captured("global"))) == null, "Unknown prefix unchanged");
    }

    @Test
    void pplMiniTimestampAndShortWorldPreserveFormatting() throws Exception {
        var parser = new PepelandParser();
        var config = new ChatConfig();
        var timestamp = Component.literal("[23:59:07] ").withColor(0xAAAAAA);
        var raw = Component.empty().append(timestamp).append(Component.literal("[МП2]").withColor(0x3B82F6))
            .append(captured("global")).append(Component.literal(" ×3").withColor(0xAAAAAA));
        var parsed = parser.parse(raw, "FixtureSelf", "build1", true);
        check(parsed != null && parsed.message().channel() == Channel.GLOBAL
            && "build2".equals(parsed.message().worldId()), "An explicit short world overrides the inferred world");
        check(parser.parse(raw, "FixtureSelf", "build1") == null, "PPL Mini shape is accepted only with the mod loaded");
        var result = new ChatFormatter().formatPublicChat(parsed, config);
        check(result.getString().startsWith("[23:59:07] ") && rgb(result, "[23:59:07] ") == 0xAAAAAA,
            "Timestamp style retained");
        check(result.getString().endsWith("FixturePlayer ♦ ➠ Fixture global ×3") && rgb(result, " ×3") == 0xAAAAAA,
            "Counter, badge and formatting retained");
        check(style(result, "F").getClickEvent() instanceof ClickEvent.OpenUrl, "Original name click retained");
    }

    @Test
    void pplMiniTimestampKeepsPrivateDirection() {
        var raw = Component.empty().append(Component.literal("[08:42]").withColor(0xAAAAAA))
            .append("✉✉✉ [Вы → FixturePeer]: ").append(Component.literal("hello").withColor(0xFFFFFF));
        var parsed = new PepelandParser().parse(raw, "FixtureSelf", null, true);
        check(parsed != null && parsed.message().kind() == Kind.PRIVATE_OUT, "Timestamp does not obscure the private envelope");
        var result = new ChatFormatter().formatPublicChat(parsed, new ChatConfig());
        check(result.getString().equals("[08:42] [ЛС] Я → FixturePeer ➠ hello") && rgb(result, "hello") == 0xFF55FF,
            "Timestamp and MineCorp private styling coexist");
    }

    @Test
    void decoratedPublicChat() throws Exception {
        var original = captured("global");
        var sprite = new PlayerSprite(ResolvableProfile.createResolved(new GameProfile(
            UUID.fromString("00000000-0000-0000-0000-000000000100"), "FixturePlayer")), true);
        var head = Component.object(sprite);
        var render = Component.empty().append(head).append(" ");
        var badgeFont = new FontDescription.Resource(Identifier.fromNamespaceAndPath("figura", "badges"));
        for (int i = 0; i < original.getSiblings().size(); i++) {
            render.append(original.getSiblings().get(i));
            if (i == 2) {
                render.append(Component.literal("\uE330").withStyle(value -> value.withFont(badgeFont)));
            }
        }
        var parsed = new PepelandParser().parse(render);
        check(parsed != null && parsed.lineHead().getContents() == head.getContents(), "Retain the head object");
        check(parsed.message().figuraBadges().size() == 1, "Figura badge separated");
        var formatted = new ChatFormatter().formatPublicChat(parsed, new ChatConfig());
        check(formatted.getSiblings().getFirst().getContents() == head.getContents(), "Render original head object");
        check(style(formatted, "\uE330").getFont().equals(badgeFont), "Retain Figura font");
    }

    @Test
    void chatHeadConvertedToStyledGlyph() throws Exception {
        var source = captured("local");
        var sprite = new PlayerSprite(ResolvableProfile.createResolved(new GameProfile(
            UUID.fromString("00000000-0000-0000-0000-000000000100"), "FixturePlayer")), true);
        var head = Component.object(sprite);
        var badgeFont = new FontDescription.Resource(Identifier.fromNamespaceAndPath("figura", "badges"));
        var decorated = Component.empty()
            .append(source.getSiblings().get(0))
            .append(head)
            .append(source.getSiblings().get(1))
            .append(" ")
            .append(Component.literal("ᚸ").withStyle(value -> value.withFont(badgeFont)))
            .append(source.getSiblings().get(2));

        var flattened = Component.empty();
        decorated.visit((style, text) -> {
            if (!text.isEmpty()) {
                flattened.append(Component.literal(text).setStyle(style));
            }
            return Optional.empty();
        }, Style.EMPTY);

        var parser = new PepelandParser();
        var parsed = parser.parse(flattened);
        check(parsed != null && parsed.message().channel() == Channel.LOCAL, "Local with both client mods");
        check(parsed.nameHead().getStyle().getFont().equals(sprite.fontDescription()), "Preserve inline sprite");
        var formatted = new ChatFormatter().formatPublicChat(parsed, new ChatConfig());
        check(style(formatted, "\uFFFC").getFont().equals(sprite.fontDescription()), "Draw original sprite on the styled line");
        check(style(formatted, "ᚸ").getFont().equals(badgeFont), "Retain the Figura badge");
        check(style(formatted, "F").getInsertion().equals("/tell FixturePlayer "), "Retain nickname insertion");
        check(formatted.getString().contains("♦ ᚸ ➠ Fixture local"), "Move badges and format body");
    }

    @Test
    void decoratedNicknameImmediatelyAfterPublicSeparator() throws Exception {
        var original = captured("global");
        var senderStyle = style(original, "FixturePlayer");
        var peerStyle = senderStyle.withInsertion("/tell FixturePeer ").withColor(0xFFAA33);
        var badgeStyle = senderStyle.withColor(0xFF5555);
        var figuraStyle = Style.EMPTY.withFont(new FontDescription.Resource(Identifier.fromNamespaceAndPath("figura", "badges")))
            .withColor(0x55AAFF).withHoverEvent(new HoverEvent.ShowText(Component.literal("Figura badge")));
        var sprite = new PlayerSprite(ResolvableProfile.createResolved(new GameProfile(
            UUID.fromString("00000000-0000-0000-0000-000000000100"), "FixturePeer")), true);
        var prefix = Component.empty()
            .append(Component.literal("[Мир: ").withColor(0x5577FF))
            .append(Component.literal("Лобби] ").withColor(0x5577FF))
            .append(original.getSiblings().getFirst())
            .append(Component.literal("🐎").setStyle(badgeStyle)).append(" ")
            .append(Component.literal("FixturePlayer").setStyle(senderStyle));
        var separator = Component.literal(":").withColor(0xA3A3A3);
        var parser = new PepelandParser();
        var config = new ChatConfig();
        config.worldMode = ChatConfig.WorldMode.TAG;

        for (Component head : List.of(Component.object(sprite),
            Component.literal("\uFFFC").withStyle(style -> style.withFont(sprite.fontDescription())))) {
            var source = prefix.copy().append(separator).append(head).append(" ")
                .append(Component.literal("FixturePeer").setStyle(peerStyle)).append(" ")
                .append(Component.literal("ᚸ").setStyle(figuraStyle))
                .append(Component.literal(" Exactly)").withColor(0xFFFFFF));
            var parsed = parser.parse(source);
            check(parsed != null && parsed.message().channel() == Channel.GLOBAL && "lobby".equals(parsed.message().worldId()),
                "A portrait immediately after the colon starts the body of a global message");
            check(parsed.message().sender().username().equals("FixturePlayer"), "Use the sender before the colon");
            var result = new ChatFormatter().formatPublicChat(parsed, config);
            check(result.getString().equals("[Лобби]FixturePlayer 🐎 ➠ " + head.getString() + " FixturePeer ᚸ Exactly)"),
                "Render the Lobby channel layout");
            check(rgb(result, "➠") == 0xFFAA00 && rgb(result, " Exactly)") == 0xFFAA00, "Apply the global channel color");
            check(style(result, "\uFFFC").getFont().equals(sprite.fontDescription()), "Draw the mentioned player's portrait in the body");
            check(style(result, "FixturePeer").equals(peerStyle), "Keep the mentioned player's color and actions");
            check(style(result, "🐎").equals(badgeStyle) && style(result, "ᚸ").equals(figuraStyle), "Keep both badges and their styles");
            check(style(result, "F").getClickEvent().equals(senderStyle.getClickEvent())
                && style(result, "F").getInsertion().equals(senderStyle.getInsertion()), "Keep the sender's actions");
        }

        check(parser.parse(prefix.copy().append(separator).append("\uFFFC FixturePeer")) == null,
            "A literal placeholder without a portrait font cannot replace the separator space");
    }

    @Test
    void serverWorldsAndEmbeddedEmote() throws Exception {
        var parser = new PepelandParser();
        var formatter = new ChatFormatter();
        var config = new ChatConfig();
        config.worldMode = ChatConfig.WorldMode.TAG;
        var original = captured("global");
        var labels = List.of("Постройки #1", "Постройки #2", "Фермы", "Торговля", "Ресурсы #1", "Ресурсы #2", "Лобби");
        var tags = List.of("МП1", "МП2", "Фермы", "ТЗ", "МР1", "МР2", "Лобби");
        for (int i = 0; i < labels.size(); i++) {
            var source = Component.empty().append(Component.literal("[Мир: " + labels.get(i) + "] ").withColor(0x5577FF));
            original.getSiblings().forEach(source::append);
            var parsed = parser.parse(source);
            var styled = formatter.formatPublicChat(parsed, config);
            check(styled.getString().startsWith("[" + tags.get(i) + "]"), "World label " + labels.get(i));
        }
        var source = Component.empty().append(original);
        source.append(Component.literal("Hello\uF804 again").withColor(0xFFFFFF));
        var text = formatter.formatPublicChat(parser.parse(source), config);
        check(rgb(text, "Hello") == 0xFFAA00 && rgb(text, "\uF804") == 0xFFFFFF && rgb(text, " again") == 0xFFAA00,
            "Recolor text around a default-font bitmap without tinting the glyph");
    }

    @Test
    void publicChatWithPlusMark() throws Exception {
        var original = captured("global");
        var parser = new PepelandParser();
        var formatter = new ChatFormatter();
        var config = new ChatConfig();
        config.worldMode = ChatConfig.WorldMode.TAG;
        var markHover = new HoverEvent.ShowText(Component.literal("Original mark tooltip"));

        for (boolean sharesSenderStyle : List.of(false, true)) {
            Style base = sharesSenderStyle ? original.getSiblings().get(1).getStyle() : Style.EMPTY;
            var mark = Component.literal("➕ ").setStyle(base.withColor(0x55FF55).withHoverEvent(markHover));
            var source = Component.empty().append("[Мир: Постройки #1] ").append(original.getSiblings().getFirst()).append(mark);
            for (int i = 1; i < original.getSiblings().size(); i++) {
                source.append(original.getSiblings().get(i));
            }
            var parsed = parser.parse(source);
            check(parsed != null && parsed.message().channel() == Channel.GLOBAL, "Global with the plus marker");
            var formatted = formatter.formatPublicChat(parsed, config);
            check(formatted.getString().equals("[МП1]FixturePlayer ➕ ♦ ➠ Fixture global"), "Server marks remain in order");
            check(style(formatted, "➕").getHoverEvent() == markHover && rgb(formatted, "➕") == 0x55FF55,
                "Preserve marker hover and color");
            check(java.util.Objects.equals(style(formatted, "➕").getClickEvent(), base.getClickEvent()),
                "Preserve marker click");
        }
        check(parser.parse(Component.literal("[G] ➕ FixturePlayer: text")) == null, "A plus alone does not identify the format");
    }

    @Test
    void badgePositionsPreserveUncataloguedCosmetics() throws Exception {
        var original = captured("global");
        var parser = new PepelandParser();
        var formatter = new ChatFormatter();
        var config = new ChatConfig();
        var cosmeticFont = new FontDescription.Resource(Identifier.fromNamespaceAndPath("fixture", "seasonal"));
        var click = new ClickEvent.SuggestCommand("/fixture");
        var hover = new HoverEvent.ShowText(Component.literal("Seasonal fixture"));
        var style = Style.EMPTY.withColor(0xAA22CC).withFont(cosmeticFont).withClickEvent(click).withHoverEvent(hover);
        var source = Component.empty().append(original.getSiblings().getFirst());
        source.append(Component.literal("👩🏽‍🚀 ").setStyle(style));
        source.append(Component.literal("e").withColor(0x22EECC));
        source.append(Component.literal("\u0301 ").withColor(0xAA6600));
        original.getSiblings().subList(2, original.getSiblings().size()).forEach(source::append);

        var parsed = parser.parse(source);
        check(parsed != null && parsed.message().serverBadges().size() == 2, "Two positional badges without slot tooltips");
        var result = formatter.formatPublicChat(parsed, config);
        check(result.getString().equals("FixturePlayer 👩🏽‍🚀 e\u0301 ➠ Fixture global"), "Badge order and grapheme boundaries");
        check(style(result, "👩🏽‍🚀").equals(style) && rgb(result, "\u0301") == 0xAA6600, "Original styles of both badges");

        var nick = original.getSiblings().get(2);
        var combined = Component.empty().append(original.getSiblings().getFirst())
            .append(Component.literal("☀ " + nick.getString()).setStyle(nick.getStyle()));
        original.getSiblings().subList(3, original.getSiblings().size()).forEach(combined::append);
        var combinedResult = formatter.formatPublicChat(parser.parse(combined), config);
        check(combinedResult.getString().equals("FixturePlayer ☀ ➠ Fixture global"), "Separate nickname from badge in the same run");
    }

    @Test
    void serverPaintOverridesNonStaffRankPalette() {
        var config = new ChatConfig();
        var formatter = new ChatFormatter();
        config.playerRanks.put("fixture", "vip");
        config.rankColors.get(config.palette).put("vip", "&6");
        var display = Component.literal("Fix").withColor(0x123456).append(Component.literal("ture").withColor(0xABCDEF));
        var model = line("Fixture", display, PaintStatus.SERVER, true);
        for (var mode : ChatConfig.NickMode.values()) {
            config.nickMode = mode;
            var decorated = formatter.format(model, config);
            check(rgb(decorated, "Fix") == 0x123456 && rgb(decorated, "ture") == 0xABCDEF && rgb(decorated, "Ⓥ") == 0x55FF55,
                "Keep a paid gradient and color the rank letter independently in " + mode);
        }
        config.nickMode = ChatConfig.NickMode.RANK;
        config.ranks.put("vip", new ChatConfig.Rank("VIP", "Ⓥ", true));
        check(rgb(formatter.format(model, config), "F") == 0xFFAA00, "Explicit staff assignment can use the rank paint");
        config.ranks.put("vip", new ChatConfig.Rank("VIP", "Ⓥ", false));
        config.playerPaints.put("fixture", new ChatConfig.Paint(ChatConfig.ColorMode.GRADIENT, List.of("&e")));
        check(rgb(formatter.format(model, config), "F") == 0xFFFF55, "Explicit local per-player override retains priority");
    }

    @Test
    void rankLettersUseTheRequestedColorsInEveryPalette() {
        var config = new ChatConfig();
        var colors = java.util.Map.of(
            "admin", 0xFF5555, "moder", 0x5555FF, "creative", 0x55FFFF, "vip", 0x55FF55, "helper", 0xFFFF55,
            "builder", 0xAAAAAA, "tester", 0xAA00AA, "judge", 0xAA0000, "operator", 0xFFAA00);
        var formatter = new ChatFormatter();
        for (var palette : ChatConfig.Palette.values()) {
            config.palette = palette;
            colors.forEach((id, color) -> {
                config.playerRanks.put("fixture", id);
                var result = formatter.format(line("Fixture", Component.literal("Fixture"), PaintStatus.NONE, true), config);
                check(rgb(result, config.ranks.get(id).symbol()) == color, "Rank letter color for " + id + " in " + palette);
            });
        }
        config.playerRanks.put("fixture", "vip");
        config.rankPrefixColors.put("vip", "#102030");
        var customPrefix = formatter.format(line("Fixture", Component.literal("Fixture"), PaintStatus.NONE, true), config);
        check(rgb(customPrefix, "Ⓥ") == 0x102030 && rgb(customPrefix, "F") == 0x00AAAA, "Prefix override leaves nickname alone");
    }

    @Test
    void captureFallsBackForUnsupportedStyle() {
        var capture = new JsonObject();
        var localFont = new FontDescription() {};
        var unsupported = Component.literal("owned test").setStyle(Style.EMPTY.withFont(localFont))
            .append(Component.literal(" sibling").withColor(0xAA5500));
        ComponentCapture.encodeComponent(capture, unsupported, JsonOps.INSTANCE);
        var tree = capture.getAsJsonObject("diagnosticTree");
        check(tree != null && tree.has("contents") && tree.has("fontClass")
            && tree.getAsJsonArray("siblings").size() == 1, "Save diagnostic tree for unencodable mod style");
    }

    private static Component captured(String kind) throws Exception {
        try (var input = ChatChecks.class.getResourceAsStream("/pepeland/" + kind + ".json");
             var reader = new InputStreamReader(input, StandardCharsets.UTF_8)) {
            var fixture = JsonParser.parseReader(reader).getAsJsonObject();
            return ComponentSerialization.CODEC.parse(JsonOps.INSTANCE, fixture.get("component")).getOrThrow();
        }
    }

    private static void route(String input, boolean enabled, InputRouter.Action action, String payload) {
        check(InputRouter.route(input, enabled).equals(new InputRouter.Route(action, payload)), "Input: " + input);
    }

    @Test
    void formatting() {
        var config = new ChatConfig();
        var formatter = new ChatFormatter();
        var click = new ClickEvent.SuggestCommand("/msg FixturePlayer ");
        var nickHover = new HoverEvent.ShowText(Component.literal("server tooltip").withColor(0x876543));
        var nick = Component.literal("PWGoood").withStyle(style -> style.withClickEvent(click).withHoverEvent(nickHover));
        var serverBadge = Component.literal("\uF830").withColor(0x00FF00);
        var officialBadge = Component.literal("\uF831").withColor(0x00FF01);
        var figuraFont = new FontDescription.Resource(Identifier.fromNamespaceAndPath("figura", "badge"));
        var figuraBadge = Component.literal("\uE330").withStyle(style -> style.withFont(figuraFont));
        // Use a default-font private-use fixture because the server pack places emotes in minecraft:default.
        var emote = Component.literal("\uF804").withColor(0xAABBCC);
        var interactive = Component.literal(" link").withStyle(style -> style.withColor(0x135790).withClickEvent(click));
        var selector = Component.translatable("fixture.component", Component.literal("arg"));
        var original = Component.literal("fixture original").append(nick).append(serverBadge).append(emote);
        var player = new Identity("PWGoood", UUID.randomUUID());
        var model = new ChatMessage(original, Channel.GLOBAL, Kind.PLAYER, "build1", null, player, null,
            new Name(player, nick, PaintStatus.NONE, true), List.of(serverBadge, officialBadge), List.of(figuraBadge),
            List.of(new BodyPart(Component.literal("hello "), true), new BodyPart(emote, true),
                new BodyPart(interactive, true), new BodyPart(selector, false)));
        var icon = formatter.format(model, config);
        check(icon.getString().startsWith("\uE001 ⓄPWGoood \uF830 \uF831 \uE330 ➠ hello \uF804 link"), "Global layout");
        check(style(icon, "\uE001").getFont().equals(new FontDescription.Resource(
            Identifier.fromNamespaceAndPath("pepeland_chat_customizer", "worlds"))), "World font namespace");
        check(style(icon, "\uE001").getHoverEvent() instanceof HoverEvent.ShowText tooltip
            && tooltip.value().getString().equals("Мир построек 1 (средневековый)"), "World hover");
        check(rgb(icon, "➠") == 0xFFAA00 && rgb(icon, "hello ") == 0xFFAA00, "Global color");
        check(rgb(icon, "\uF804") == 0xAABBCC && rgb(icon, " link") == 0x135790, "Emote and click colors");
        check(style(icon, " link").getClickEvent().equals(click), "Body click");
        check(style(icon, "\uE330").getFont().equals(figuraFont), "Figura font");
        check(icon.getSiblings().getLast().getSiblings().getLast() == selector, "Special component identity");
        check(style(icon, "W").getClickEvent().equals(click), "Inherited nickname click");
        check(style(icon, "W").getHoverEvent() instanceof HoverEvent.ShowText tooltip
            && tooltip.value().getString().contains("server tooltip\nНик: PWGoood"), "Combined server hover");
        check(nick.getStyle().getHoverEvent() == nickHover && nick.getStyle().getColor() == null, "Original nick untouched");
        check(model.sender().uuid().equals(player.uuid()), "Original sender metadata");

        config.worldMode = ChatConfig.WorldMode.TAG;
        var local = formatter.format(new ChatMessage(original, Channel.LOCAL, Kind.PLAYER, "build1", null, player, null,
            model.name(), List.of(), List.of(), List.of(new BodyPart(Component.literal("local"), true))), config);
        check(local.getString().equals("[МП1]ⓄPWGoood ➠ local"), "Tag spacing");
        check(rgb(local, "[") == 0xFFFFFF && rgb(local, "МП1") == 0xFFFF55, "Tag colors");
        check(rgb(local, "➠") == 0xFFFFFF && rgb(local, "local") == 0xFFFFFF, "Local color");
        int index = 0;
        for (var id : config.worlds.keySet()) {
            var world = config.worlds.get(id);
            var variant = new ChatMessage(original, Channel.LOCAL, Kind.PLAYER, id, null, player, null,
                model.name(), List.of(), List.of(), model.body());
            config.worldMode = ChatConfig.WorldMode.ICON;
            check(style(formatter.format(variant, config), Character.toString(0xE001 + index)).getColor().getValue()
                == ChatConfig.rgb(world.color()), "Icon color: " + id);
            config.worldMode = ChatConfig.WorldMode.TAG;
            check(formatter.format(variant, config).getString().startsWith("[" + world.tag() + "]ⓄPWGoood"), "World tag: " + id);
            index++;
        }
        for (Kind kind : List.of(Kind.PRIVATE_IN, Kind.PRIVATE_OUT)) {
            var pm = new ChatMessage(original, Channel.PRIVATE, kind, null, null, player, player,
                model.name(), List.of(), List.of(), List.of(new BodyPart(Component.literal("pm"), true)));
            var value = formatter.format(pm, config);
            check(value.getString().equals((kind == Kind.PRIVATE_IN ? "[ЛС] " : "[ЛС] Я → ") + "ⓄPWGoood ➠ pm"), "Private direction");
            check(rgb(value, "pm") == 0xFF55FF && rgb(value, "➠") == 0xFF55FF, "Private color");
        }
        var unknownWorld = new ChatMessage(original, Channel.LOCAL, Kind.PLAYER, "unknown", Component.literal("[Неизвестный мир]"),
            player, null, model.name(), List.of(), List.of(), model.body());
        check(formatter.format(unknownWorld, config).getString().startsWith("[Неизвестный мир] ⓄPWGoood"), "Unknown world preserved");
        config.formatChat = false;
        check(formatter.format(model, config) == original, "Master switch returns original");
        config.formatChat = true;
        var invalid = new ChatMessage(original, null, Kind.PLAYER, null, null, null, null, null, List.of(), List.of(), List.of());
        check(formatter.format(invalid, config) == original, "Incomplete model safe fallback");
    }

    @Test
    void nicknameModes() {
        var config = new ChatConfig();
        var formatter = new ChatFormatter();
        var hover = new HoverEvent.ShowEntity(new HoverEvent.EntityTooltipInfo(EntityTypes.PLAYER, UUID.randomUUID(), Optional.empty()));
        var name = Component.literal("P").withColor(0x112233).append(Component.literal("WGoood").withColor(0x334455))
            .withStyle(style -> style.withHoverEvent(hover));
        var model = line("PWGoood", name, PaintStatus.SERVER, true);
        config.palette = ChatConfig.Palette.CREATIVE;
        var rank = formatter.format(model, config);
        check(rgb(rank, "P") == 0x00AA00 && rgb(rank, "Ⓞ") == 0xFFAA00, "Creative Operator nickname and fixed prefix");
        check(style(rank, "P").getHoverEvent() == hover, "Non-text hover preserved");
        config.nickMode = ChatConfig.NickMode.SERVER;
        var server = formatter.format(model, config);
        check(rgb(server, "P") == 0x112233 && rgb(server, "WGoood") == 0x334455, "Paid per-span colors");
        config.rankLetters = false;
        config.playerPaints.put("pwgoood", new ChatConfig.Paint(ChatConfig.ColorMode.GRADIENT, List.of("#000000", "#FFFFFF")));
        var gradient = formatter.format(model, config);
        check(rgb(gradient, "P") == 0x000000 && !gradient.getString().contains("Ⓞ"), "Explicit paint and independent rank letter");
        check(style(gradient, "P").getHoverEvent() == hover, "Paint retains entity hover");
        check(ChatFormatter.colorAt(new int[]{0x000000, 0xFF0000, 0xFFFFFF}, ChatConfig.ColorMode.GRADIENT, 2, 5)
            == 0xFF0000, "Middle gradient stop");
        check(ChatFormatter.colorAt(new int[]{0xABCDEF, 0x012345}, ChatConfig.ColorMode.ALTERNATING, 3, 8)
            == 0x012345, "Alternating palette");
        var display = Component.literal("Display").withColor(0x123456);
        var figura = formatter.format(line("PWGoood", display, PaintStatus.SERVER, false), config);
        check(rgb(figura, "Display") == 0x123456, "Custom unpaintable name");
        var noPaint = formatter.format(line("Fixture", Component.literal("F"), PaintStatus.NONE, true), config);
        check(rgb(noPaint, "F") == 0x00AAAA, "No paint fallback");
        var unknown = formatter.format(line("Fixture", Component.literal("F").withColor(0x765432), PaintStatus.UNKNOWN, true), config);
        check(rgb(unknown, "F") == 0x765432, "Unconfirmed paint preserved");
        for (String judge : List.of("Pooshka", "Gwinsen", "rilaveon", "DremoAVND")) {
            config.rankLetters = true;
            config.nickMode = ChatConfig.NickMode.RANK;
            var value = formatter.format(line(judge, Component.literal(judge), PaintStatus.NONE, true), config);
            check(value.getString().startsWith("Ⓙ" + judge) && rgb(value, "Ⓙ") == 0xAA0000, "Judge: " + judge);
        }
    }

    @Test
    void notifications() {
        var config = new ChatConfig();
        var formatter = new ChatFormatter();
        check(!ChatFormatter.visible(Kind.JOIN, config) && !ChatFormatter.visible(Kind.QUIT, config), "Default join/quit filters");
        check(ChatFormatter.visible(Kind.FRIEND_JOIN, config) && ChatFormatter.visible(Kind.FRIEND_QUIT, config), "Independent friend defaults");
        config.showFriends = false;
        check(!ChatFormatter.visible(Kind.FRIEND_QUIT, config) && ChatFormatter.visible(Kind.BROADCAST, config), "Broadcast unaffected");
        var component = Component.literal("raw system");
        var broadcast = new ChatMessage(component, null, Kind.BROADCAST, null, null, null, null, null, List.of(), List.of(),
            List.of(new BodyPart(Component.literal("notice"), true)));
        var transformed = formatter.format(broadcast, config);
        check(transformed.getString().equals("[Объявление] notice") && rgb(transformed, "Объявление") == 0xAA0000, "Broadcast format");
        var unknown = new ChatMessage(component, null, Kind.UNKNOWN, null, null, null, null, null, List.of(), List.of(), List.of());
        check(formatter.format(unknown, config) == component && ChatFormatter.visible(Kind.UNKNOWN, config), "Unknown system original");
    }

    private static ChatMessage line(String name, Component display, PaintStatus paint, boolean paintable) {
        var identity = new Identity(name, null);
        return new ChatMessage(Component.literal("raw"), Channel.GLOBAL, Kind.PLAYER, null, null, identity, null,
            new Name(identity, display, paint, paintable), List.of(), List.of(), List.of());
    }

    @Test
    void configRoundTrip() throws Exception {
        var folder = Files.createTempDirectory("pepeland-chat-checks");
        var path = folder.resolve("test.json");
        try {
            var config = new ChatConfig();
            config.globalAlias = false;
            config.playerPaints.put("pwgoood", new ChatConfig.Paint(ChatConfig.ColorMode.GRADIENT, List.of("&6", "#112233")));
            config.worlds.remove("lobby");
            config.worlds.put("build1", new ChatConfig.World("Постройки", "П", "#112233", "\uE001"));
            config.save(path);
            var reloaded = ChatConfig.load(path);
            check(!reloaded.globalAlias && config.playerPaints.equals(reloaded.playerPaints), "Persist local config");
            check(reloaded.worlds.get("lobby").glyph().equals("\uE007"), "Introduce the lobby glyph in a saved configuration");
            check(reloaded.worlds.get("build1").equals(config.worlds.get("build1")), "Keep user world edits");
            var unsupported = "{\"schemaVersion\": 99}";
            Files.writeString(path, unsupported);
            check(ChatConfig.load(path).globalAlias && Files.readString(path).equals(unsupported), "Invalid config kept on disk");
        } finally {
            Files.deleteIfExists(path);
            Files.deleteIfExists(folder);
        }
    }

    @Test
    void worldAtlas() throws Exception {
        var path = "/assets/pepeland_chat_customizer/textures/font/worlds.png";
        try (var input = ChatChecks.class.getResourceAsStream(path)) {
            var image = ImageIO.read(input);
            check(image.getWidth() == 56 && image.getHeight() == 8, "Atlas dimensions");
            String[] expected = {
                "10100101 00001110 00010000 01111110 00010000 00011000",
                "11100111 11101110 01010100 11111111 00111000 00111100",
                "01111110 10101010 00111000 10101011 00111010 01110110",
                "01111110 11101110 01010100 11111111 01111110 01110110",
                "01011010 10101010 00111000 01000010 01101111 01110110",
                "01111110 11101110 00010100 01111010 11000111 01111110",
                "01100110 10101010 00111000 01001010 11000011 00111100",
                "11100111 11111111 00010000 01111110 11111111 00011000"
            };
            String[] lobby = {
                "00111100", "01100110", "11000011", "11001011", "11010011", "11000011", "11000011", "11111111"
            };
            for (int y = 0; y < 8; y++) {
                String row = expected[y].replace(" ", "") + lobby[y];
                for (int x = 0; x < 56; x++) {
                    check(image.getRGB(x, y) == (row.charAt(x) == '1' ? 0xFFFFFFFF : 0), "Atlas pixel " + x + "," + y);
                }
            }
        }
    }

    private static Style style(Component component, String token) {
        return component.visit((style, text) -> text.equals(token) ? Optional.of(style) : Optional.empty(), Style.EMPTY)
            .orElseThrow(() -> new AssertionError("Missing styled token: " + token + " from " + component.getString()));
    }

    private static int rgb(Component component, String token) {
        return style(component, token).getColor().getValue();
    }

    private static void check(boolean result, String label) {
        if (!result) {
            throw new AssertionError(label);
        }
    }
}

package local.pepelandchat;

import net.minecraft.network.chat.Component;

import java.util.List;
import java.util.UUID;

/** Parts must carry their effective inherited style when detached from a server component. */
record ChatMessage(
    Component original, Channel channel, Kind kind, String worldId, Component originalWorld,
    Identity sender, Identity recipient, Name name, List<Component> serverBadges,
    List<Component> figuraBadges, List<BodyPart> body
) {
    enum Channel {
        GLOBAL(0xFFAA00), LOCAL(0xFFFFFF), PRIVATE(0xFF55FF), CLAN(0x55FF55);

        final int color;
        Channel(int color) { this.color = color; }
    }

    enum Kind { PLAYER, PRIVATE_IN, PRIVATE_OUT, JOIN, QUIT, FRIEND_JOIN, FRIEND_QUIT, BROADCAST, DEATH, UNKNOWN }
    enum PaintStatus { NONE, SERVER, UNKNOWN, PRIVATE_DECORATION }

    record Identity(String username, UUID uuid) {}
    /** A modded/custom name can be kept intact by leaving paintable false. */
    record Name(Identity identity, Component display, PaintStatus paintStatus, boolean paintable) {}
    /** Only a verified ordinary text leaf may be marked for channel recoloring. */
    record BodyPart(Component component, boolean ordinaryText) {}
}

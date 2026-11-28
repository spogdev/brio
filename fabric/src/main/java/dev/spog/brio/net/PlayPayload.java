package dev.spog.brio.net;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.Identifier;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/** brio:play — starts a defined animation on an entity, already {@code offsetSeconds} in. */
public record PlayPayload(int entityId, String animationId, float offsetSeconds) implements CustomPacketPayload {
    public static final Type<PlayPayload> TYPE = new Type<>(Identifier.fromNamespaceAndPath("brio", "play"));
    public static final StreamCodec<FriendlyByteBuf, PlayPayload> CODEC = StreamCodec.of(
            (buf, p) -> {
                buf.writeVarInt(p.entityId);
                buf.writeUtf(p.animationId, Limits.ID);
                buf.writeFloat(p.offsetSeconds);
            },
            buf -> new PlayPayload(buf.readVarInt(), buf.readUtf(Limits.ID), buf.readFloat()));

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}

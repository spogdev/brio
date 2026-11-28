package dev.spog.brio.net;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.Identifier;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/** brio:define — registers (or replaces) an animation for this connection. */
public record DefinePayload(String id, String json) implements CustomPacketPayload {
    public static final Type<DefinePayload> TYPE = new Type<>(Identifier.fromNamespaceAndPath("brio", "define"));
    public static final StreamCodec<FriendlyByteBuf, DefinePayload> CODEC = StreamCodec.of(
            (buf, p) -> {
                buf.writeUtf(p.id, Limits.ID);
                buf.writeUtf(p.json, Limits.JSON);
            },
            buf -> new DefinePayload(buf.readUtf(Limits.ID), buf.readUtf(Limits.JSON)));

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}

package dev.spog.brio.net;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.Identifier;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/** brio:stop — stops whatever animation an entity is playing. */
public record StopPayload(int entityId) implements CustomPacketPayload {
    public static final Type<StopPayload> TYPE = new Type<>(Identifier.fromNamespaceAndPath("brio", "stop"));
    public static final StreamCodec<FriendlyByteBuf, StopPayload> CODEC = StreamCodec.of(
            (buf, p) -> buf.writeVarInt(p.entityId),
            buf -> new StopPayload(buf.readVarInt()));

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}

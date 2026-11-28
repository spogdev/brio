package dev.spog.brio;

import dev.spog.brio.net.DefinePayload;
import dev.spog.brio.net.PlayPayload;
import dev.spog.brio.net.StopPayload;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.minecraft.world.entity.Entity;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class BrioClient implements ClientModInitializer {
    public static final String MOD_ID = "brio";
    public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

    @Override
    public void onInitializeClient() {
        // Version-specific: Fabric API renamed playS2C() to clientboundPlay() in 26.1.
        PayloadTypeRegistry.clientboundPlay().register(DefinePayload.TYPE, DefinePayload.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(PlayPayload.TYPE, PlayPayload.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(StopPayload.TYPE, StopPayload.CODEC);

        ClientPlayNetworking.registerGlobalReceiver(DefinePayload.TYPE, (payload, context) -> {
            try {
                Animator.define(payload.id(), AnimationParser.parse(payload.json()));
            } catch (RuntimeException e) {
                LOGGER.warn("Server sent invalid animation '{}': {}", payload.id(), e.getMessage());
            }
        });
        ClientPlayNetworking.registerGlobalReceiver(PlayPayload.TYPE, (payload, context) -> {
            Entity entity = context.client().level == null ? null : context.client().level.getEntity(payload.entityId());
            Animator.play(payload.entityId(), payload.animationId(), payload.offsetSeconds(),
                    entity == null ? Float.NaN : entity.tickCount);
        });
        ClientPlayNetworking.registerGlobalReceiver(StopPayload.TYPE, (payload, context) ->
                Animator.stop(payload.entityId()));

        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> Animator.reset());
    }
}

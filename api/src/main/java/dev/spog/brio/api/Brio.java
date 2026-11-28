package dev.spog.brio.api;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.papermc.paper.event.player.PlayerTrackEntityEvent;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRegisterChannelEvent;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.messaging.Messenger;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * Server side of Brio. Shade this into your plugin, create one instance in {@code onEnable}, and play animations
 * on players. Players without the Brio client mod are skipped silently.
 *
 * <pre>{@code
 * Brio brio = Brio.create(this);
 * brio.play(player, Presets.EVOKER_SPELLCAST);
 * brio.stop(player);
 * }</pre>
 *
 * <p>All methods must be called on the main server thread.
 */
public final class Brio {
    public static final String DEFINE_CHANNEL = "brio:define";
    public static final String PLAY_CHANNEL = "brio:play";
    public static final String STOP_CHANNEL = "brio:stop";
    private static final List<String> CHANNELS = List.of(DEFINE_CHANNEL, PLAY_CHANNEL, STOP_CHANNEL);

    /** Must match the client's limits (brio net.Limits). */
    private static final int MAX_ID_LENGTH = 256;
    private static final int MAX_JSON_LENGTH = 262_144;
    private static final Set<String> BONES = Set.of("head", "body", "right_arm", "left_arm", "right_leg", "left_leg");

    private final Plugin plugin;
    private final Map<String, Definition> definitions = new LinkedHashMap<>();
    private final Map<UUID, Active> active = new HashMap<>();
    /** Players whose client has registered every Brio channel and has received our definitions. */
    private final Set<UUID> synced = new HashSet<>();

    private record Definition(String json, double lengthSeconds, boolean once) {
    }

    private record Active(String animationId, long startNanos, double lengthSeconds, boolean once) {
        double elapsedSeconds() {
            return (System.nanoTime() - startNanos) / 1e9;
        }

        boolean expired() {
            return once && elapsedSeconds() > lengthSeconds;
        }
    }

    private Brio(Plugin plugin) {
        this.plugin = plugin;
    }

    /** Registers the plugin channels and listeners for {@code plugin} and loads the built-in {@link Presets}. */
    public static Brio create(Plugin plugin) {
        Objects.requireNonNull(plugin, "plugin");
        Brio brio = new Brio(plugin);
        Messenger messenger = Bukkit.getMessenger();
        for (String channel : CHANNELS) messenger.registerOutgoingPluginChannel(plugin, channel);
        brio.loadPresets();
        Bukkit.getPluginManager().registerEvents(brio.new Events(), plugin);
        for (Player player : Bukkit.getOnlinePlayers()) brio.trySync(player); // e.g. after /reload
        return brio;
    }

    /**
     * Registers (or replaces) an animation in the Brio JSON format and sends it to every player with the mod.
     *
     * @param id   a namespaced id such as {@code "myplugin:wave"}
     * @param json the animation, see the README for the format
     * @throws IllegalArgumentException if the JSON is not a valid Brio animation
     */
    public void register(String id, String json) {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(json, "json");
        if (id.isEmpty() || id.length() > MAX_ID_LENGTH) throw new IllegalArgumentException("bad animation id: " + id);
        if (json.length() > MAX_JSON_LENGTH) throw new IllegalArgumentException("animation " + id + " is too large");
        Definition definition = validate(id, json);
        definitions.put(id, definition);
        byte[] packet = new Packet().string(id).string(definition.json).bytes();
        for (Player player : Bukkit.getOnlinePlayers()) {
            if (synced.contains(player.getUniqueId())) player.sendPluginMessage(plugin, DEFINE_CHANNEL, packet);
        }
    }

    /** Registers an animation built in code. */
    public void register(String id, BrioAnimation animation) {
        register(id, animation.toJson());
    }

    /** Registers an animation from a JSON resource inside your plugin jar, e.g. {@code "animations/wave.json"}. */
    public void registerResource(String id, String resourcePath) {
        InputStream in = plugin.getResource(resourcePath);
        if (in == null) throw new IllegalArgumentException("resource not found: " + resourcePath);
        register(id, read(in));
    }

    public boolean isRegistered(String id) {
        return definitions.containsKey(id);
    }

    public Set<String> animations() {
        return Collections.unmodifiableSet(definitions.keySet());
    }

    /** Whether this player runs the Brio client mod and can see animations. */
    public boolean hasMod(Player player) {
        return player.getListeningPluginChannels().containsAll(CHANNELS);
    }

    /**
     * Plays an animation on {@code target}, seen by the target and by every player who can see them, including
     * players who come into view later (looping and held animations keep going until {@link #stop}).
     * Replaces any animation the target was playing.
     */
    public void play(Player target, String animationId) {
        Definition definition = definition(animationId);
        active.put(target.getUniqueId(),
                new Active(animationId, System.nanoTime(), definition.lengthSeconds, definition.once));
        for (Player viewer : viewers(target)) sendPlay(viewer, target, animationId, 0);
    }

    /**
     * Plays an animation on {@code target} for the given viewers only. It is not remembered: players who come
     * into view later do not see it, and it does not replace the target's {@link #play(Player, String)} state.
     */
    public void play(Player target, String animationId, Collection<? extends Player> viewers) {
        definition(animationId);
        for (Player viewer : viewers) sendPlay(viewer, target, animationId, 0);
    }

    /** Stops whatever animation {@code target} is playing, for everyone who can see them. */
    public void stop(Player target) {
        active.remove(target.getUniqueId());
        byte[] packet = new Packet().varInt(target.getEntityId()).bytes();
        for (Player viewer : viewers(target)) {
            if (synced.contains(viewer.getUniqueId())) viewer.sendPluginMessage(plugin, STOP_CHANNEL, packet);
        }
    }

    /** The animation {@code target} is playing via {@link #play(Player, String)}, or null. */
    public String playing(Player target) {
        Active a = active.get(target.getUniqueId());
        if (a == null) return null;
        if (a.expired()) {
            active.remove(target.getUniqueId());
            return null;
        }
        return a.animationId;
    }

    private Definition definition(String animationId) {
        Definition definition = definitions.get(animationId);
        if (definition == null) throw new IllegalArgumentException("unknown animation: " + animationId);
        return definition;
    }

    private static List<Player> viewers(Player target) {
        List<Player> viewers = new ArrayList<>(target.getTrackedBy());
        viewers.add(target);
        return viewers;
    }

    private void sendPlay(Player viewer, Player target, String animationId, double offsetSeconds) {
        if (!synced.contains(viewer.getUniqueId())) return;
        byte[] packet = new Packet().varInt(target.getEntityId()).string(animationId).floatValue((float) offsetSeconds).bytes();
        viewer.sendPluginMessage(plugin, PLAY_CHANNEL, packet);
    }

    /** Sends all definitions once the client listens on every channel (they arrive one register event each). */
    private void trySync(Player player) {
        if (!hasMod(player) || !synced.add(player.getUniqueId())) return;
        for (Map.Entry<String, Definition> entry : definitions.entrySet()) {
            player.sendPluginMessage(plugin, DEFINE_CHANNEL,
                    new Packet().string(entry.getKey()).string(entry.getValue().json).bytes());
        }
        // Catch the newly synced player up on animations already playing around them.
        for (Player target : Bukkit.getOnlinePlayers()) {
            if (target == player || target.getTrackedBy().contains(player)) catchUp(player, target);
        }
    }

    private void catchUp(Player viewer, Player target) {
        Active a = active.get(target.getUniqueId());
        if (a == null) return;
        if (a.expired()) {
            active.remove(target.getUniqueId());
            return;
        }
        sendPlay(viewer, target, a.animationId, a.elapsedSeconds());
    }

    private final class Events implements Listener {
        @EventHandler
        public void onRegister(PlayerRegisterChannelEvent event) {
            if (CHANNELS.contains(event.getChannel())) trySync(event.getPlayer());
        }

        @EventHandler(ignoreCancelled = true)
        public void onTrack(PlayerTrackEntityEvent event) {
            if (event.getEntity() instanceof Player target) catchUp(event.getPlayer(), target);
        }

        @EventHandler
        public void onQuit(PlayerQuitEvent event) {
            active.remove(event.getPlayer().getUniqueId());
            synced.remove(event.getPlayer().getUniqueId());
        }
    }

    private void loadPresets() {
        InputStream index = Brio.class.getResourceAsStream("/brio/animations/index.txt");
        if (index == null) throw new IllegalStateException("Brio presets missing from the jar (was it minimized?)");
        for (String name : read(index).split("\n")) {
            name = name.trim();
            if (name.isEmpty()) continue;
            InputStream in = Brio.class.getResourceAsStream("/brio/animations/" + name + ".json");
            if (in == null) throw new IllegalStateException("Brio preset missing: " + name);
            register(Presets.NAMESPACE + ":" + name, read(in));
        }
    }

    private static Definition validate(String id, String json) {
        try {
            JsonObject root = JsonParser.parseString(json).getAsJsonObject();
            double length = root.get("length").getAsDouble();
            if (!(length >= 0)) throw new IllegalArgumentException("length must be >= 0");
            String loop = root.has("loop") ? root.get("loop").getAsString().toLowerCase(Locale.ROOT) : "once";
            if (!Set.of("once", "loop", "hold").contains(loop)) throw new IllegalArgumentException("bad loop: " + loop);
            for (Map.Entry<String, JsonElement> bone : root.getAsJsonObject("bones").entrySet()) {
                if (!BONES.contains(bone.getKey())) throw new IllegalArgumentException("unknown bone: " + bone.getKey());
            }
            return new Definition(json, length, loop.equals("once"));
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("animation " + id + ": " + e.getMessage(), e);
        } catch (RuntimeException e) {
            throw new IllegalArgumentException("animation " + id + ": " + e, e);
        }
    }

    private static String read(InputStream in) {
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
            StringBuilder sb = new StringBuilder();
            char[] buffer = new char[8192];
            for (int n; (n = reader.read(buffer)) != -1; ) sb.append(buffer, 0, n);
            return sb.toString();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** Writes the same wire format as Minecraft's FriendlyByteBuf (VarInt, UTF-8 with VarInt length, big-endian float). */
    private static final class Packet {
        private final ByteArrayOutputStream out = new ByteArrayOutputStream();

        Packet varInt(int value) {
            while ((value & ~0x7F) != 0) {
                out.write((value & 0x7F) | 0x80);
                value >>>= 7;
            }
            out.write(value);
            return this;
        }

        Packet string(String value) {
            byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
            varInt(bytes.length);
            out.writeBytes(bytes);
            return this;
        }

        Packet floatValue(float value) {
            int bits = Float.floatToIntBits(value);
            out.write(bits >>> 24);
            out.write(bits >>> 16);
            out.write(bits >>> 8);
            out.write(bits);
            return this;
        }

        byte[] bytes() {
            return out.toByteArray();
        }
    }
}

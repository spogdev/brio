package dev.spog.brio;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.spog.brio.Animation.Bone;
import dev.spog.brio.Animation.Interp;
import dev.spog.brio.Animation.Keyframe;
import dev.spog.brio.Animation.Loop;
import dev.spog.brio.Animation.Track;

import java.util.Arrays;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.Locale;
import java.util.Map;

/** Parses the Brio animation JSON format (see README). Throws IllegalArgumentException on bad input. */
public final class AnimationParser {
    private static final String[] CHANNELS = {"rotation", "position", "scale"};

    private AnimationParser() {
    }

    public static Animation parse(String json) {
        try {
            JsonObject root = JsonParser.parseString(json).getAsJsonObject();
            float length = root.get("length").getAsFloat();
            if (!(length >= 0)) throw new IllegalArgumentException("length must be >= 0");
            Loop loop = enumOf(Loop.class, root, "loop", Loop.ONCE);
            boolean additive = root.has("mode") && root.get("mode").getAsString().equalsIgnoreCase("additive");
            float blend = root.has("blend") ? Math.max(0, root.get("blend").getAsFloat()) : 0;
            boolean attachToBody = root.has("attach_to_body") && root.get("attach_to_body").getAsBoolean();
            Animation.Walk walk = null;
            if (root.has("walk")) {
                JsonObject w = root.getAsJsonObject("walk");
                float time = w.has("time_multiplier") ? w.get("time_multiplier").getAsFloat() : 1;
                float speed = w.has("speed_multiplier") ? w.get("speed_multiplier").getAsFloat() : 1;
                if (!(time > 0 && speed > 0)) throw new IllegalArgumentException("walk multipliers must be > 0");
                if (!(length > 0)) throw new IllegalArgumentException("a walk animation needs a length > 0");
                walk = new Animation.Walk(time, speed);
            }

            EnumMap<Bone, Track[]> bones = new EnumMap<>(Bone.class);
            for (Map.Entry<String, JsonElement> bone : root.getAsJsonObject("bones").entrySet()) {
                Bone key = Bone.valueOf(bone.getKey().toUpperCase(Locale.ROOT));
                JsonObject channels = bone.getValue().getAsJsonObject();
                Track[] tracks = new Track[CHANNELS.length];
                for (int c = 0; c < CHANNELS.length; c++) {
                    if (channels.has(CHANNELS[c])) tracks[c] = track(channels.getAsJsonArray(CHANNELS[c]));
                }
                bones.put(key, tracks);
            }
            return new Animation(length, loop, additive, blend, attachToBody, walk, bones);
        } catch (IllegalArgumentException e) {
            throw e;
        } catch (RuntimeException e) {
            throw new IllegalArgumentException(e.toString(), e);
        }
    }

    private static Track track(JsonArray array) {
        if (array.isEmpty()) throw new IllegalArgumentException("empty keyframe list");
        Keyframe[] keyframes = new Keyframe[array.size()];
        for (int i = 0; i < keyframes.length; i++) {
            JsonObject k = array.get(i).getAsJsonObject();
            JsonArray v = k.getAsJsonArray("value");
            keyframes[i] = new Keyframe(k.get("time").getAsFloat(),
                    v.get(0).getAsFloat(), v.get(1).getAsFloat(), v.get(2).getAsFloat(),
                    enumOf(Interp.class, k, "interp", Interp.LINEAR));
        }
        Arrays.sort(keyframes, Comparator.comparingDouble(Keyframe::time));
        return new Track(keyframes);
    }

    private static <E extends Enum<E>> E enumOf(Class<E> type, JsonObject o, String key, E fallback) {
        return o.has(key) ? Enum.valueOf(type, o.get(key).getAsString().toUpperCase(Locale.ROOT)) : fallback;
    }
}

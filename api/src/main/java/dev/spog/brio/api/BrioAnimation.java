package dev.spog.brio.api;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import java.util.EnumMap;
import java.util.Locale;
import java.util.Map;

/**
 * Builds a custom animation in code. Rotations are degrees, positions are model pixels (added to the bone's
 * rest position; +y is down), scale is a multiplier. Same sign convention as vanilla Java models: an arm held
 * straight forward is rotation x = -90.
 *
 * <pre>{@code
 * brio.register("myplugin:wave", BrioAnimation.create(1.0f)
 *         .loop(BrioAnimation.Loop.LOOP)
 *         .rotation(Bone.RIGHT_ARM, 0.0f, 0, 0, 150)
 *         .rotation(Bone.RIGHT_ARM, 0.5f, 0, 0, 110, Interp.CATMULLROM)
 *         .rotation(Bone.RIGHT_ARM, 1.0f, 0, 0, 150, Interp.CATMULLROM));
 * }</pre>
 */
public final class BrioAnimation {
    public enum Bone { HEAD, BODY, RIGHT_ARM, LEFT_ARM, RIGHT_LEG, LEFT_LEG }

    /** ONCE ends after {@code length}; LOOP repeats; HOLD freezes on the last frame until stopped. */
    public enum Loop { ONCE, LOOP, HOLD }

    /** How motion arrives at a keyframe from the previous one (same as vanilla). */
    public enum Interp { LINEAR, CATMULLROM, STEP }

    private final float length;
    private Loop loop = Loop.ONCE;
    private boolean additive;
    private boolean attachToBody;
    private float blend;
    private float walkTime, walkSpeed;
    private final Map<Bone, JsonObject> bones = new EnumMap<>(Bone.class);

    private BrioAnimation(float length) {
        if (!(length >= 0)) throw new IllegalArgumentException("length must be >= 0");
        this.length = length;
    }

    /** @param lengthSeconds length of one play-through (one loop) in seconds */
    public static BrioAnimation create(float lengthSeconds) {
        return new BrioAnimation(lengthSeconds);
    }

    public BrioAnimation loop(Loop loop) {
        this.loop = loop;
        return this;
    }

    /** Add to the vanilla pose (walking, looking, swinging) instead of replacing it on animated bones. */
    public BrioAnimation additive() {
        this.additive = true;
        return this;
    }

    /** Make head and arms follow the body's motion, as they do on most mobs. */
    public BrioAnimation attachToBody() {
        this.attachToBody = true;
        return this;
    }

    /**
     * Make this a walk cycle, like a mob's walk animation: it advances as the player walks (faster when they
     * move faster), fades with their walking speed and only plays while they are on the ground.
     * The multipliers are the same as vanilla's {@code KeyframeAnimation#applyWalk}: the animation advances
     * {@code 0.2 * timeMultiplier} seconds per block walked, at strength
     * {@code min(1, walkSpeed * speedMultiplier)}. Copper golems use (2, 2.5); creakings use (1, 1).
     */
    public BrioAnimation walk(float timeMultiplier, float speedMultiplier) {
        if (!(timeMultiplier > 0 && speedMultiplier > 0)) throw new IllegalArgumentException("multipliers must be > 0");
        if (!(length > 0)) throw new IllegalArgumentException("a walk animation needs a length > 0");
        this.walkTime = timeMultiplier;
        this.walkSpeed = speedMultiplier;
        return this;
    }

    /** Seconds to fade in from (and, for {@link Loop#ONCE}, back out to) the vanilla pose. */
    public BrioAnimation blend(float seconds) {
        this.blend = seconds;
        return this;
    }

    public BrioAnimation rotation(Bone bone, float time, float x, float y, float z) {
        return rotation(bone, time, x, y, z, Interp.LINEAR);
    }

    public BrioAnimation rotation(Bone bone, float time, float x, float y, float z, Interp interp) {
        return keyframe(bone, "rotation", time, x, y, z, interp);
    }

    public BrioAnimation position(Bone bone, float time, float x, float y, float z) {
        return position(bone, time, x, y, z, Interp.LINEAR);
    }

    public BrioAnimation position(Bone bone, float time, float x, float y, float z, Interp interp) {
        return keyframe(bone, "position", time, x, y, z, interp);
    }

    public BrioAnimation scale(Bone bone, float time, float x, float y, float z) {
        return scale(bone, time, x, y, z, Interp.LINEAR);
    }

    public BrioAnimation scale(Bone bone, float time, float x, float y, float z, Interp interp) {
        return keyframe(bone, "scale", time, x, y, z, interp);
    }

    private BrioAnimation keyframe(Bone bone, String channel, float time, float x, float y, float z, Interp interp) {
        JsonObject channels = bones.computeIfAbsent(bone, b -> new JsonObject());
        if (!channels.has(channel)) channels.add(channel, new JsonArray());
        JsonArray value = new JsonArray();
        value.add(x);
        value.add(y);
        value.add(z);
        JsonObject keyframe = new JsonObject();
        keyframe.addProperty("time", time);
        keyframe.add("value", value);
        keyframe.addProperty("interp", interp.name().toLowerCase(Locale.ROOT));
        channels.getAsJsonArray(channel).add(keyframe);
        return this;
    }

    /** The animation in Brio JSON format. */
    public String toJson() {
        JsonObject root = new JsonObject();
        root.addProperty("length", length);
        root.addProperty("loop", loop.name().toLowerCase(Locale.ROOT));
        if (additive) root.addProperty("mode", "additive");
        if (attachToBody) root.addProperty("attach_to_body", true);
        if (blend > 0) root.addProperty("blend", blend);
        if (walkTime > 0) {
            JsonObject walk = new JsonObject();
            walk.addProperty("time_multiplier", walkTime);
            walk.addProperty("speed_multiplier", walkSpeed);
            root.add("walk", walk);
        }
        JsonObject bonesJson = new JsonObject();
        bones.forEach((bone, channels) -> bonesJson.add(bone.name().toLowerCase(Locale.ROOT), channels));
        root.add("bones", bonesJson);
        return root.toString();
    }
}

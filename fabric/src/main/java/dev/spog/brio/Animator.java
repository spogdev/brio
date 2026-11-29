package dev.spog.brio;

import dev.spog.brio.Animation.Bone;
import dev.spog.brio.Animation.Track;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.PartPose;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.world.entity.Entity;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/** Client-side animation state. Only touched on the client thread (packet handlers and rendering). */
public final class Animator {
    private static final float DEG = (float) (Math.PI / 180.0);
    private static final Map<String, Animation> DEFINITIONS = new HashMap<>();
    private static final Map<Integer, Active> ACTIVE = new HashMap<>();
    private static final Set<String> WARNED = new HashSet<>();

    private static final class Active {
        final Animation animation;
        final float offset;
        float startAge;
        /** Walk animations: how far the player counts as on the ground (fades out while airborne), and when. */
        float grounded = 1, groundedAge = Float.NaN;
        /** Walk animations: horizontal blocks walked since the animation started, and where from. */
        double walked, lastX = Double.NaN, lastZ;

        Active(Animation animation, float offset, float startAge) {
            this.animation = animation;
            this.offset = offset;
            this.startAge = startAge;
        }
    }

    private Animator() {
    }

    public static void define(String id, Animation animation) {
        DEFINITIONS.put(id, animation);
    }

    /** @param startAge the entity's tickCount now, or NaN if it is not loaded (it starts when first rendered). */
    public static void play(int entityId, String animationId, float offsetSeconds, float startAge) {
        Animation animation = DEFINITIONS.get(animationId);
        if (animation == null) {
            if (WARNED.add(animationId)) BrioClient.LOGGER.warn("Server played undefined animation {}", animationId);
            return;
        }
        ACTIVE.put(entityId, new Active(animation, Math.max(0, offsetSeconds), startAge));
    }

    public static void stop(int entityId) {
        ACTIVE.remove(entityId);
    }

    public static void reset() {
        DEFINITIONS.clear();
        ACTIVE.clear();
        WARNED.clear();
    }

    /** Fade time, in ticks, for a walk animation when the player leaves or lands on the ground. */
    private static final float GROUND_FADE_TICKS = 3;

    /** Called at the end of HumanoidModel#setupAnim, after vanilla has posed the model. */
    public static void apply(HumanoidModel<?> model, AvatarRenderState state) {
        int entityId = state.id;
        float ageInTicks = state.ageInTicks;
        Active active = ACTIVE.get(entityId);
        if (active == null) return;
        // NaN: first frame we see the entity. Younger than the start: the entity id was reused.
        if (Float.isNaN(active.startAge) || ageInTicks < active.startAge - 1) active.startAge = ageInTicks;

        Animation anim = active.animation;
        float elapsed = Math.max(0, (ageInTicks - active.startAge) / 20f + active.offset);
        float t;
        float weight = 1;
        if (anim.walk() != null) {
            // Like a mob's walk: time follows the distance walked, strength follows the walking speed.
            Animation.Walk walk = anim.walk();
            // Vanilla's walk position grows by up to 4 per block but is capped near walking pace, so sprinting
            // would barely speed it up. Count real distance at vanilla's walking scale instead.
            t = (float) ((walked(active, state) * 4 * 0.05 * walk.timeMultiplier()) % anim.length());
            if (t < 0) t += anim.length();
            weight = Math.min(1, state.walkAnimationSpeed * walk.speedMultiplier()) * grounded(active, state);
        } else {
            switch (anim.loop()) {
                case ONCE -> {
                    if (elapsed > anim.length()) {
                        ACTIVE.remove(entityId);
                        return;
                    }
                    t = elapsed;
                }
                case LOOP -> t = anim.length() > 0 ? elapsed % anim.length() : 0;
                default -> t = Math.min(elapsed, anim.length());
            }
        }

        if (anim.blend() > 0) {
            weight *= Math.min(1, elapsed / anim.blend());
            if (anim.walk() == null && anim.loop() == Animation.Loop.ONCE) {
                weight = Math.min(weight, (anim.length() - t) / anim.blend());
            }
        }
        if (weight <= 0) return;

        PartPose bodyVanilla = model.body.storePose();
        for (Map.Entry<Bone, Track[]> entry : anim.bones().entrySet()) {
            pose(part(model, entry.getKey()), entry.getValue(), t, weight, anim.additive());
        }
        Track[] body = anim.bones().get(Bone.BODY);
        if (body != null) {
            Track pos = body[Animation.POSITION];
            Vector3f moved = pos == null ? new Vector3f()
                    : new Vector3f(pos.sample(t, 0), pos.sample(t, 1), pos.sample(t, 2)).mul(weight);
            keepHipsAttached(model, bodyVanilla, moved, anim.attachToBody());
        }
    }

    /** More than this many blocks between two frames is a teleport, not walking. */
    private static final double MAX_STEP = 2;

    private static double walked(Active active, AvatarRenderState state) {
        if (!Double.isNaN(active.lastX)) {
            double step = Math.hypot(state.x - active.lastX, state.z - active.lastZ);
            if (step < MAX_STEP) active.walked += step;
        }
        active.lastX = state.x;
        active.lastZ = state.z;
        return active.walked;
    }

    /** 1 on the ground, 0 in the air, swimming, gliding or riding, with a short fade between them. */
    private static float grounded(Active active, AvatarRenderState state) {
        Minecraft mc = Minecraft.getInstance();
        Entity entity = mc.level == null ? null : mc.level.getEntity(state.id);
        boolean onGround = entity != null && entity.onGround()
                && !state.isPassenger && !state.isFallFlying && !state.isVisuallySwimming;
        float dt = Float.isNaN(active.groundedAge) ? GROUND_FADE_TICKS : Math.max(0, state.ageInTicks - active.groundedAge);
        active.groundedAge = state.ageInTicks;
        float step = dt / GROUND_FADE_TICKS;
        active.grounded = onGround ? Math.min(1, active.grounded + step) : Math.max(0, active.grounded - step);
        return active.grounded;
    }

    /** The bottom of the player's body, relative to the body pivot (the neck). */
    private static final Vector3f HIP = new Vector3f(0, 12, 0);

    /**
     * The body pivots at the neck, so leaning it swings the hips away from the legs. This moves the body so its
     * hips stay where vanilla put them (plus any animated body position), as if it pivoted at the hips.
     * The head and arms then follow the neck: fully as children of the body with {@code attachToBody},
     * otherwise by position only, so they stay joined at the neck and shoulders.
     */
    private static void keepHipsAttached(HumanoidModel<?> model, PartPose vanilla, Vector3f moved, boolean attach) {
        ModelPart body = model.body;
        Vector3f vanillaHip = HIP.rotate(new Quaternionf().rotationZYX(vanilla.zRot(), vanilla.yRot(), vanilla.xRot()),
                new Vector3f()).add(vanilla.x(), vanilla.y(), vanilla.z()).add(moved);
        Vector3f hip = HIP.rotate(new Quaternionf().rotationZYX(body.zRot, body.yRot, body.xRot), new Vector3f())
                .add(body.x, body.y, body.z);
        Vector3f shift = vanillaHip.sub(hip);
        body.x += shift.x;
        body.y += shift.y;
        body.z += shift.z;
        if (attach) {
            attachToBody(body, model.head);
            attachToBody(body, model.rightArm);
            attachToBody(body, model.leftArm);
        } else {
            // How far the neck moved, apart from the animated body position (head and arms animate their own).
            Vector3f neck = new Vector3f(body.x - vanilla.x(), body.y - vanilla.y(), body.z - vanilla.z()).sub(moved);
            for (ModelPart child : new ModelPart[]{model.head, model.rightArm, model.leftArm}) {
                child.x += neck.x;
                child.y += neck.y;
                child.z += neck.z;
            }
        }
    }

    /**
     * Player parts are all children of the model root, so moving the body leaves head and arms behind. This
     * re-poses {@code child} as if it were a child of the body: its offset from the body's rest pivot is carried
     * by the body's current position and rotation (ModelPart rotates in ZYX order).
     */
    private static void attachToBody(ModelPart body, ModelPart child) {
        PartPose rest = body.getInitialPose();
        Quaternionf bodyRot = new Quaternionf().rotationZYX(body.zRot, body.yRot, body.xRot);
        Vector3f pivot = new Vector3f(child.x - rest.x(), child.y - rest.y(), child.z - rest.z())
                .rotate(bodyRot)
                .add(body.x, body.y, body.z);
        Vector3f euler = bodyRot.mul(new Quaternionf().rotationZYX(child.zRot, child.yRot, child.xRot))
                .getEulerAnglesZYX(new Vector3f());
        child.x = pivot.x;
        child.y = pivot.y;
        child.z = pivot.z;
        child.xRot = euler.x;
        child.yRot = euler.y;
        child.zRot = euler.z;
    }

    private static ModelPart part(HumanoidModel<?> model, Bone bone) {
        return switch (bone) {
            case HEAD -> model.head;
            case BODY -> model.body;
            case RIGHT_ARM -> model.rightArm;
            case LEFT_ARM -> model.leftArm;
            case RIGHT_LEG -> model.rightLeg;
            case LEFT_LEG -> model.leftLeg;
        };
    }

    private static void pose(ModelPart part, Track[] tracks, float t, float w, boolean additive) {
        float vxRot = part.xRot, vyRot = part.yRot, vzRot = part.zRot;
        float vx = part.x, vy = part.y, vz = part.z;
        float vxs = part.xScale, vys = part.yScale, vzs = part.zScale;
        if (!additive) part.resetPose();
        // Base pose: what vanilla posed (additive) or the model's rest pose (override).
        float xRot = part.xRot, yRot = part.yRot, zRot = part.zRot;
        float x = part.x, y = part.y, z = part.z;
        float xs = part.xScale, ys = part.yScale, zs = part.zScale;

        Track rot = tracks[Animation.ROTATION], pos = tracks[Animation.POSITION], scale = tracks[Animation.SCALE];
        if (rot != null) {
            xRot += rot.sample(t, 0) * DEG;
            yRot += rot.sample(t, 1) * DEG;
            zRot += rot.sample(t, 2) * DEG;
        }
        if (pos != null) {
            x += pos.sample(t, 0);
            y += pos.sample(t, 1);
            z += pos.sample(t, 2);
        }
        if (scale != null) {
            xs *= scale.sample(t, 0);
            ys *= scale.sample(t, 1);
            zs *= scale.sample(t, 2);
        }
        // Blend from the vanilla pose towards the animated pose.
        part.xRot = vxRot + (xRot - vxRot) * w;
        part.yRot = vyRot + (yRot - vyRot) * w;
        part.zRot = vzRot + (zRot - vzRot) * w;
        part.x = vx + (x - vx) * w;
        part.y = vy + (y - vy) * w;
        part.z = vz + (z - vz) * w;
        part.xScale = vxs + (xs - vxs) * w;
        part.yScale = vys + (ys - vys) * w;
        part.zScale = vzs + (zs - vzs) * w;
    }
}

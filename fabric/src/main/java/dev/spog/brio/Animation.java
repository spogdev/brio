package dev.spog.brio;

import java.util.EnumMap;

/**
 * A parsed animation. Rotations are degrees, positions are model pixels, scale is a multiplier.
 *
 * @param attachToBody head and arms follow the body's animated motion, like on mobs where they are children of the body
 * @param walk          if set, the animation is a walk cycle driven by the player's walking, not by time
 */
public record Animation(float length, Loop loop, boolean additive, float blend, boolean attachToBody, Walk walk,
                        EnumMap<Bone, Track[]> bones) {
    public static final int ROTATION = 0;
    public static final int POSITION = 1;
    public static final int SCALE = 2;

    public enum Loop { ONCE, LOOP, HOLD }

    public enum Bone { HEAD, BODY, RIGHT_ARM, LEFT_ARM, RIGHT_LEG, LEFT_LEG }

    public enum Interp { LINEAR, CATMULLROM, STEP }

    /**
     * Vanilla's KeyframeAnimation#applyWalk: the animation advances {@code 0.2 * timeMultiplier} seconds per block
     * walked (vanilla's walk distance is 4 per block) and plays at strength {@code min(1, walkSpeed * speedMultiplier)}.
     */
    public record Walk(float timeMultiplier, float speedMultiplier) {
    }

    public record Keyframe(float time, float x, float y, float z, Interp interp) {
        float get(int axis) {
            return axis == 0 ? x : axis == 1 ? y : z;
        }
    }

    /** Keyframes sorted by time. As in vanilla, a keyframe's interpolation controls the motion arriving at it. */
    public record Track(Keyframe[] keyframes) {
        public float sample(float t, int axis) {
            Keyframe[] k = keyframes;
            int last = k.length - 1;
            if (t <= k[0].time) return k[0].get(axis);
            if (t >= k[last].time) return k[last].get(axis);
            int i = 0;
            while (k[i + 1].time <= t) i++;
            Keyframe a = k[i];
            Keyframe b = k[i + 1];
            float alpha = (t - a.time) / (b.time - a.time);
            return switch (b.interp) {
                case STEP -> a.get(axis);
                case LINEAR -> a.get(axis) + (b.get(axis) - a.get(axis)) * alpha;
                case CATMULLROM -> catmullRom(alpha,
                        k[Math.max(i - 1, 0)].get(axis), a.get(axis), b.get(axis), k[Math.min(i + 2, last)].get(axis));
            };
        }

        private static float catmullRom(float a, float p0, float p1, float p2, float p3) {
            return 0.5f * (2 * p1 + (p2 - p0) * a + (2 * p0 - 5 * p1 + 4 * p2 - p3) * a * a
                    + (3 * p1 - p0 - 3 * p2 + p3) * a * a * a);
        }
    }
}

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.List;
import java.util.Map;

import net.minecraft.client.animation.AnimationChannel;
import net.minecraft.client.animation.AnimationDefinition;
import net.minecraft.client.animation.Keyframe;
import org.joml.Vector3fc;

/** Dumps vanilla AnimationDefinition constants as Brio JSON (rotation degrees, position pixels, scale multiplier). */
public class DumpVanilla {
    public static void main(String[] args) throws Exception {
        for (String cls : args) {
            Class<?> c = Class.forName("net.minecraft.client.animation.definitions." + cls);
            for (Field f : c.getFields()) {
                if (!Modifier.isStatic(f.getModifiers()) || f.getType() != AnimationDefinition.class) continue;
                AnimationDefinition def = (AnimationDefinition) f.get(null);
                StringBuilder sb = new StringBuilder();
                sb.append("{\"length\":").append(def.lengthInSeconds())
                        .append(",\"loop\":\"").append(def.looping() ? "loop" : "once").append("\",\"bones\":{");
                boolean firstBone = true;
                for (Map.Entry<String, List<AnimationChannel>> bone : def.boneAnimations().entrySet()) {
                    sb.append(firstBone ? "" : ",").append('"').append(bone.getKey()).append("\":{");
                    firstBone = false;
                    boolean firstCh = true;
                    for (AnimationChannel ch : bone.getValue()) {
                        String target = ch.target() == AnimationChannel.Targets.ROTATION ? "rotation"
                                : ch.target() == AnimationChannel.Targets.POSITION ? "position" : "scale";
                        sb.append(firstCh ? "" : ",").append('"').append(target).append("\":[");
                        firstCh = false;
                        boolean firstK = true;
                        for (Keyframe k : ch.keyframes()) {
                            String interp = k.interpolation() == AnimationChannel.Interpolations.CATMULLROM ? "catmullrom" : "linear";
                            sb.append(firstK ? "" : ",").append(key(k.timestamp(), k.preTarget(), target, interp));
                            firstK = false;
                            if (!k.preTarget().equals(k.postTarget())) {
                                sb.append(',').append(key(k.timestamp(), k.postTarget(), target, "step"));
                            }
                        }
                        sb.append(']');
                    }
                    sb.append('}');
                }
                sb.append("}}");
                System.out.println(cls + "." + f.getName() + "\t" + sb);
            }
        }
    }

    private static String key(float t, Vector3fc v, String target, String interp) {
        double m = target.equals("rotation") ? 180 / Math.PI : 1;
        double add = target.equals("scale") ? 1 : 0;
        return String.format(java.util.Locale.ROOT, "{\"time\":%s,\"value\":[%s,%s,%s],\"interp\":\"%s\"}",
                r(t), r(v.x() * m + add), r(v.y() * m + add), r(v.z() * m + add), interp);
    }

    private static String r(double d) {
        double x = Math.round(d * 1000) / 1000.0;
        return x == Math.rint(x) ? String.valueOf((long) x) : String.valueOf(x);
    }
}

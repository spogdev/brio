"""Generates the built-in Brio presets into api/src/main/resources/brio/animations.

Two sources:
  * vanilla keyframe animations (copper golem, warden, creaking), dumped by DumpVanilla.java into vanilla-26.3.tsv
  * procedural mob poses (evoker, zombie, piglin, ...), sampled here from the formulas in the vanilla models

Run from the repo root:  python tools/gen_presets.py
"""
import json
import math
import os

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
OUT = os.path.join(ROOT, "api", "src", "main", "resources", "brio", "animations")
if os.name == "nt":  # allow paths over 260 characters
    OUT = "\\\\?\\" + OUT
DEG = 180 / math.pi
PLAYER_BONES = {"head", "body", "right_arm", "left_arm", "right_leg", "left_leg"}

# vanilla constant -> (preset name, bone renames)
VANILLA = {
    "CopperGolemAnimation.COPPER_GOLEM_WALK": "copper_golem_walk",
    "CopperGolemAnimation.COPPER_GOLEM_WALK_ITEM": "copper_golem_walk_item",
    "CopperGolemAnimation.COPPER_GOLEM_IDLE": "copper_golem_idle",
    "CopperGolemAnimation.COPPER_GOLEM_CHEST_INTERACTION_NOITEM_GET": "copper_golem_chest_get_item",
    "CopperGolemAnimation.COPPER_GOLEM_CHEST_INTERACTION_NOITEM_NOGET": "copper_golem_chest_get_nothing",
    "CopperGolemAnimation.COPPER_GOLEM_CHEST_INTERACTION_ITEM_DROP": "copper_golem_chest_drop_item",
    "CopperGolemAnimation.COPPER_GOLEM_CHEST_INTERACTION_ITEM_NODROP": "copper_golem_chest_keep_item",
    "WardenAnimation.WARDEN_EMERGE": "warden_emerge",
    "WardenAnimation.WARDEN_DIG": "warden_dig",
    "WardenAnimation.WARDEN_ROAR": "warden_roar",
    "WardenAnimation.WARDEN_SNIFF": "warden_sniff",
    "WardenAnimation.WARDEN_ATTACK": "warden_attack",
    "WardenAnimation.WARDEN_SONIC_BOOM": "warden_sonic_boom",
    "CreakingAnimation.CREAKING_WALK": "creaking_walk",
    "CreakingAnimation.CREAKING_ATTACK": "creaking_attack",
    "CreakingAnimation.CREAKING_INVULNERABLE": "creaking_invulnerable",
    "CreakingAnimation.CREAKING_DEATH": "creaking_death",
}
RENAME = {"upper_body": "body"}
# Walk cycles: vanilla applyWalk(timeMultiplier, speedMultiplier) from each mob model's setupAnim.
WALKS = {
    "copper_golem_walk": (2.0, 2.5),
    "copper_golem_walk_item": (2.0, 2.5),
    "creaking_walk": (1.0, 1.0),
}


def r(x):
    x = round(x, 3)
    return int(x) if x == int(x) else x


def sampled(length, loop, fn, steps, blend=0.15, interp="catmullrom", **extra):
    """fn(ticks) -> {bone: {channel: (x, y, z)}}; sampled at `steps` points across the animation."""
    frames = []
    for i in range(steps + 1):
        t = length * i / steps
        frames.append((t, fn(t * 20)))
    bones = {}
    for t, pose in frames:
        for bone, channels in pose.items():
            for channel, value in channels.items():
                bones.setdefault(bone, {}).setdefault(channel, []).append(
                    {"time": r(t), "value": [r(v) for v in value], "interp": interp})
    return dict(length=r(length), loop=loop, blend=blend, **extra, bones=bones)


def static(pose, blend=0.2):
    """A pose that is held until stopped."""
    bones = {b: {c: [{"time": 0, "value": [r(v) for v in val]}] for c, val in ch.items()} for b, ch in pose.items()}
    return dict(length=0, loop="hold", blend=blend, bones=bones)


def triangle_wave(f, period):
    return (abs(f % period - period * 0.5) - period * 0.25) / (period * 0.25)


SPELL_PERIOD = 2 * math.pi / 0.6662 / 20  # seconds, IllagerModel cos(ageInTicks * 0.6662)


def evoker_spellcast(age):
    x = math.cos(age * 0.6662) * 0.25 * DEG
    return {"right_arm": {"rotation": (x, 0, 135)}, "left_arm": {"rotation": (x, 0, -135)}}


def illager_celebrate(age):
    x = math.cos(age * 0.6662) * 0.05 * DEG
    return {"right_arm": {"rotation": (x, 0, 2.670354 * DEG)}, "left_arm": {"rotation": (x, 0, -135)}}


def iron_golem_attack(age):
    # IronGolemModel: arms.xRot = -2 + 1.5 * triangleWave(attackTicks - partialTick, 10); attackTicks counts 10 -> 0
    x = (-2 + 1.5 * triangle_wave(10 - age, 10)) * DEG
    return {"right_arm": {"rotation": (x, 0, 0)}, "left_arm": {"rotation": (x, 0, 0)}}


ZOMBIE_PERIOD = 2 * math.pi / 0.09 / 20


def zombie(aggressive):
    base = -math.pi / (1.5 if aggressive else 2.25)

    def pose(age):
        # AnimationUtils.animateZombieArms + bobArms, with the x bob folded onto the same loop
        z = (math.cos(age * 0.09) * 0.05 + 0.05) * DEG
        x = math.sin(2 * math.pi * age / (ZOMBIE_PERIOD * 20)) * 0.05 * DEG
        return {"right_arm": {"rotation": (base * DEG + x, -9, z)},
                "left_arm": {"rotation": (base * DEG - x, 9, -z)}}
    return pose


PIGLIN_DANCE_PERIOD = 2 * math.pi / (10 / 60) / 20


def piglin_dance(age):
    f = age / 60
    fast = math.sin(f * 40)
    arm_z = 70 + math.cos(f * 40) * 10
    return {"head": {"position": (math.sin(f * 10), fast + 0.4, 0)},
            "body": {"position": (0, fast * 0.35, 0)},
            "right_arm": {"rotation": (0, 0, arm_z), "position": (0, fast * 0.5 - 0.5, 0)},
            "left_arm": {"rotation": (0, 0, -arm_z), "position": (0, fast * 0.5 - 0.5, 0)}}


WARDEN_IDLE_PERIOD = 2 * math.pi / 0.1 / 20  # seconds, WardenModel.animateIdlePose cos/sin(ageInTicks * 0.1)
# Vanilla drives the walk by distance walked. Pick a walking pace that fits exactly 3 steps per idle-sway cycle.
WARDEN_WALK_RATE = 2 * math.pi * 3 / (WARDEN_IDLE_PERIOD * 20) / 0.8662  # walkAnimationPos per tick


def warden_walk(age):
    # WardenModel.animateWalk (walkAnimationSpeed high enough that both amplitudes are at their caps) + animateIdlePose
    f, f4 = 0.5, 0.35
    w = WARDEN_WALK_RATE * age * 0.8662
    i = age * 0.1
    return {"head": {"rotation": ((1.2 * math.cos(w + math.pi / 2) * f4 + 0.06 * math.sin(i)) * DEG, 0,
                                  (0.3 * math.sin(w) * f + 0.06 * math.cos(i)) * DEG)},
            "body": {"rotation": ((math.cos(w) * f4 + 0.025 * math.cos(i)) * DEG, 0,
                                  (0.1 * math.sin(w) * f + 0.025 * math.sin(i)) * DEG)},
            "left_leg": {"rotation": (math.cos(w) * f * DEG, 0, 0)},
            "right_leg": {"rotation": (math.cos(w + math.pi) * f * DEG, 0, 0)},
            "left_arm": {"rotation": (-0.8 * math.cos(w) * f * DEG, 0, 0)},
            "right_arm": {"rotation": (-0.8 * math.sin(w) * f * DEG, 0, 0)}}


def villager_no(age):
    return {"head": {"rotation": (0.4 * DEG, 0, 0.3 * math.sin(0.45 * age) * DEG)}}


PROCEDURAL = {
    "evoker_spellcast": sampled(SPELL_PERIOD, "loop", evoker_spellcast, 8),
    "illager_celebrate": sampled(SPELL_PERIOD, "loop", illager_celebrate, 8),
    "iron_golem_attack": sampled(0.5, "once", iron_golem_attack, 4, blend=0.05, interp="linear"),
    "iron_golem_offer_flower": static({"right_arm": {"rotation": (-0.8 * DEG, 0, 0)}}),
    "zombie_arms": sampled(ZOMBIE_PERIOD, "loop", zombie(False), 16),
    "zombie_arms_aggressive": sampled(ZOMBIE_PERIOD, "loop", zombie(True), 16),
    "piglin_admire": static({"head": {"rotation": (0.5 * DEG, 0, 0)},
                             "left_arm": {"rotation": (-0.9 * DEG, 0.5 * DEG, 0)}}),
    "piglin_dance": sampled(PIGLIN_DANCE_PERIOD, "loop", piglin_dance, 48),
    "villager_no": sampled(2.0, "once", villager_no, 40, blend=0.1),
    # Vanilla: phase = walkAnimationPos * 0.8662 = WARDEN_WALK_RATE * age * 0.8662, so walk distance maps to
    # time = walkAnimationPos / (20 * WARDEN_WALK_RATE) = walkAnimationPos * 0.05 * (1 / WARDEN_WALK_RATE).
    # The leg swing is at full strength from walkAnimationSpeed 1/6 and the body sway from 0.35: use 3.
    "warden_walk": sampled(WARDEN_IDLE_PERIOD, "loop", warden_walk, 60, attach_to_body=True,
                           walk={"time_multiplier": r(1 / WARDEN_WALK_RATE), "speed_multiplier": 3}),
    "enderman_carry": static({"right_arm": {"rotation": (-0.5 * DEG, 0, 0.05 * DEG)},
                              "left_arm": {"rotation": (-0.5 * DEG, 0, -0.05 * DEG)}}),
}


def vanilla_presets():
    out = {}
    with open(os.path.join(ROOT, "tools", "vanilla-26.3.tsv"), encoding="utf-8") as f:
        for line in f:
            key, data = line.rstrip("\n").split("\t")
            if key not in VANILLA:
                continue
            anim = json.loads(data)
            bones = {}
            for bone, channels in anim["bones"].items():
                bone = RENAME.get(bone, bone)
                if bone in PLAYER_BONES:
                    bones[bone] = channels
            name = VANILLA[key]
            extra = {}
            if name in WALKS:
                extra["walk"] = {"time_multiplier": WALKS[name][0], "speed_multiplier": WALKS[name][1]}
            out[name] = dict(length=anim["length"], loop=anim["loop"],
                             blend=0.15 if anim["loop"] == "loop" else 0.1,
                             attach_to_body=True, **extra, bones=bones)
    missing = set(VANILLA.values()) - set(out)
    if missing:
        raise SystemExit(f"missing from dump: {sorted(missing)}")
    return out


def main():
    presets = {**vanilla_presets(), **PROCEDURAL}
    os.makedirs(OUT, exist_ok=True)
    for old in os.listdir(OUT):
        os.remove(os.path.join(OUT, old))
    for name, anim in sorted(presets.items()):
        with open(os.path.join(OUT, name + ".json"), "w", encoding="utf-8", newline="\n") as f:
            json.dump(anim, f, separators=(",", ":"))
    with open(os.path.join(OUT, "index.txt"), "w", encoding="utf-8", newline="\n") as f:
        f.write("\n".join(sorted(presets)) + "\n")
    write_constants(presets)
    print(f"wrote {len(presets)} presets to {OUT}")


def write_constants(presets):
    path = os.path.join(ROOT, "api", "src", "main", "java", "dev", "spog", "brio", "api", "Presets.java")
    if os.name == "nt":
        path = "\\\\?\\" + path
    lines = [
        "package dev.spog.brio.api;",
        "",
        "/** Ids of the built-in animations. Generated by tools/gen_presets.py; do not edit. */",
        "public final class Presets {",
        '    public static final String NAMESPACE = "brio";',
        "",
    ]
    for name in sorted(presets):
        anim = presets[name]
        lines.append(f"    /** {anim['loop']}, {anim['length']}s */")
        lines.append(f'    public static final String {name.upper()} = "brio:{name}";')
    lines += ["", "    private Presets() {", "    }", "}", ""]
    with open(path, "w", encoding="utf-8", newline="\n") as f:
        f.write("\n".join(lines))


if __name__ == "__main__":
    main()

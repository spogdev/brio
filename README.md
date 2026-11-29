# Brio

Brio lets a Paper server play mob animations (evoker spellcasting, copper golem chest sorting, warden roar, …)
and custom keyframe animations on players. It has two parts:

- **Brio API**: a small library you shade into any Paper plugin. It sends the animations to players.
- **Brio mod**: a client-side Fabric mod that plays them. Players without it see nothing, and nothing breaks.

## Branches

Each branch builds one client jar. Versions share a branch when one jar runs on all of them.

| Branch    | Minecraft             | Java | Jar                             |
|-----------|-----------------------|------|---------------------------------|
| `26.x`    | 26.1, 26.1.1, 26.1.2, 26.2, 26.3 | 25 | `brio-fabric-26.x-<version>.jar` |
| `1.21.11` | 1.21.11               | 21   | `brio-fabric-1.21.11-<version>.jar` |
| `main`    | API only (no mod)     | 21   | `brio-api-<version>.jar`        |

The API is the same on every branch and works with any of these client versions.

Why two client jars: 26.1 and later are unobfuscated. The 26.x jar uses no API that changed between 26.1 and 26.3,
and its source compiles against each of those versions. 1.21.11 is obfuscated and needs a separately remapped jar.

## Building

```powershell
./gradlew build
```

Results:

- `fabric/build/libs/brio-fabric-*.jar`: the client mod (on a version branch)
- `api/build/libs/brio-api-*.jar`: the API

Gradle downloads the JDK it needs (21 or 25) if you don't have it installed.

To publish the API to repo.spog.dev, run `./gradlew :api:publish`. It reads the `spog-repo` login from
`~/.m2/settings.xml`, or else the `spogRepoUsername`/`spogRepoPassword` Gradle properties or the
`SPOG_REPO_USERNAME`/`SPOG_REPO_PASSWORD` environment variables.

## Installing the mod

Put the Brio jar and [Fabric API](https://modrinth.com/mod/fabric-api) in `.minecraft/mods`. You don't install
anything on the server except your plugin.

## Using the API in a plugin

The API is a small library that you shade (bundle) into your own Paper plugin. There is no separate Brio
plugin to install on the server. It needs Paper 1.21.11 or newer and Java 21.

### 1. Add the dependency

The API is published to `https://repo.spog.dev/releases` as `dev.spog:brio-api`.

Relocate it when you shade it. Then two plugins that bundle different Brio versions can't clash.

**Gradle (Kotlin DSL)** with the [Shadow](https://gradleup.com/shadow/) plugin:

```kotlin
plugins {
    java
    id("com.gradleup.shadow") version "9.2.2"
}

repositories {
    mavenCentral()
    maven("https://repo.papermc.io/repository/maven-public/")
    maven("https://repo.spog.dev/releases")
}

dependencies {
    compileOnly("io.papermc.paper:paper-api:1.21.11-R0.1-SNAPSHOT")
    implementation("dev.spog:brio-api:1.1.0")
}

tasks.shadowJar {
    relocate("dev.spog.brio.api", "com.example.myplugin.libs.brio")
}
```

**Gradle (Groovy DSL)**:

```groovy
plugins {
    id 'java'
    id 'com.gradleup.shadow' version '9.2.2'
}

repositories {
    mavenCentral()
    maven { url = 'https://repo.papermc.io/repository/maven-public/' }
    maven { url = 'https://repo.spog.dev/releases' }
}

dependencies {
    compileOnly 'io.papermc.paper:paper-api:1.21.11-R0.1-SNAPSHOT'
    implementation 'dev.spog:brio-api:1.1.0'
}

shadowJar {
    relocate 'dev.spog.brio.api', 'com.example.myplugin.libs.brio'
}
```

Build with `./gradlew shadowJar` and put the `-all` jar from `build/libs` on your server.

**Maven**:

```xml
<repositories>
    <repository>
        <id>spog-repo</id>
        <url>https://repo.spog.dev/releases</url>
    </repository>
</repositories>

<dependencies>
    <dependency>
        <groupId>dev.spog</groupId>
        <artifactId>brio-api</artifactId>
        <version>1.1.0</version>
    </dependency>
</dependencies>

<build>
    <plugins>
        <plugin>
            <groupId>org.apache.maven.plugins</groupId>
            <artifactId>maven-shade-plugin</artifactId>
            <version>3.6.0</version>
            <executions>
                <execution>
                    <phase>package</phase>
                    <goals><goal>shade</goal></goals>
                    <configuration>
                        <relocations>
                            <relocation>
                                <pattern>dev.spog.brio.api</pattern>
                                <shadedPattern>com.example.myplugin.libs.brio</shadedPattern>
                            </relocation>
                        </relocations>
                    </configuration>
                </execution>
            </executions>
        </plugin>
    </plugins>
</build>
```

Replace `com.example.myplugin` with your plugin's own package.

### 2. Create Brio when your plugin enables

```java
import dev.spog.brio.api.Brio;
import dev.spog.brio.api.Presets;

public final class MyPlugin extends JavaPlugin {
    private Brio brio;

    @Override
    public void onEnable() {
        brio = Brio.create(this);   // registers the channels and listeners, and loads the built-in presets
    }
}
```

Call `Brio.create` once, in `onEnable`. Keep the instance and use it for everything else. Call all Brio
methods on the main server thread.

### 3. Play animations

```java
brio.play(player, Presets.EVOKER_SPELLCAST);   // the player and everyone who can see them
brio.play(player, "brio:warden_roar");         // same thing, by id
brio.stop(player);                             // back to normal
```

`play` replaces whatever the player was playing. `once` animations end by themselves. `loop` and `hold`
animations run until you call `stop` or play something else. Players who come into view later join in at the
right point in the animation.

To show an animation to some players only, pass the viewers. This is not remembered, so players who come into
view later don't see it:

```java
brio.play(player, Presets.VILLAGER_NO, List.of(player));   // only the player sees their own head shake
```

### 4. Add your own animations

Build one in code:

```java
import dev.spog.brio.api.BrioAnimation;
import dev.spog.brio.api.BrioAnimation.Bone;
import dev.spog.brio.api.BrioAnimation.Interp;

brio.register("myplugin:wave", BrioAnimation.create(1.0f)        // 1 second long
        .loop(BrioAnimation.Loop.LOOP)
        .blend(0.15f)                                            // fade in over 0.15 s
        .rotation(Bone.RIGHT_ARM, 0.0f, 0, 0, 150, Interp.CATMULLROM)
        .rotation(Bone.RIGHT_ARM, 0.5f, 0, 0, 110, Interp.CATMULLROM)
        .rotation(Bone.RIGHT_ARM, 1.0f, 0, 0, 150, Interp.CATMULLROM));

brio.play(player, "myplugin:wave");
```

A walk cycle follows the player's movement instead of the clock. It speeds up when they run, rests when they
stand still, and pauses while they're in the air:

```java
brio.register("myplugin:march", BrioAnimation.create(1.0f)
        .loop(BrioAnimation.Loop.LOOP)
        .walk(2, 2.5f)                                           // see `walk` in the JSON format
        .rotation(Bone.RIGHT_ARM, 0.0f, -40, 0, 0, Interp.CATMULLROM)
        .rotation(Bone.RIGHT_ARM, 0.5f, 40, 0, 0, Interp.CATMULLROM)
        .rotation(Bone.RIGHT_ARM, 1.0f, -40, 0, 0, Interp.CATMULLROM));
```

The built-in `copper_golem_walk`, `copper_golem_walk_item`, `creaking_walk` and `warden_walk` are walk cycles.

Or write it as JSON (format below). Put the JSON in `src/main/resources` and load it:

```java
brio.registerResource("myplugin:bow", "animations/bow.json");   // src/main/resources/animations/bow.json
brio.register("myplugin:spin", jsonString);                     // or from any string
```

Use your own namespace for ids (`myplugin:...`). `brio:` is for the built-in presets. Registering an id again
replaces the animation, including for players who are already online.

### 5. Players install the mod

Animations only show for players who run the Brio Fabric mod (see [Installing the mod](#installing-the-mod)).
Players without it see nothing, and nothing breaks for them. Use `brio.hasMod(player)` to check, for example
to tell players they are missing out. It returns `false` for a moment right after a player joins, while their
client is still registering the channels.

### API reference

| Method | What it does |
|---|---|
| `Brio.create(plugin)` | Call once in `onEnable`. Registers the channels and listeners, and loads the presets. |
| `register(id, json)` / `register(id, BrioAnimation)` / `registerResource(id, path)` | Adds or replaces an animation and sends it to players who already have the mod. |
| `isRegistered(id)` / `animations()` | Whether an id is registered / all registered ids. |
| `play(target, id)` | Plays on `target` for the target and everyone tracking them. Players who come into view later join in at the right point. Replaces the target's current animation. |
| `play(target, id, viewers)` | Plays for those viewers only. This is not remembered, so late viewers don't see it. |
| `stop(target)` | Stops the target's animation for everyone. |
| `playing(target)` | The animation started with `play(target, id)`, or `null`. |
| `hasMod(player)` | Whether the player runs the Brio mod. |

### Built-in presets

Constants are in `Presets`. All ids start with `brio:`.

| Source | Presets |
|---|---|
| Copper golem (vanilla keyframes) | `copper_golem_walk`, `copper_golem_walk_item`, `copper_golem_idle`, `copper_golem_chest_get_item`, `copper_golem_chest_get_nothing`, `copper_golem_chest_drop_item`, `copper_golem_chest_keep_item` |
| Warden (vanilla keyframes) | `warden_emerge`, `warden_dig`, `warden_roar`, `warden_sniff`, `warden_attack`, `warden_sonic_boom` |
| Creaking (vanilla keyframes) | `creaking_walk`, `creaking_attack`, `creaking_invulnerable`, `creaking_death` |
| Procedural mob poses | `evoker_spellcast`, `illager_celebrate`, `iron_golem_attack`, `iron_golem_offer_flower`, `zombie_arms`, `zombie_arms_aggressive`, `piglin_admire`, `piglin_dance`, `villager_no`, `enderman_carry`, `warden_walk` |

The keyframe presets are exported from Minecraft 26.3's own `AnimationDefinition`s. The procedural ones are
sampled from the vanilla model code: those mobs pose with math instead of keyframes. Mob bodies have different
proportions from players, so some presets look a little different on a player. This is most visible in moves
with large body offsets, such as `warden_emerge`.

To regenerate the presets after a Minecraft update, see `tools/` (`DumpVanilla.java` dumps the vanilla
animations, and `gen_presets.py` writes the JSON files and `Presets.java`).

## Animation JSON format

```json
{
  "length": 1.0,
  "loop": "once",
  "mode": "override",
  "blend": 0.1,
  "attach_to_body": false,
  "walk": { "time_multiplier": 2, "speed_multiplier": 2.5 },
  "bones": {
    "right_arm": {
      "rotation": [
        { "time": 0.0, "value": [0, 0, 0] },
        { "time": 0.5, "value": [-90, 0, 0], "interp": "catmullrom" }
      ],
      "position": [ { "time": 0.0, "value": [0, 0, 0] } ],
      "scale":    [ { "time": 0.0, "value": [1, 1, 1] } ]
    }
  }
}
```

| Field | Meaning |
|---|---|
| `length` | Seconds for one play-through. |
| `loop` | `once`: ends after `length`. `loop`: repeats. `hold`: freezes on the last frame until stopped. Default `once`. |
| `mode` | `override` (default): animated bones start from their rest pose, so vanilla walking and looking is replaced on those bones. `additive`: values are added on top of the vanilla pose. Bones you don't animate always keep vanilla motion. |
| `blend` | Seconds to fade in from the vanilla pose. For `once`, it also fades back out at the end. Default `0`. |
| `attach_to_body` | Head and arms follow the body's rotation and position, as on mobs where they are children of the body. Without it they only move with the neck. Default `false`. |
| `walk` | Makes the animation a walk cycle, like a mob's walk. It advances as the player moves, so it speeds up and slows down with them. It fades with walking speed, so a standing player shows the vanilla pose. It only plays on the ground: jumping, falling, swimming, gliding and riding fade it out. `time_multiplier`: the animation advances `0.2 × time_multiplier` seconds per block walked. `speed_multiplier`: the animation's strength is `min(1, walkSpeed × speed_multiplier)`, where vanilla's `walkSpeed` is about 0.86 when walking and 1 when sprinting. These are vanilla's `applyWalk` values: copper golems use 2 and 2.5, creakings 1 and 1. Walk animations always loop. Default: none. |
| `bones` | Any of `head`, `body`, `right_arm`, `left_arm`, `right_leg`, `left_leg`. |
| `rotation` | Degrees, same signs as vanilla Java models. An arm pointing straight forward is x = `-90`. A right arm raised out to the side is z = `+90`, and a left arm is z = `-90`. |
| `position` | Model pixels added to the bone's rest position. +y is down. |
| `scale` | Multiplier, `1` = normal size. |
| `interp` | How motion arrives at this keyframe from the previous one: `linear` (default), `catmullrom` (smooth) or `step` (jump). This matches vanilla. |

When the body is animated it pivots at the hips, so leaning never pulls it off the legs. Armor, held items, sleeves and the hat layer follow the animated bones. First-person hands are not animated.

## Protocol

These are plugin-message channels with Minecraft's `FriendlyByteBuf` encoding: VarInt, UTF-8 strings with a
VarInt byte-length prefix, and big-endian floats. You only need this if you're not using the API.

| Channel | Payload |
|---|---|
| `brio:define` | `string id` (max 256), `string json` (max 262144 chars) |
| `brio:play` | `varint entityId`, `string animationId`, `float offsetSeconds` |
| `brio:stop` | `varint entityId` |

The client forgets all definitions when it disconnects. The API sends every definition as soon as the client
has registered all three channels.

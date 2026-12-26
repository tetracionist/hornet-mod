# Hornet

Hornet is a server-side Fabric mod that adds Hornet, from Hollow Knight: Silksong, to Minecraft. You win her
trust with string, her spider silk, and from then on she follows you and fights at your side with her needle
and her Silksong skills. She is built from a vanilla wither skeleton and vanilla items and is driven entirely
by the server, so players join with an unmodified client: no client mod and no resource pack.

Server owners and players need everything up to [Limits](#limits).
[For developers](#for-developers) is only about building and changing the mod.

## Installing

You need:

- a Fabric server on one of the Minecraft versions below, with Fabric Loader 0.16.0 or newer and Fabric API
  for that Minecraft version;
- the Hornet jar built for exactly that Minecraft version;
- the Java version in the table.

| Minecraft | Java |
| --- | --- |
| 1.21.1, 1.21.2, 1.21.3, 1.21.4, 1.21.5, 1.21.6, 1.21.7, 1.21.8, 1.21.9, 1.21.10, 1.21.11 | 21 or newer |
| 26.1, 26.1.1, 26.1.2, 26.2, 26.3, 26.4, 26.4.1 | 25 or newer |

Jars are published on the repository's [Releases page](https://github.com/tetracionist/hornet-mod/releases).
Each release has one jar per Minecraft version, named `hornet-<mod version>+mc<minecraft version>.jar`, for
example `hornet-1.0.0+mc1.21.11.jar`. A jar loads only on the Minecraft version in its name.

Put the jar in the server's `mods` folder, next to Fabric API, and restart the server. On its first start the
mod writes `config/hornet.properties`; see [Configuration](#configuration). Players install nothing.

The mod is tested on dedicated servers only. Its metadata does not restrict it to them, so it may also load
in a single-player Fabric installation, but no test covers that.

## Meeting and befriending her

### How she appears

A Hornet enters the world in one of two ways.

**By herself.** Once a minute the mod rolls for every player in the Overworld, spectators excepted. With the
default chance of 2%, a wild Hornet then appears on the surface 24 blocks from that player; for a lone
player that is about once in 50 minutes. At most one appears per minute, none while there is already an
unbefriended Hornet in a loaded part of the Overworld, none on water or lava, and none in Peaceful. This is
the mod's own roll, not the game's monster spawning, so light level and the mob-spawning game rule do not
affect it. The [config file](#configuration) changes the chance or switches it off.

**By command.** An operator runs `/hornet summon`; see [Commands](#commands).

"Wild" below means a Hornet who appeared by herself and has not been given any string.

### What she looks like

Players see a wither skeleton at three-quarter size, named Hornet: a skeleton skull for her mask, a leather
tunic and leather pants dyed red for her cloak, and her needle in her hand. The needle is an iron spear on
Minecraft 1.21.11 and later and an iron sword on older versions, which have no spears. She has 60 health
(30 hearts).

Before anyone befriends her she strolls around and attacks the monsters she sees. She leaves players alone
unless they hit her.

### Befriending her

Hold string in your main hand and right-click her. Each click gives her one piece, and you can keep the
button held down. With the default settings the eighth piece makes her your friend. She answers in red text
above your hotbar:

| Message | Meaning |
| --- | --- |
| `Hornet accepts the silk. (3/8)` | She took the string. You have given 3 of the 8 pieces she needs. |
| `Hornet trusts you. She will fight at your side.` | She is now your friend. |
| `Hornet is in no mood for gifts.` | You hit her less than 30 seconds ago. She did not take the string. |
| `Hornet already travels with another.` | Another player is already her friend. She did not take the string. |
| `Hornet will wait here.` / `Hornet follows you.` | Her friend clicked her with an empty hand; see below. |

- She keeps a separate count for each player. The first player to reach the total becomes her friend, and
  the other counts are discarded.
- If you hit her she fights back, forgets the string you have given her and refuses more for 30 seconds.
  She stops attacking you after those 30 seconds if you do not hit her again.
- The first piece of string anyone gives a wild Hornet makes her stay in the world for good, whether or not
  anyone goes on to befriend her.
- In Creative mode your string is not used up.

### Once she is your friend

- **She follows you.** She walks after you when you are more than 5 blocks away, steps up full blocks,
  swims, and glides down drops. She cannot open doors. If you get more than 24 blocks away while she is not
  fighting, she teleports to you as soon as you are standing on the ground.
- **She joins your fights.** Besides the monsters she attacks anyway, she goes for whatever has just hurt
  you and whatever you have hit in the last 10 seconds, if it is within 20 blocks of her. That includes
  animals, villagers and other players, so a stray punch sets her on them.
- **An empty hand makes her wait.** Right-click her with an empty main hand to make her wait, and again to
  make her follow. While waiting she does not follow you, teleport or join your fights. She still attacks
  monsters she sees, and she does not walk back to her spot afterwards.
- **String heals her.** Each piece restores 4 health (2 hearts) and 3 silk. She refuses it, without taking
  it, only when her health and silk are both full.
- **You cannot hurt her.** Your attacks on her do no damage.
- **Her kills count as yours.** While you are in the same dimension, what she kills drops experience and
  the loot that needs a player kill.
- **She is yours for good, and she can die.** The bond is saved with her and survives restarts. It cannot
  be ended or passed to another player. If she dies you are told `Hornet has fallen.` in chat; she drops
  no items and does not come back.

## Her skills

She decides by herself which skill to use, from where the enemy is, how many enemies are close and how much
silk she has. In the table, "enemies" means her current target and any monsters in reach; her attacks never
damage anything else.

Silk is what her stronger skills cost. Her spool holds 9 and starts full. A needle hit that lands adds 1
(Needle Slash, Needle Strike, Down Strike and the strike that ends Clawline), and each piece of string from
her friend adds 3. Below 3 silk the spool refills by itself, one silk every two seconds, but only up to 3.
That is less than a silk skill costs, so she needs needle hits or string to afford one. When she is hurt and
out of a fight she gathers an extra silk every three seconds until she can use Bind. Silk is spent when a
skill starts, and each skill also has its own cooldown, a few seconds for most. Nothing displays the spool.

| Skill | Kind | Silk | What she does |
| --- | --- | --- | --- |
| Needle Slash | Needle | 0 | A quick slash that hits the enemies in front of her, up to 3 blocks away. Adds 1 silk when it lands. |
| Needle Strike | Needle | 0 | Holds still to charge for most of a second, then makes a much heavier slash with more reach and knockback. Adds 1 silk when it lands. |
| Down Strike | Needle | 0 | Leaps up and dives onto an enemy beside her. Each hit adds 1 silk and bounces her up for another dive, until she misses. |
| Swift Step | Movement | 0 | A short dash along the ground towards an enemy that is out of needle reach. |
| Cling Grip | Movement | 0 | Climbs the wall she is pressed against, to get at an enemy above her. |
| Drifter's Cloak | Movement | 0 | Glides instead of dropping. She does this by herself whenever she has fallen more than two blocks, except during her diving attacks. |
| Faydown Cloak | Movement | 0 | Jumps, then jumps again in mid-air, towards an enemy a few blocks above her. |
| Clawline | Movement | 1 | Throws a line to an enemy she can see, up to 16 blocks away, and reels herself in, striking as she arrives. The strike adds 1 silk when it lands. Used for enemies that are far off or high up. |
| Silk Soar | Movement | 0 | Gathers herself for half a second, then shoots straight up. Used from the ground when the enemy is more than 8 blocks above her. |
| Silkspear | Silk | 4 | Throws a spear of silk in a straight line about 9 blocks long. Every enemy on the line is damaged and knocked back. |
| Thread Storm | Silk | 4 | Stays in place and hits every enemy within 4 blocks five times in just over a second. Used when two or more enemies are close. |
| Cross Stitch | Silk | 4 | Holds a guard stance for up to a second. An attack that lands on her during it does no damage, and she answers with a heavy cut to every enemy within 5 blocks. Used when a nearby enemy is about to strike. |
| Sharpdart | Silk | 4 | Launches herself about 12 blocks in a straight line at the enemy, cutting every enemy she passes. |
| Rune Rage | Silk | 4 | Stays in place and sets off a series of bursts, most of them on enemies within 7 blocks. Used when four or more enemies are close. The explosions are particles only. |
| Pale Nails | Silk | 4 | Three blades of light appear beside her and fly at the enemy one after another, steering towards it. Used at longer range. |
| Bind | Support | 9 | Stands still for about a second and heals 40% of her health. Costs the whole spool. Used in a fight at 40% health or less, and below 60% once the fight is over. |
| Needolin | Support | 0 | Her song: about four seconds of note-block notes. Monsters within 10 blocks lose their targets, and her friend, if within 10 blocks, gets 5 seconds of Regeneration. Played only when she is not fighting. |

## How she behaves in the world

- **What she attacks.** With or without a friend, she attacks monsters she can see within 20 blocks. She
  makes no exception for monsters you want alive, such as a zombie villager you are curing. Neutral monsters
  such as endermen are left alone until they go for her or her friend. She never starts a fight with a
  player: she fights players only if they hit her, hurt her friend, or were hit by her friend.
- **What she never harms.** Her friend, her friend's pets, other Hornets, and players in Creative or
  Spectator mode, even if a Creative player hits her. Her attacks damage only her current target and
  monsters, so villagers, animals and other players standing nearby are safe unless one of them is her
  target. Her area attacks, such as Thread Storm and Rune Rage, do hit every monster in reach, including
  neutral ones she would not have attacked herself.
- **She does not give up a target.** She stays on a target until it is dead, more than 32 blocks from her,
  or in another dimension. Nothing calls her off, and telling her to wait does not interrupt a fight. The
  one exception is a player who hit her: she lets that go after 30 seconds.
- **Golems and wolves leave her alone.** They normally attack monsters on sight. With the mod they only go
  for her if she is already fighting them or, for a tamed wolf, its owner.
- **Damage.** She takes no fall damage. Her attacks do half damage to players. None of her skills breaks or
  places blocks.
- **Sleeping.** A bed works with a Hornet nearby, befriended or not. Other monsters near the bed still
  prevent sleeping.
- **Peaceful.** No wild Hornet appears in Peaceful, and a wild one is removed like any monster. A Hornet who
  was summoned or given string is kept when you switch to Peaceful. On Minecraft 26.2 and later that only
  holds while she stays loaded: those versions do not create or load monsters at all while the difficulty
  is Peaceful, so `/hornet summon` then fails and a Hornet whose chunk is loaded from disk is lost.
- **Wild ones leave, the others stay.** A wild Hornet disappears like any monster when no player is near.
  One who was summoned, or who has been given even one piece of string, does not: she stays until she is
  killed. An operator can remove the nearest one with
  `/kill @e[type=minecraft:wither_skeleton,name=Hornet,sort=nearest,limit=1]`.
- **Her song.** With nothing to do, she plays her Needolin every couple of minutes.
- **Several Hornets.** There is no limit on how many Hornets a player befriends or an operator summons.
  Hornets never attack each other.

## Commands

Both commands need permission level 2 (operators).

| Command | What it does |
| --- | --- |
| `/hornet summon` | Summons a Hornet where the command is run. She has no friend yet, and she stays in the world for good, like one who has been given string. |
| `/hornet skill <skill>` | Makes the nearest loaded Hornet in the same dimension use that skill at once, ignoring silk and cooldowns. She aims at her current target, or else at the nearest monster within 16 blocks. |

`<skill>` is the skill's name in lower case with underscores. In game, tab completion lists them:

```
needle_slash  needle_strike  down_strike
swift_step  cling_grip  drifters_cloak  faydown_cloak  clawline  silk_soar
silkspear  thread_storm  cross_stitch  sharpdart  rune_rage  pale_nails
bind  needolin
```

From the server console, run the commands at a player, for example `execute at <player> run hornet summon`.

## Configuration

The file is `config/hornet.properties` in the server folder. The mod creates it with the defaults on first
start and reads it only when the server starts, so restart the server after editing it.

| Key | Default | Meaning |
| --- | --- | --- |
| `silkToBefriend` | `8` | Pieces of string a player must give her to become her friend. The minimum is 1. |
| `naturalSpawns` | `true` | Whether wild Hornets appear by themselves. Any other value than `true` leaves `/hornet summon` as the only way to get one. |
| `spawnChancePerMinute` | `0.02` | Chance, per player in the Overworld and per minute, that a wild Hornet appears near that player. From 0 to 1. |

A key that is missing uses its default. So does a number that cannot be read, with a warning in the server
log.

## Limits

- **Nothing is installed on clients**, so there is no custom model, animation or sound. Players see a wither
  skeleton in costume, her skills are shown with vanilla particles and sounds, and she still makes a wither
  skeleton's own noises. All messages are in English.
- **Underneath she is a wither skeleton** (`minecraft:wither_skeleton`), and the game treats her as one
  wherever the mod does not step in:
  - Entity selectors, the `@e[...]` part of commands, that pick wither skeletons pick her too.
    `/kill @e[type=minecraft:wither_skeleton]` removes every loaded Hornet along with the real ones.
  - Piglins attack her on sight, and she attacks them.
  - She cannot damage the Wither, which ignores attacks from undead mobs, or the Ender Dragon, which only
    takes damage from players and explosions.
  - Fire and lava do not hurt her. Potions of Healing do not heal her.
  - If you remove the mod, the Hornets already in the world stay behind as ordinary, hostile wither
    skeletons in her outfit. Remove them first.
- **She follows within one dimension only.** The mod does not take her through portals after you. While you
  are in another dimension or offline she waits where she is, still attacking monsters she sees.
- **She only teleports while she is loaded.** If you travel so far or so fast that the area around her
  unloads before she can catch up, she stays there until you come back.
- **You cannot give her orders** beyond wait and follow. She picks her own targets and skills; only an
  operator can force a skill, with `/hornet skill`.
- **Nothing shows her health or her silk.**
- **Only the 17 skills above exist.** Silksong's tools and crests are not part of the mod.
- **Only the three settings above can be changed.** Her health, damage, silk costs and cooldowns are fixed.

## For developers

### Layout

| Path | Contents |
| --- | --- |
| `src/main/java/dev/hornet/` | The mod: setup, commands and natural spawning (`HornetMod`), her behaviour and every skill (`HornetBrain`), her appearance and stats (`HornetBody`), the config file (`HornetConfig`). |
| `src/main/java/dev/hornet/core/` | Rules that do not touch Minecraft: the skill list with costs and timings, the silk spool, cooldowns, trust, and the choice of her next skill. |
| `src/main/java/dev/hornet/mixin/` | The two hooks into Minecraft's own code: a kept Hornet is not removed, and who may target whom. |
| `src/compat/<group>/` | One `Compat.java` per group of Minecraft versions; see below. |
| `src/test/` | Unit tests for `core`. |
| `src/smoke/` | The self-test mod. It is never part of the released jar. |
| `versions.json` | The supported Minecraft versions. |
| `scripts/` | The two server checks described under [Tests](#tests). |

### Building

```
./gradlew build -Pmc=1.21.11
```

This builds the jar for one Minecraft version into `build/libs/`, here `hornet-1.0.0+mc1.21.11.jar`, and
runs the unit tests. `-Pmc` takes any version listed in `versions.json`. Without it the build uses the
default set in `gradle.properties`, currently 1.21.11.

Run Gradle with JDK 25 for every target, 1.21.x included. The build plugin, Fabric Loom 1.20.2, needs Java 25
to run, and CI uses JDK 25 for all versions. The code is still compiled for the Java release given in
`versions.json`, so the 1.21.x jars run on Java 21. The Gradle wrapper uses the JDK in `JAVA_HOME` if that is
set. The mod is compiled against the server jar only, so client classes cannot creep in.

### How the versions are organised

One source tree builds every version. `versions.json` has one entry per Minecraft version:

```json
"1.21.4": { "fabricApi": "0.119.4+1.21.4", "java": 21, "compat": "1.21.2" }
```

- `fabricApi` is the Fabric API version the jar is compiled against.
- `java` is the Java release the code is compiled for. It also becomes the minimum Java version in the
  jar's metadata.
- `compat` names the directory under `src/compat/` that is compiled in.

Everything in `src/main` is shared by all versions. Every call whose Minecraft API differs between versions
goes through the `Compat` class, and there is one copy of `Compat.java` per group of versions, in a
directory named after the first Minecraft version it serves: 1.21.1, 1.21.2, 1.21.5, 1.21.11, 26.1, 26.2 and
26.3. The needle item is defined there too, which is why it changes at 1.21.11. The build script also treats
a version number starting with `1.` as obfuscated and builds it with Loom's remapping plugin and Mojang's
official mappings; 26.1 and later are not obfuscated and are built without remapping.

To add a Minecraft version:

1. Add an entry to `versions.json` with a Fabric API version for it, and point `compat` at the newest
   existing group.
2. Build it and run both server checks from [Tests](#tests).
3. If it does not compile, copy that group's `Compat.java` to `src/compat/<new version>/dev/hornet/`, fix
   the calls that changed, and point the new entry's `compat` at the new directory.

CI reads its list of versions from `versions.json`, so the workflow needs no change.

### Tests

There are three kinds, and CI runs all of them for every version.

- **Unit tests.** `src/test` covers the rules in `core`: the silk spool, cooldowns, trust and the choice of
  skill. They run as part of `./gradlew build`, or alone with `./gradlew test -Pmc=<version>`.
- **Self-test.** `scripts/smoke-test.sh <version>` starts a throwaway server from the development setup with
  the mod and the test mod from `src/smoke`. The test mod has her use every skill and checks the outcome,
  then checks that golems and wolves leave her alone, that Peaceful does not remove her, the bed rule, the
  whole friendship sequence, and that she remembers her friend after her chunk unloads and loads again. It
  prints one `SMOKE ok` or `SMOKE FAIL` line per check and fails unless the run ends with
  `SMOKE RESULT PASSED`. The full log is `build/smoke/output.txt`.
- **Production check.** `scripts/prod-check.sh <version>` takes the jar from an earlier
  `./gradlew build -Pmc=<version>` and boots it the way a server owner would, on a real Fabric server with
  Fabric API. It then summons Hornet from the console and checks that she is still there, unhurt, after a
  switch to Peaceful. Before 26.1 the released jar is a remapped copy of what the self-test runs, and this
  is the only check that executes it. The script needs `curl` and `python3`, and it downloads Fabric API and
  the Fabric server launcher's libraries. Its server log is `build/prod/server.log`.

Running either script accepts the [Minecraft EULA](https://aka.ms/MinecraftEULA) for its throwaway server.

### Releases

Push a tag that starts with `v`, for example `v1.1.0`. The workflow in `.github/workflows/build.yml` then:

1. builds every version in `versions.json`, using the tag without the `v` as the mod version (`mod_version`
   in `gradle.properties` only applies to other builds);
2. runs the unit tests, the self-test and the production check for each version;
3. if every version passes, creates a GitHub release for the tag, titled `Hornet 1.1.0`, with generated
   release notes and all the jars attached.

The same build and checks, without the release, run on every push to a branch and on pull requests from
forks. Their jars are kept as workflow artifacts.

---

Hornet is an unofficial fan project, not affiliated with or endorsed by Team Cherry, Mojang or Microsoft.

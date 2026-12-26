# Hornet

Hornet is a Fabric mod that adds Hornet, from Hollow Knight: Silksong, to Minecraft. You win her trust with
string, her spider silk, and from then on she follows you and fights at your side with her needle and her
Silksong skills.

It comes as two jars. The server jar goes on a server, which then does everything, so players need no mod.
Her own model comes in a resource pack that the server offers to players when they join; a server that
would rather not use a pack can show her as a vanilla wither skeleton in costume. The client jar goes into
your own game: it brings the mod to your single-player worlds and, on Minecraft 26.1 and later, shows your
Hornet's health and silk on screen.

Server owners and players need everything up to [Limits](#limits).
[For developers](#for-developers) is only about building and changing the mod.

## Installing

Which jar you need depends on where Hornet is to run:

| Jar | Where it goes | What for |
| --- | --- | --- |
| `hornet-server-<mod version>+mc<minecraft version>.jar` | The `mods` folder of a dedicated server | A server that players join. The players install nothing. |
| `hornet-client-<mod version>+mc<minecraft version>.jar` | The `mods` folder of your own game | Single-player worlds, and worlds you open to LAN. |

Either way you need:

- Fabric on one of the Minecraft versions below, with Fabric Loader 0.16.0 or newer and Fabric API for that
  Minecraft version;
- the jar built for exactly that Minecraft version;
- the Java version in the table.

| Minecraft | Java |
| --- | --- |
| 1.21.1, 1.21.2, 1.21.3, 1.21.4, 1.21.5, 1.21.6, 1.21.7, 1.21.8, 1.21.9, 1.21.10, 1.21.11 | 21 or newer |
| 26.1, 26.1.1, 26.1.2, 26.2, 26.3, 26.4, 26.4.1 | 25 or newer |

Jars are published on the repository's [Releases page](https://github.com/tetracionist/hornet-mod/releases).
Each release has the two jars for every Minecraft version and one `hornet-resources.zip`. Take the jar whose
name ends in your Minecraft version; it loads only on that version. `hornet-resources.zip` is the resource
pack with her model. You do not need to download it: a server running a release jar offers it to players by
itself, and so does your own game with the client jar when you open a world.

### On a server

Put the server jar in the server's `mods` folder, next to Fabric API, and restart the server. On its first
start the mod writes `config/hornet.properties`. Players install nothing. When they join, their game asks
whether to accept the server's resource pack and downloads it from the release on GitHub. To host the pack
yourself, make it required or do without it, see [Configuration](#configuration).

Make sure it is the server jar. A server skips the client jar without any message, and then runs without
Hornet.

### In your own game

Put the client jar in your game's `mods` folder, next to Fabric API, and start the game. That one jar is all
a single-player world needs. It carries the server jar inside it, which runs Hornet in your worlds, so you
do not need the server jar as well. The settings are the same as a server's, in `config/hornet.properties`
in your game folder; see [Configuration](#configuration).

Her model is not in the jar. With a jar from a release, your game is offered the resource pack when you
open a world, exactly as a server offers it to its players; accept it once and your game keeps it. If you
decline you see placeholder shapes instead of her, and `look=vanilla` in the config gives you the wither
skeleton in costume instead. Players who join a world you opened to LAN are offered the pack in the same
way.

The client jar can stay in your `mods` folder while you play on servers. On a server that runs the server
jar it shows your Hornet's health and silk; on any other server it does nothing.

#### Her health and silk on screen

On Minecraft 26.1 and later the client jar shows a small panel in the top left corner of the screen for
the Hornet who is your friend: her name, a red bar for her health with the numbers beside it, and nine
squares for her silk. While she is waiting it says so next to her name. It works in your own worlds and on
servers that run the server jar of the same release, and only you see it. Nobody without the client jar is
shown anything, and nothing is shown for a Hornet who is not your friend.

By default the panel appears while you look at her and stays for three seconds after you look away. The
file `config/hornet-client.properties` in your game folder, created on first start and read when the game
starts, changes that:

| `status=` | When the panel is shown |
| --- | --- |
| `looking` | While you look at her, and for three seconds after. The default. |
| `always` | Whenever she is within 48 blocks of you, in the same dimension. |
| `never` | Never. |

On Minecraft 1.21.x the client jar has no panel yet; there it only brings the mod to your own worlds.

The server jar is tested on dedicated servers by the checks under [Tests](#tests). For the client jar, CI
checks what is in the jar; the client test, which starts a real game, is run by hand.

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

She has two looks. The server picks one for everybody with the `look` setting; see
[Configuration](#configuration).

**Her own model** is what a release jar shows unless you change that setting. It is a blocky figure of her:
a white, horned mask, a red cloak with six loose flaps around the hem, thin black legs and a long needle. It
moves with her. Her legs stride when she walks, the flaps lift when she runs or falls, the needle swings
with her slashes, and most skills have a pose of their own. Players see it only with the server's resource
pack, which their game offers when they join, with the note "Hornet's model. Without it she appears as
placeholder shapes." A player who declines sees placeholder shapes instead of her, unless the server has
made the pack required. In your own game with the client jar it is the same pack and the same offer.

**The costume** needs no resource pack. Players see a wither skeleton at three-quarter size, named Hornet:
a skeleton skull for her mask, a leather tunic and leather pants dyed red for her cloak, and her needle in
her hand. The needle is an iron spear on Minecraft 1.21.11 and later and an iron sword on older versions,
which have no spears.

In both looks she has 60 health (30 hearts). Before anyone befriends her she strolls around and attacks the
hostile monsters she sees. She leaves players alone unless they hit her.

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
  swims, and glides down drops. She cannot open doors. If you get more than 24 blocks away, she teleports
  to you as soon as you are standing on the ground.
- **She joins your fights.** Besides the monsters she attacks anyway, she goes for whatever has just hurt
  you, and for any monster or player you have hit in the last 10 seconds, if it is within 20 blocks of her. Monsters
  that are attacking you come before all others.
  Animals and villagers you hit are none of her business.
- **Her health and silk are on screen if you have the client jar.** See
  [Her health and silk on screen](#her-health-and-silk-on-screen). Without it nothing shows them.
- **An empty hand makes her wait, and calls her off.** Right-click her with an empty main hand to make her
  wait, and again to make her follow. Either click also makes her drop whatever she is fighting. While
  waiting she does not follow you, teleport or join your fights. She still attacks hostile monsters she
  sees, and she does not walk back to her spot afterwards.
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
silk she has. In the table, "enemies" means her current target and the hostile monsters in reach, as
described under [What she attacks](#how-she-behaves-in-the-world); her attacks never damage anything else.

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
| Needolin | Support | 0 | Her song: about four seconds of note-block notes. Enemies within 10 blocks lose their targets, and her friend, if within 10 blocks, gets 5 seconds of Regeneration. Played only when she is not fighting. |

## How she behaves in the world

- **What she attacks.** With or without a friend, she attacks the hostile monsters she can see within 20
  blocks. Some monsters she leaves alone until they go for her or her friend: the game's neutral ones, such
  as endermen, and also zombie villagers, wardens, piglins and piglin brutes. She stays out of fights with
  the Wither and the Ender Dragon altogether. She never starts a fight with a player: she fights players
  only if they hit her, hurt her friend, or were hit by her friend.
- **What she never harms.** Her friend, her friend's pets, other Hornets, and players in Creative or
  Spectator mode, even if a Creative player hits her. Her attacks, area attacks included, damage only her
  current target and the monsters she would attack anyway. Villagers, animals, other players and the
  monsters she leaves alone are safe next to a fight unless one of them is her target.
- **Her friend comes first.** While she follows you, a monster that is attacking you comes before any other,
  even if she cannot see it herself: she leaves another fight for it, and breaks off her song. She fights
  only monsters within 20 blocks of you, and turns back from a chase that leads more than 24 blocks away.
  If a monster gets within 5 blocks of you while she is more than 6 blocks off or cut off from you, she
  teleports to your side at once, at most once every three seconds.
- **Otherwise she sticks to a target.** She stays on it until it is dead, more than 32 blocks from her or in
  another dimension, or until her friend calls her off with an empty-hand click. If she has neither hit it
  nor come closer to it for four seconds she gives up on it and leaves it alone for five, or for one if it is
  attacking you; if the chase has taken her more than 6 blocks from you or cut her off, say on another
  floor, she teleports back to you. She also does so if she finds no way back to you for three seconds. A player who hit her is let go
  after 30 seconds.
- **Golems and wolves leave her alone.** They normally attack monsters on sight. With the mod they only go
  for her if she is already fighting them or, for a tamed wolf, its owner.
- **Damage.** She takes no fall damage. Her attacks do half damage to players, who also keep the game's
  usual moment of immunity after each hit. None of her skills breaks or places blocks.
- **Sleeping.** A bed works with a Hornet nearby, befriended or not. Other monsters near the bed still
  prevent sleeping.
- **Peaceful.** No wild Hornet appears in Peaceful, and a wild one is removed like any monster. A Hornet who
  was summoned or given string stays, and `/hornet summon` works in Peaceful too.
- **Wild ones leave, the others stay.** A wild Hornet disappears like any monster when no player is near.
  One who was summoned, or who has been given even one piece of string, does not: she stays until she is
  killed. An operator can remove the nearest one with
  `/kill @e[type=minecraft:wither_skeleton,name=Hornet,sort=nearest,limit=1]`.
- **Boats and minecarts.** If one picks her up, she gets out again within a second.
- **Her song.** With nothing to do, she plays her Needolin every couple of minutes.
- **Several Hornets.** There is no limit on how many Hornets a player befriends or an operator summons.
  Hornets never attack each other.

## Commands

Both commands need permission level 2 (operators). In a single-player world that means a world with cheats
allowed.

| Command | What it does |
| --- | --- |
| `/hornet summon` | Summons a Hornet where the command is run. She has no friend yet, and she stays in the world for good, like one who has been given string. |
| `/hornet skill <skill>` | Makes the nearest loaded Hornet in the same dimension use that skill at once, ignoring silk and cooldowns. She aims at her current target, or else at the nearest enemy within 16 blocks. |

`<skill>` is the skill's name in lower case with underscores. In game, tab completion lists them:

```
needle_slash  needle_strike  down_strike
swift_step  cling_grip  drifters_cloak  faydown_cloak  clawline  silk_soar
silkspear  thread_storm  cross_stitch  sharpdart  rune_rage  pale_nails
bind  needolin
```

From the server console, run the commands at a player, for example `execute at <player> run hornet summon`.

## Configuration

The file is `config/hornet.properties` in the server folder, or in your game folder if you use the client
jar. The mod creates it on first start, with the defaults and a comment on each setting, and reads it only
when the server or the game starts, so restart after editing it.

| Key | Default | Meaning |
| --- | --- | --- |
| `silkToBefriend` | `8` | Pieces of string a player must give her to become her friend. The minimum is 1. |
| `naturalSpawns` | `true` | Whether wild Hornets appear by themselves. Any other value than `true` leaves `/hornet summon` as the only way to get one. |
| `spawnChancePerMinute` | `0.02` | Chance, per player in the Overworld and per minute, that a wild Hornet appears near that player. From 0 to 1. |
| `look` | `auto` | How she is shown. `custom` is her own model, which needs the resource pack. `vanilla` is the wither skeleton in costume, which needs none. `auto` means `custom` if the server has a pack address to offer and `vanilla` if it has not. |
| `resourcePackUrl` | empty | Where players' games download the resource pack. Empty means the address built into the jar. `none` means offer no pack. Anything else is an address of your own. |
| `resourcePackSha1` | empty | The SHA-1 checksum of the pack at an address of your own; optional. It is not used with the built-in address, and a value that is not 40 hexadecimal digits is ignored with a warning. |
| `resourcePackRequired` | `false` | `true` makes players who decline the pack leave the server. |

A jar from a release has the address of that release's `hornet-resources.zip` built in. With the defaults
it therefore shows her own model and offers that pack to every player who joins. A server jar you built
yourself has no address built in, so it shows the costume until you set `resourcePackUrl` or `look=custom`.
All of this is the same in your own game with the client jar, where you are the first player to join.

The pack is only offered while her own model is in use. With `look=custom` and no
address the server offers nothing, which is what you want if players get the pack another way, for example
as part of a pack of your own; set `resourcePackUrl=none` for that. The offer is separate from a
`resource-pack` set in `server.properties`, and players can have both.

Changing `look` also changes the Hornets that already exist, the next time each one loads. The server log
says at startup which look is in use and which address, if any, is offered.

A key that is missing uses its default. So does a number that cannot be read, or a `look` that is none of
the three, with a warning in the server log.

## Limits

- **Players have no mod, so everything is done with vanilla means.** Her skills are shown with vanilla
  particles and sounds, and all messages are in English. Her own model needs the resource pack; players
  without it see placeholder shapes. The client jar does not change how she looks or sounds.
- **Her own model is not quite like a normal mob.** No name appears when you look at her, and she does not
  flash red when she is hit. She makes none of a wither skeleton's noises; she has a plain hurt sound and
  death sound instead. When she dies the model shrinks away. In costume she has the name, the flash and the
  wither skeleton's noises.
- **Underneath she is a wither skeleton** (`minecraft:wither_skeleton`) in both looks. With her own model
  the skeleton is invisible and silent, and it carries the model as eleven `minecraft:item_display`
  entities. The game treats her as a wither skeleton wherever the mod does not step in:
  - Entity selectors, the `@e[...]` part of commands, that pick wither skeletons pick her too.
    `/kill @e[type=minecraft:wither_skeleton]` removes every loaded Hornet, model included, along with the
    real ones. Selectors that pick item displays pick the parts of her model; if those are removed she
    makes new ones at once.
  - Piglins attack wither skeletons, so they attack her when they notice her, and she then fights back.
    With her own model the skeleton is invisible, and like any invisible mob she is only noticed from
    about two blocks away.
  - The Wither and the Ender Dragon take no damage from her, which is why she stays out of those fights.
  - Fire and lava do not hurt her. Potions of Healing do not heal her.
  - If you remove the mod, the Hornets already in the world stay behind as ordinary, hostile wither
    skeletons: in her outfit if she was in costume, invisible and silent under a frozen model if she had
    her own. Remove them first.
- **She follows within one dimension only.** The mod does not take her through portals after you. While you
  are in another dimension or offline she waits where she is, still attacking hostile monsters she sees.
- **She only teleports while she is loaded.** If you travel so far or so fast that the area around her
  unloads before she can catch up, she stays there until you come back.
- **You can give her few orders.** Wait, follow and the empty-hand click that calls her off are all there
  is. She picks her own targets and skills; only an operator can force a skill, with `/hornet skill`.
- **Nothing shows her health or her silk.**
- **Only the 17 skills above exist.** Silksong's tools and crests are not part of the mod.
- **Only the settings above can be changed.** Her health, damage, silk costs and cooldowns are fixed.

## For developers

### Layout

| Path | Contents |
| --- | --- |
| `src/main/java/dev/hornet/` | The server mod: setup, commands, natural spawning and the resource pack offer (`HornetMod`), her behaviour and every skill (`HornetBrain`), her stats and her two looks (`HornetBody`), the parts of her own model and their animation (`HornetModel`), the config file (`HornetConfig`). |
| `src/main/java/dev/hornet/core/` | Rules that do not touch Minecraft: the skill list with costs and timings, the silk spool, cooldowns, trust, the choice of her next skill, and the pose of every model part (`Pose`, with the list of parts in `Rig`). |
| `src/main/java/dev/hornet/mixin/` | The hooks into Minecraft's own code: a kept Hornet is not removed, who may target whom, her body can be created in Peaceful (needed from 26.2), and access to the setters that pose a display entity. |
| `src/main/resources/hornet-rig.json` | The parts of her model and where each sits at rest. Generated; see [The model](#the-model). |
| `src/pack/` | The resource pack. Generated; see [The model](#the-model). |
| `tools/pack/` | The Python tools that generate, check and draw the model. |
| `src/compat/<group>/` | One `Compat.java` per group of Minecraft versions; see below. |
| `src/test/` | Unit tests for `core`. |
| `src/smoke/` | The self-test mod. It is never part of a released jar. |
| `client/` | The client mod, a Gradle project of its own: its build script, its metadata in `client/src/main/resources/fabric.mod.json`, and the code that only a game client can run in `client/src/main/java/dev/hornet/client/`. For now that code only writes a line to the log. |
| `versions.json` | The supported Minecraft versions. |
| `scripts/` | The checks described under [Tests](#tests). |

### Building

```
./gradlew build -Pmc=1.21.11
```

This builds both jars for one Minecraft version into `build/libs/`, named
`hornet-server-<mod version>+mc1.21.11.jar` and `hornet-client-<mod version>+mc1.21.11.jar`, builds the
resource pack as `build/pack/hornet-resources.zip`, and runs the unit tests. `-Pmc` takes any version listed
in `versions.json`. Without it the build uses the default set in `gradle.properties`, currently 1.21.11. The
pack is the same for every Minecraft version.

Run Gradle with JDK 25 for every target, 1.21.x included. The build plugin, Fabric Loom 1.20.2, needs Java 25
to run, and CI uses JDK 25 for all versions. The code is still compiled for the Java release given in
`versions.json`, so the 1.21.x jars run on Java 21. The Gradle wrapper uses the JDK in `JAVA_HOME` if that is
set.

The build writes the pack's SHA-1 into the server jar, together with the address players will download the
pack from if you pass one with `-Ppack_url=<address>`. Without that property the jar has no address and
shows the costume by default. To see her own model with such a jar, put `build/pack/hornet-resources.zip`
where players' games can download it and set `resourcePackUrl` and `resourcePackSha1` in the config, or
install the pack in the game by hand and set `look=custom` and `resourcePackUrl=none`. The client jar of
such a build behaves the same in your own game.

### The two mods

The build has two Gradle projects, one per mod, and both jars always come from the same build.

- The root project is the server mod, id `hornet`: everything in `src/`. It is compiled against the server
  jar only, so client classes cannot creep in.
- The project in `client/` is the client mod, id `hornet-client`. It is compiled against the whole game,
  client and server, and against the server mod, so client code may use the server mod's classes; the
  server mod cannot use the client's. Its jar holds two things: its own classes and the released server
  jar under `META-INF/jars/`. Fabric Loader loads a jar nested like that as a mod in its own right (the
  `jars` entry that the build adds to `fabric.mod.json`), which is how a single-player world gets the mod
  that drives her. It holds no model or texture files: her model is published as the resource pack only,
  and the client jar check fails a jar that has any.

The root `build.gradle` holds what the two have in common: the Minecraft version, the mappings, Fabric
Loader and Fabric API, the Java release and the version number. `client/build.gradle` holds only what
makes the client mod different. The client mod's metadata says that it loads in game clients only and
needs the server mod at exactly its own version.

The two talk through one message, `hornet:status`, from server to client. The client mod registers for it
when the game starts, which is how a server knows that a player's game has the client mod. The server mod
sends it only to a Hornet's friend, while that friend is within 48 blocks of her and their game has
registered: at once when her health, her silk or her waiting changes, and otherwise once a second, so that
a game which hears nothing for three seconds stops showing her. A game without the client mod is never
sent it. Apart from that message the server mod behaves the same with or without the client mod.

Client code differs between Minecraft versions as the server mod's does, so the client project has its own
`client/src/compat/`: `26` holds the panel, shared by every 26.x version; `26.1` and `26.4` hold the few
lines that hand it to the game, which changed in 26.4; `none` is the empty stand-in for 1.21.x. The rules
of the panel that do not touch Minecraft (when to send, when to show, what counts as looking at her) are in
`core` with the other rules, under the unit tests.

### How the versions are organised

One source tree builds every version. `versions.json` has one entry per Minecraft version:

```json
"1.21.4": { "fabricApi": "0.119.4+1.21.4", "java": 21, "compat": "1.21.2" }
```

- `fabricApi` is the Fabric API version the jars are compiled against.
- `java` is the Java release the code is compiled for. It also becomes the minimum Java version in the
  jars' metadata.
- `compat` names the directory under `src/compat/` that is compiled in.

Everything in `src/main` and in `client/` is shared by all versions. Every call of the server mod whose
Minecraft API differs between versions goes through the `Compat` class, and there is one copy of
`Compat.java` per group of versions, in a
directory named after the first Minecraft version it serves: 1.21.1, 1.21.2, 1.21.5, 1.21.9, 1.21.11, 26.1,
26.2 and 26.3. Two things players can see are decided there as well: the costume's needle, which is why it
changes at 1.21.11, and how the item shown by a model part selects its model, which on 1.21.1 is a custom
model data number and from 1.21.2 the model's name. The build script also treats a version number starting
with `1.` as obfuscated and builds it with Loom's remapping plugin and Mojang's official mappings; 26.1 and
later are not obfuscated and are built without remapping.

To add a Minecraft version:

1. Add an entry to `versions.json` with a Fabric API version for it, and point `compat` at the newest
   existing group.
2. Build it and run the checks from [Tests](#tests).
3. If it does not compile, copy that group's `Compat.java` to `src/compat/<new version>/dev/hornet/`, fix
   the calls that changed, and point the new entry's `compat` at the new directory.

CI reads its list of versions from `versions.json`, so the workflow needs no change.

### The model

With her own model, the wither skeleton is invisible and silent and carries one item display entity per
part of the model: head, cloak, six cloak flaps, two legs and the needle. While she is doing something the
mod works out a new pose every two ticks, and every five ticks at rest, and sends each part its new place
and rotation; the game glides the parts from one pose to the next. One resource pack serves every Minecraft
version.

The model is generated, not drawn by hand. `tools/pack/make_pack.py` is the single definition of how she
looks. Run without arguments it rewrites, with the same bytes on every run:

- the resource pack in `src/pack/`: models, textures, item definitions and `pack.mcmeta`;
- `src/main/resources/hornet-rig.json`, which the mod reads at startup;
- `preview/rest.json`, her rest pose as a scene for the renderer below.

It ends by running `tools/pack/check_pack.py`, which checks the pack against the limits that every supported
Minecraft version accepts and can also be run on its own. The files in `src/pack/` and the rig are
committed, and the Gradle build does not run Python: after changing her look, run `make_pack.py` and commit
what it wrote.

Two more tools draw her outside the game, using the game's own conventions for item displays:

```
python3 tools/pack/render.py src/pack build/poses/thread_storm.json thread_storm.png --yaw 30
python3 tools/pack/preview.py
```

`render.py` draws one scene, which is a list of parts with the position, rotation and scale the server would
send. The unit tests write such scenes for a set of poses to `build/poses/`. `preview.py` draws the standard
views of her rest pose and of one action pose into `preview/`, which Git ignores. The docstring at the top
of each tool has the details. `make_pack.py` needs Pillow; `render.py` and `preview.py` need Pillow and
NumPy.

### Tests

CI runs the first four of these for every version.

- **Unit tests.** `src/test` covers the rules in `core`: the silk spool, cooldowns, trust, the choice of
  skill and the poses of the model. They run as part of `./gradlew build`, or alone with
  `./gradlew test -Pmc=<version>`.
- **Self-test.** `scripts/smoke-test.sh <version>` starts a throwaway server from the development setup with
  the mod and the test mod from `src/smoke`. The test mod runs about fifty checks. It has her use every
  skill and judges each one at the moment its cast ends. It checks what her attacks spare, that golems and
  wolves leave her alone, both commands, the bed rule and Peaceful, including a reload from disk in
  Peaceful. It plays the whole friendship with her friend in the world: gifts, following, teleporting, kill
  credit, the song, and staying put. And it follows her own model through its life: parts created, made
  afresh and not doubled on loading, swapped for the costume when the look changes, and gone when she dies. It
  prints one `SMOKE ok` or `SMOKE FAIL` line per check and fails unless the run ends with
  `SMOKE RESULT PASSED`. The full log is `build/smoke/output.txt`.
- **Production check.** `scripts/prod-check.sh <version>` takes the server jar from an earlier
  `./gradlew build -Pmc=<version>` and boots it the way a server owner would, on a real Fabric server with
  Fabric API. It then summons Hornet from the console and checks that she is still there, unhurt, after a
  switch to Peaceful, and, if the jar shows her own model, that the parts of the model exist. Before 26.1
  the released jar is a remapped copy of what the self-test runs, and this is the only check that executes
  it. The script needs `curl` and `python3`, and it downloads Fabric API and the Fabric server launcher's
  libraries. Its server log is `build/prod/server.log`.
- **Client jar check.** `scripts/client-jar-check.sh <version>` reads the client jar from an earlier
  `./gradlew build -Pmc=<version>`. It checks that the jar's metadata is valid and says `hornet-client`,
  for game clients only; that the one nested jar it names is in it and is, byte for byte, the server jar of
  the same build, which is the jar the production check boots; that it holds no model or texture files;
  and that neither jar holds anything of the self-test, the unit tests, the client test or the fortress test. It starts no
  game, so it cannot tell whether a game loads the jar. The script needs `python3`.
- **Client test.** `scripts/client-test.sh <version>`, for Minecraft 26.1 and later, starts a real game
  client with both mods and the test in `client/src/clientTest`. The test opens a single-player world,
  makes the player a Hornet's friend with string, and checks that the server recognises the client mod,
  that the panel has the server's numbers and follows a change at once, and that it is drawn or hidden as
  each `status` setting says. It prints `CLIENT ok` or `CLIENT FAIL` lines and ends with
  `CLIENT RESULT PASSED`. The camera points at the sky throughout, and the one picture it saves, in
  `client/build/client-test/screenshots`, shows the panel alone. The game needs a screen and OpenGL; on a
  machine without them the script starts its own invisible screen if `xvfb` and Mesa's software renderer
  are installed (`apt-get install xvfb libgl1-mesa-dri libegl1 libglx-mesa0`). CI does not run it yet.
- **Fortress test.** `scripts/fortress-test.sh <version>`, for Minecraft 26.4 and later, shows how well she
  protects her friend. In a real game client (`client/src/fortressTest`), a player in iron armour who can be
  hurt and never fights back walks through a Nether fortress to its blaze spawner, stands there for twenty
  seconds and walks back. The run passes if they get back alive. It is done in four worlds; `SEEDS="1 7"`
  picks others, `ALONE=1` leaves Hornet out for comparison, and `FILM=1` makes a video of each run with
  `ffmpeg`. Monsters spawn at random, so a single run proves little either way. The `FORTRESS` lines in
  `client/build/fortress-test/seed-<seed>/output.txt` tell who attacked whom and when. It needs the same
  screen as the client test, and CI does not run it.

Running the self-test or the production check accepts the [Minecraft EULA](https://aka.ms/MinecraftEULA)
for its throwaway server.

### Releases

A release is the server jar and the client jar for every Minecraft version plus one `hornet-resources.zip`,
all with one version number, published on GitHub by the workflow in `.github/workflows/build.yml`. The usual
way to make one is to change the version number:

1. Set `mod_version` in `gradle.properties` to a version that has not been released yet, and push.
2. The workflow sees that no release of that version exists and treats the run as a release. It builds
   both jars for every version in `versions.json` with that version number and with the address of the
   release's `hornet-resources.zip` built into each server jar, also the one inside the client jar, and
   runs the unit tests, the client jar check, the self-test and the production check for each.
3. If every version passes, it checks that all the builds made byte-for-byte the same resource pack,
   because each jar holds the checksum of the pack its own build made and only one pack is published.
4. It creates the tag `v<version>` on that commit and a GitHub release titled `Hornet <version>`, with a
   note on which file is for what, generated release notes, all the jars and the one `hornet-resources.zip`.

Which branch may release what: a version with a hyphen in it, such as `1.1.0-pre1`, is published as a
pre-release, from any branch. A full version is published only from the default branch, so it always takes
a merge. A version is released once; later pushes with the same `mod_version` are ordinary builds. If a
release run fails, nothing is published: fix the problem and push again.

Two other ways start the same release. Pushing a tag `v<version>` releases that version, whatever
`mod_version` says. Drafting a release by hand on GitHub's website, with a new tag that GitHub creates when
you publish, also starts the workflow, which then adds the jars and the pack to the release you made.

Every other push to a branch, and every pull request from a fork, runs the same build and checks without
releasing. Their jars and packs are kept as workflow artifacts.

---

Hornet is an unofficial fan project, not affiliated with or endorsed by Team Cherry, Mojang or Microsoft.

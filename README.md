## BlockDisplayCreator
[![](https://img.shields.io/badge/Spigot-F7FF00?logo=spigotmc&logoSize=auto)](https://www.spigotmc.org/resources/blockdisplaycreator.114877/)
![Spigot Download Size](https://img.shields.io/spiget/download-size/114877?style=flat-square)
![Spigot Downloads](https://img.shields.io/spiget/downloads/114877?label=Spigot%20Downloads&style=flat-square)

BlockDisplayCreator is a versatile plugin designed to work with [bdengine](https://block-display.com/), allowing you to create highly customizable custom blocks for decorating Minecraft server.

# Features of BlockDisplayCreator

- 🧱 **Custom blocks** with fully configurable display and easy import from **BdEngine**
- 🌍 **Support for all Minecraft versions starting from 1.19.4** — stable and future-proof
- ⚡ **Asynchronous block loading** for smooth server performance
- 🔄 **360° rotation** and placement on horizontal sides — full orientation control
- 🛠️ **Configurable count of block sides**
- 🌈 **Gradient support and PlaceholderAPI integration** — dynamic and beautiful effects
- 🛡️ **Integration with WorldGuard and SuperiorSkyblock2**: custom flags and permissions for advanced protection
- 🎭 **Customizable head-textured items** — perfect for decorative or unique blocks
- 📝 **Custom placeholders** for blocks and their entities
- 🎯 **Hitboxes of any size** with commands triggered on click
- 🚧🟪 **Collisions** to make blocks solid
- 🎵 **Fully customizable block sounds**
- 🔑 **Block-specific permissions** — fine-tuned access control
- 💬 **Fully configurable messages**
- 🎁 **Multiple drop and placement modes**
- ⛏️ **Commands on block placement and breaking** — automate interactions
- 🖱️ **Quick select with mouse wheel** *(available in Minecraft 1.21.4+)*
- 🧭 **Convenient commands** for giving, placing, breaking, and editing blocks with many parameters
- 📦 **Datapack compatibility**: commands can be executed from command blocks, and entities receive their own Scoreboard tags
- 🔧 **Special parameters for version compatibility** — consistent behavior across Minecraft versions  

# SkyHand fork

Branch `skyhand` of this fork. On top of the plugin above, custom blocks can be shown through packets (`packet-display` in `config.yml`), animated from their file, and driven by these commands:

- `/bdc import <number or link on block-display.com> <name> [click|loop|place] [turn]` creates the file of a block from a model of the site.
- `/bdc animation play|stop|list ...` plays an animation of a placed block for chosen players or for everyone.
- `/bdc custom-block place <block> <x> <y> <z> [world] [face] [yaw] [options]` places a block from a player, a command block or the console.
- `/bdc custom-block rename <block> <new name>` renames the file of a block; whatever still says its old name goes on working (see [Renaming a block](#renaming-a-block)).
- `/bdc effects reduce|full <player>` gives a player a lighter game, or everything back (see [Reduced effects](#reduced-effects)).
- `island-decoration-limit` limits the decorations of each SuperiorSkyblock2 island, counted loaded or not (see [Decorations per island](#decorations-per-island)).

Build: `mvn -o clean package` with a JDK 21 or newer; the unit tests run with it. The jar runs on Java 17 and later (`release` in `pom.xml`).

## Files, reloads and versions

- **A mistake in a file never stops the others.** A block's file that cannot be read (invalid YAML, a wrong value) leaves its block as it was at `/bdc reload`, and out at start; the others load. The console, and the player who runs `/bdc reload`, are told the file, the line or the key, and what was expected. A key that does nothing where it is written is told too.
- `config.yml` and `messages.yml`: when one is not valid YAML, it is left as it is on the disk and what was read before is kept (the default options at start). An option of the wrong kind keeps its last good value, else its default. `oui` and `non` are read as `true` and `false`. At start, the options and comments a file lacks are added to it; it is only written when something of it changes.
- `/bdc reload` answers once everything read is shown. A block whose file has not changed stays on screen, nothing of it is sent again. One whose file has changed stays as it was until its new model is ready, then changes in one frame, without a gap. `/bdc reload <block>` reads one file.
- A model is read on threads apart, up to three, and nothing is put in the world for it: the game reads the text of its summon command and makes its entities, which join no world. After a start all of them are read this way, those placed somewhere first; a chunk that loads before its models are ready waits for them, the server does not. A plugin that asks for a model not read yet gets it in the call. Only a file whose commands are not plain `summon`s, or whose texts name a player, a score or the data of a block, is still read from entities summoned for an instant on the server thread.
- `/bdc animation stats` first tells what the plugin costs the server thread since it was last asked: the average of a tick, how many went over a millisecond, the longest and what it was made of; then the models in service and those being read.
- A version of Minecraft newer than those listed in `MinecraftVersion` counts as the last one listed, which the console says. What the plugin takes from inside the server is looked up once in `NmsBridge`: when a version names something else, the console says what is no longer shown, and why.
- PacketEvents (optional, for the middle click) is loaded and stopped by its own plugin.

Everything the blocks send a player at one tick goes in one bundle (several past 256 packets, a model never cut), in the same order as if each had sent its own.

Most blocks have an empty central block (`central-material: AIR`): a player may put a block of his own there. Breaking that block leaves the custom block, and breaking the custom block leaves that block.

## Animations

A client moves a part from one pose to the next in a straight line, at a constant speed: something that goes up then down in two frames turns back at full speed. A curve goes through the frames of an animation instead (`animation-easing` in `config.yml`, `true` by default, `curves: false` in an animation to keep its straight lines). It goes through every pose of the file, at its tick; it slows down to a stop where the motion turns back or rests, keeps its speed where it goes on, never passes a pose by more than a third of a pixel, and closes on itself in a loop. A frame of no time (`over: 0`) stays a jump. A jump and a motion of the same part at the same tick (a wheel put back to the start of its turn, then on) are sent one after the other, the motion a tick later and on time: a client only reads the last pose of a tick, and used to lose the jump.

The curve is drawn in straight pieces, one packet for each part each, placed by the least total of what the pieces cost and of what each change of speed between two of them costs to the eye (`Curves`): short where the speed changes, long where it does not, none for parts at rest. Parts whose frames go together get the same pieces, so what is put together stays together. A quick shake keeps its sharp turns. With `animation-optimisation: false`, or `optimise: false` in an animation, the frames are sent as written. The pieces are worked out once per file, off the main thread, and kept in `animation-cache.txt`; until then the frames play as written.

A part is told to go a little further than the end of each piece another one follows, along the same line and at the same speed: the packet of the next piece, a tick late on its way, finds it still moving instead of stopped.

The whole model (`root` frames) moves by small moves (13 bytes, `ClientboundMoveEntityPacket.Pos`) counted from the last place each client was sent, with the same glide for all the pieces of a loop; a teleport (66 bytes) is only for what is further than 8 blocks or on a server without them.

The frames of a loop only send each part what changed since the previous frame that moved it (`animation-frame-deltas` in `config.yml`, `true` by default, read again at `/bdc reload`): a field of the pose or the interpolation duration that is the same as in that frame is left out, and the client keeps it. The start of the interpolation always goes, and so does at least one field of the pose, as a client works out where it interpolates from when one is written. A part that another animation also moves, or that a `look-at` turns towards a player, is sent whole as before, and so is every part a client may not hold the previous frame for (a player who just came in range, an animation played for him alone, a block that was moved or resized): its next frame goes whole to everyone, then the deltas go on. `false` sends every frame whole. A frame that holds a part where the loop has already brought it sends that part nothing.

When an animation that also moves parts of a loop ends (a click, one played for a player alone) or is stopped, those parts glide back to where the loop has them. A part the loop shows while the animation left it hidden (scaled down to nothing, below 0.004 block), or hides while it was shown, changes at once instead, where the loop has it, and waits there for the next frame of the loop that moves it: gliding would grow it or shrink it in front of the player, and an object swapped with its double with the enchantment glint would be seen twice. A part the loop itself grows out of nothing or shrinks away at that moment keeps gliding.

## Behind walls

The game of a player stops drawing the blocks that walls hide from him (`hide-behind-walls` in `config.yml`, `true` by default, read again at `/bdc reload`). In a base with many rooms, half of the parts or more were drawn for nothing. It needs DivineMC with `network.raytrace-entity-culling` enabled in `divinemc.yml`, whose settings also hold for the custom blocks; on another server everything is drawn.

- The server looks for the box each block draws in, its animations included, from the player's eyes, from where his third person camera may be, and from the places he can have reached in the time of his ping: a block is drawn again before he turns the corner that hid it.
- A hidden block keeps its entities on the client, only how far they are drawn goes to nothing: it is back at once, its animations where they are.
- Never hidden: glowing parts, texts seen through blocks, models shown by other plugins, a model whose parts are summoned turned different ways, and everything for a spectator or a Bedrock player.

## Parts that turn on and on

A carousel, a fan or a mill does not need frames: `spin`, at the root of its file, turns parts of the model through the rotation of their own entities. Every part goes round on a true circle, however far from the middle, for a rotation packet of a few bytes every two seconds or so. Frames would take each part in a straight line from one pose to the next: seen from the side, a big wheel then breathes in and out at each frame.

```yaml
spin:
  axis: z                      # y (by default): a carousel, around the vertical line through where the block stands. x or z: a wheel standing up
  parts: ["1-120", "122-124"]  # numbered as in the frames
  period: -360                 # ticks a whole turn takes, negative for the other way
  # step: 45                   # ticks between two rotation packets, worked out when absent
```

A wheel (`axis: x` or `z`) turns around where the block stands: draw it centred there. Its entities can only go from straight up to straight down, so each part comes back at once from the end of a half turn to its start while its twin, on the other side, does the opposite: they trade places and nothing shows. Every part therefore needs one just alike half a turn away, or to be centred on the axis, and no frame, `look-at` or `root` may move it: the console says which part is wrong, and the wheel then stays still. What is centred on the axis and not alike once turned over (the grain of a log) is better turned by a loop: an item display keeps its middle in place, four frames a turn are enough.

A game older than 1.21.5 (known through ViaVersion) is sent the wheel pose by pose, as frames would.

What hangs swings the same way (`swing`): a chest on its chain, a lantern in the wind, a sign, a pendulum. Its entities stand at the point it hangs from and turn back and forth there, so the parts go on true arcs, all together, and nothing is sent while they linger at each end.

```yaml
spin:
  parts: ["1-22", "24-25", 28]
  swing: 11.25                 # degrees each way, from how the model is drawn. 180 at most around y, 85 around x or z
  period: 94                   # ticks there and back
  axis: y                      # y (by default) twists it around a vertical line, x or z tips it around that axis of the model
  pivot: [-0.15, 0.06, 0.21]   # what it hangs from, in blocks at size 1. By default where the block stands
  glides: 3                    # packets each way for each part: 3 by default, 5 for something big and slow
```

A rotation is sent in 256ths of a turn: a swing that is a multiple of 2.8125 degrees is the most even. No frame, `look-at` or `root` may move a part that swings.

## Reduced effects

`/bdc effects reduce <player>` lightens the game of one player, for a small computer or a slow connection; `/bdc effects full <player>` gives him everything back. Permission `bdc.command.effects`. The choice is kept with the player and applies at once, without reconnecting. Run from the console, a success says nothing: the plugin whose button he clicked tells him.

For a player with reduced effects:

- The loops are not sent to him, nor their particles, nor the `spin`: each model stands as it is at rest. Only a loop that carries a content goes on: one without a `distance` that shows and hides texts (the lines of a character, one after the other). A loop that only brings a model to life takes a `distance` when it shows and hides texts.
- The models are sent to him from `reduced-effects-distance` (`config.yml`, 0.5 by default) of the distance the others are sent them from, above and below too, never less than 16 blocks (or their own distance when it is shorter): who he talks to and what he opens is always there. It is measured in blocks, looked at again every 4 blocks he walks, where the others are sent whole chunks.
- What he sets off plays in full: a click, an opening, a character who greets him, an animation played for him alone, seen from as far as by the others. Heads still turn towards him, and the sounds stay.
- When an animation ends, the parts it moved go back to rest, where the loops take them back for the others.

Nothing changes for the other players. `%customblock_effects%` (PlaceholderAPI) is `reduced` or `full`.

## Renaming a block

A block is known by the name of its file: it is written on the blocks placed and on the items, and other plugins say it in their commands and settings. `former-names.yml` keeps the names each file had, one line each, `former name: name of the file now`:

- Blocks already placed, items in chests, commands and settings that still say a former name go on working, at once and for good. The console, the menus and the API give the name of today, and Tab suggests that one only.
- An item keeps the first name its file had, those given today too: it stacks with the ones players have had for months, and the plugins that recognise an item by what is written on it (`blockdisplaycreator:custom-block-material`) see no difference. Another plugin that compares that name with one of its settings should ask `FormerNames.now(name)` for both.
- `/bdc custom-block rename <block> <new name>` does all of it in game: lower case letters, digits and underscores, no name already taken. Files may also be renamed by hand: add the line, then `/bdc reload`.
- A file may be moved from a folder to another at any time, without a line. Folders only count for `island-decoration-excluded-folders`.

Tab finds a block by any part of its name: `mill` suggests `spawn_mill`.

## Placing from the console

```
/bdc custom-block place <block> <x> <y> <z> [world] [face] [yaw] [options]
```

- The centre of the model goes on the coordinates given, whoever runs the command: write `10.5 64 20.5` for the middle of the block `10 64 20`. The block it occupies is the one those coordinates are in.
- `world`: the sender's world, the main world for the console. A name that is not a world is refused (`No world named '...'`).
- `face`: the face the block is attached to (`up` by default).
- `yaw`: degrees, `0` by default. The model is turned by it, snapped to the `sides-count` of its file, as when a player places it facing that way. Its click boxes and collision turn with it.
- `options`: `replace_custom_block`, `load_chunk`, `break_solid_material`, `silent_place`.
- Chunk data, packet display, click boxes and collisions are the same as for a block placed by a player. The block is placed on the next tick; an unknown block, an unloaded chunk or an occupied spot gives a message on the console.

## Commands run by a click

The commands of an interaction (`interactions.<name>.command`, run by the player or by the console according to `command-source`) may use, besides `%player%` (the player who clicked) and PlaceholderAPI placeholders:

| Placeholder | Replaced by |
|---|---|
| `{x}` `{y}` `{z}` | the block coordinates the custom block was placed in (whole numbers; not where a gizmo moved the model) |
| `{world}` | the name of its world |
| `%customblock_x%` `%customblock_y%` `%customblock_z%` | where the block stands: the middle of its floor (decimals) |
| `%customblock_yaw%` | the way the block faces, in degrees, as its model is drawn (snapped to the `sides-count` of its file) |

For example `bdc animation play %player% open {x} {y} {z} {world}`. The same placeholders work in the place and break commands of a block.

A chair sits its player with SHSit, run by the console: `/shsit seat %player% %customblock_x% %customblock_y% %customblock_z% %customblock_yaw% 0.525 -0.194` (seat 0.525 above the floor, 0.194 back toward the backrest, the player turned like the chair).

A collision of a custom block is an invisible shulker that often stands in front of its click box (on a big model above all): a right click on it counts as a click on the nearest click box of that block (main hand only: the client sends one click per hand on a shulker).

## Blocks nobody breaks by hitting them

`breakable: false` at the root of a block file: no hit breaks its placed blocks, not even from an operator, who is told how to remove one instead (`protected.break` in `messages.yml`, with `%x%` `%y%` `%z%` `%world%`). `/bdc custom-block break <x> <y> <z> [world]` still removes it. Meant for characters and props other features rely on (quest NPCs, puzzle pieces).

The same holds for one placed block made unbreakable from its admin panel (below), and for the central block of a full block (`BLOCK_` models): hitting the central block no longer breaks a block its file or its panel protects.

`hit-clicks: true` at the root of a block file: a hit (left click) on one of its click boxes is a click on it, with the same commands, cooldown and checks as a right click, and never breaks it. Meant for something players strike together.

`hover-name: '&6Name'` at the root of a block file: the name the game draws above the block while a player aims at it, the way it draws the name of a named mob. It is the custom name (never shown for good) of the block's click boxes, so the server sends nothing more and computes nothing: the client does the rest, within its usual reach (3 blocks in survival). Legacy colour codes (`&6`, `&x&A&B&C&D&E&F`, `#ABCDEF`) apply. The name floats half a block above the top of the box under the crosshair. A file without the key (or with an empty one) has no hover name, and a block without a click box (no width and no height, as the building blocks) has nothing to aim at. Blocks already placed take it when their chunk loads, and `/bdc reload` (or `/bdc reload <block>`) updates the loaded ones; the log says `Updated the hover name of N click box(es) from their files`.

## Breaking a block takes several hits

In survival, a custom block breaks at the third hit (`break-hits.hits` in `config.yml`), the way a boat does: at each hit before the last one its model rocks, its top tipped away from the player around the middle of its floor, then swings back past its rest, forward again and comes to rest, smaller each time (8° at the first hit, 12° at the second), a hit sound plays and a few bits of a block fly off. The sound and the bits follow the kind of its break sound (`BLOCK_WOOD_BREAK` is `wood`: `block.wood.hit` and oak planks), from `break-hits.kinds`. Creative and spectator modes still break it at the first hit. Hits closer together than `min-ticks` count once, and the count starts again after `reset-ticks` without a hit or on another block.

At the root of a block file, `break-hits: 1` makes its blocks break at the first hit (a building block, as a vanilla block breaks), any other number its own count; `hit-sound: <key>` and `break-particle: <block>` give its own sound and bits.

Every check of a break comes first (`breakable: false`, an unbreakable block, the blocks-destruction option, regions, islands, the file's permissions): a player who may not break the block is told so as before and never sees it rock. A model something else moves at that moment (an animation, a loop, a spin, a `look-at`, an operator) does not rock; the sound and the bits still come. The rock is four poses sent to the players who see the block, which their clients glide between: one data packet per part of the model each time, nothing in between.

## Seeing a block before placing it

A player holding the item of a custom block in his main hand sees that block where a right click would place it, before placing it: its model at rest, outlined, sent to him alone, at the reach his game mode gives him (4.5 blocks in survival, 5 in creative). It stands and turns exactly as the placement would put it: the same block, the same face (a wall, or the floor in front of it for `vertical_with_horizontal`), the yaw snapped to the sides of its file. It follows his look, and turns with him.

- White outline where the block can be placed, red where placing it would be refused: a region or an island he may not build on (`place-cb`, `PLACE_CB`), `blocks-placement` and its permission, the permissions of the file, a full chunk (`max-entities-per-chunk`), an island that already holds as many decorations as its limit (below), a block in the way.
- Nothing is shown when the click would do something else: no block within reach, an entity closer than the block (a click box, a mob, a frame, an armor stand), a block that opens (a chest) unless he sneaks, a custom block already there, adventure or spectator mode, an open gizmo.
- Bedrock players (a name starting with `placement-preview.bedrock-prefix`, `.` by default, or a Floodgate UUID) see none: their client draws no outline, the model would look placed.
- `placement-preview` in `config.yml`: `enabled`, `color` and `refused-color` (`#RRGGBB`), `glide` (ticks the preview glides over when it moves, 2).

Cost: the players holding a custom block are looked at every tick, and only when they moved or turned (a still one every half second); the others every half second, or at once when they change the item held. A move sends the player alone one teleport per part, at most every two ticks. Measured after warm-up: about 3 µs a tick for a player standing with a custom block in hand, 9 µs for one turning his head all the time, nothing worth counting for the others. `/bdc animation stats` tells what the previews cost since it was last asked.

## Decorations per island

With SuperiorSkyblock2, the decorations a player may place on an island can be limited. Nothing placed is ever removed: an island above its limit keeps its decorations, moves them with the gizmo, and may place again once it holds fewer.

| `config.yml` | Default | |
|---|---|---|
| `island-decoration-limit` | `""` | Empty: no limit. A number, or a text with PlaceholderAPI placeholders read for the owner of the island the block is placed on, online or not (`"%shameliorations_valeur_decorations%"`). A text that does not give a whole number of 0 or more is told once in the console (`config.yml, island-decoration-limit: "…" gives "…"`) and leaves the island without a limit. |
| `island-decoration-excluded-folders` | `admin`, `import`, `arene`, `evenements`, `jake`, `blocs` | Folders of `custom-blocks/` whose blocks are not decorations: never counted, never refused. A block counts by the first folder its file is in (`custom-blocks/deco/noel/Sapin.yml` is in `deco`); a block whose file is gone does not count. |
| `island-decoration-limit-sound` | `BLOCK_NOTE_BLOCK_BASS` | Played to the player whose placement is refused (a Bukkit sound name or a Minecraft key, `none` for none). |

All three are read again at `/bdc reload`, and added to an older `config.yml` at start.

- A player right-clicking with a decoration on an island that already holds as many as its limit places nothing and keeps his item; he is told `island-decoration-limit.reached` of `messages.yml` (`{nombre}` decorations on the island, `{limite}` its limit; a `[/command]` is shown without its brackets and runs when clicked, `island-decoration-limit.command-hover` over it) and hears the sound above. His placement preview is outlined in red there.
- No limit outside the islands, on the spawn island, for a block of an excluded folder, or for those with `bdc.bypass.island-decoration-limit` (operators, and `bdc.bypass.*`). Blocks placed from the console (`/bdc custom-block place`) or by other plugins count but are never refused.
- The count and the placement are made together for one island: two players placing at once cannot both take its last place.

PlaceholderAPI (identifier `customblock`): `%customblock_ile_decorations%` is the number of decorations on the island of the player, online or not (0 without an island), as the limit counts them. The `%customblock_x%`… of block commands are not PlaceholderAPI placeholders and are left to the plugin.

How islands are counted. Placed blocks live in the data of their chunk, and most islands are not loaded: `packet-display-chunks.txt` keeps, beside each chunk the renderer lists, the custom blocks it holds by name (`world;x;z;Name=2,Other=1`, `world;x;z;` for none, `world;x;z;reset` for a chunk wiped while unloaded). A tally changes with each block placed, broken, moved or renamed and each chunk wiped (an island deleted), and is read again from the chunk itself each time it loads. An island counts the blocks of the chunks of its area whose name counts: sums held in memory, cheap and safe from any thread, the chunks kept by squares of 16 x 16 chunks so that an island looks only into the squares it spans. Which folders count is applied at that moment, so changing the excluded folders or moving a file needs nothing read again.

At start, the chunks listed without a tally (a file written before this version) are read once in the background: the saved data of each chunk is read by the server's own region file reader on its input/output threads, the chunk left unloaded (no block, entity or plugin event), 16 at a time; the main thread only asks. The log then says `Island decoration counts ready: N chunks, M decorations (…)`. On a copy of Opale's 503 island chunks: read in 1.6 s, the first 5 s after the start at 2.2 ms a tick on average against 1.6 ms with nothing to read (loading the chunks instead took 4.7 s at 20 ms a tick), and the same tallies as a scan of the region files. A server without that reader loads the chunks instead, two at a time. Chunks outside the island worlds, and chunks holding custom blocks the renderer never listed (old blocks of chunks not loaded since), are counted when they next load. An older plugin put back reads the file as before: the reset marks keep their form, a counted line is a key of no chunk to it.

## Breaking a model and taking its item by aiming at it

Those with `admin-aim.permission` (`config.yml`, `bdc.gizmo.admin` by default) act on a placed model by aiming at what it draws, the way the gizmo picks it, whether it has a click box or not (a decoration given none so that it never takes the clicks of a PvP arena):

- A swing (left click) breaks it as a hit on its click box would: its item drops unless in creative mode, its break sound plays, a file with `breakable: false` or a block made unbreakable from its panel is refused with `protected.break`, and the regions, islands and permissions of the file still decide.
- A middle click puts its item in the hand, as a middle click on its click box does (the one in the inventory, a new one in creative mode).

The model counts when the line of sight meets one of its parts (what each part really draws at rest, not the box around the whole model) within `admin-aim.reach` blocks (5), closer than the block or the entity the crosshair is on. A swing that hits a player or a mob stays a hit on him; a click on a block standing in front of the model stays on the block, and when the client starts breaking a block behind the model, the model is hit and the block is not damaged. While a gizmo is open its clicks are the gizmo's. A button held down breaks one model every `admin-aim.break-delay` ticks (5).

`admin-aim.break` and `admin-aim.pick` turn either off, `admin-aim.break-game-modes` lists the game modes a swing breaks in (survival and creative). The game client only tells the server of a middle click when its crosshair is on a block or an entity: in the air, use the copy button of the gizmo (below).

Nothing of it runs on any tick. A swing or a click of a player without the permission costs a lookup (whether a player has it is asked once a second); an administrator's swing or middle click looks only at the models he is sent close to him.

## The gizmo

Shift + right click on a custom block shown through packets, where the player may place and break custom blocks, opens its gizmo: arrows and squares move it, arcs turn and tip it, the white knob sets its size, the red button puts it back where it was placed. Its texts are in `messages.yml` (`gizmo`).

- With WorldGuard, the player must also be allowed to build there by WorldGuard itself, as for a block he would place or break: the `build`, `block-place` and `block-break` flags of the regions there and of `__global__`, the members of those regions, WorldGuard's own bypass (`worldguard.region.bypass.<world>`, operators while `op-permissions` is on). In a world whose `__global__` denies build, where no region applies for `place-cb` and `break-cb` to be read from, a click on a decoration then does what it does without the gizmo. A block dropped where this test fails goes back, as on another island.
- `bdc.gizmo.anywhere` (given to nobody by default, operators included) waives this WorldGuard build test alone: `place-cb`, `break-cb`, islands and the permissions of the file still decide.

- The tool is drawn after what the model really draws, at the size the block has: a flat item (a flower, a stick, a torch) counts one pixel thick however stretched, a head half a block. A small model gets a small tool (1 at least, 6 at most).
- The size bar goes from `gizmo.size-min` to `gizmo.size-max` of the file's size (`config.yml`, 75 % to 125 %), from `gizmo.admin-size-min` to `gizmo.admin-size-max` for those with `bdc.gizmo.admin` (10 % to 1000 %, logarithmic: 100 % in the middle). A block standing upright grows from its floor: it neither sinks into the ground nor floats. A tipped block grows around its middle.
- For those with `bdc.gizmo.admin`, the strip also has, from left to right: a cartography table that puts the block's item in their hand (the one in the inventory, else a new one, in any game mode), the command block of the admin panel (below), and at the right end a target that puts the tool on the block's click box.

### The gizmo of the click box

The target of the strip switches the tool between the model and its click box (its plate turns light blue); the hitbox page of the panel opens it there too ("Set with the gizmo"). On the click box the tool stands in the middle of the box and draws its outline, for its administrator alone:

- The arrows and squares move the box, by the same steps as the model (scroll while holding: 1/16 to 1 block; Shift + F: free; F: the model's axes or the world's).
- The white cubes on its sides set its width (its base stays square, around its middle), the one on its top its height (its floor stays). Their steps are the arrows'.
- A right click on a part puts back what it changes as the click box of the file has it (or the one around the model, for a file without any); the red button gives the block the click boxes of its file back.
- Each part dropped gives the block that click box: its hitbox is summoned again at once, as from the hitbox page. The box is the custom click box of the hitbox page (one box with a square base), now with an offset on x and z in the model's axes: it turns, grows and shrinks with the model.

## Settings of one placed block (admin panel)

What is set here belongs to ONE placed block, stored with it (`custom-block-settings` in its chunk data) and gone when it is broken: the other blocks of the same file keep what their file gives them. Permission `bdc.gizmo.admin` (op).

Open it with the command block at the left end of the gizmo's strip, or with `/bdc settings` aiming at a block (its click box, its central block or what it draws; else the block your gizmo is open on). Each click applies at once.

| Icon | What it sets |
|---|---|
| Size | 10 % to 1000 % of the file's size (`gizmo.admin-size-min/max`). Left/right click ±10 %, Shift + left click to type a value, Shift + right click back to 100 %. Click boxes and collisions follow. |
| View distance | How far players are sent this block, around it, above and below (counted in chunks around it, like `display.view-distance`). ±8 blocks, Shift + left click to type, Shift + right click back to the file's. |
| Loops | Stops the loop animations of this block (it stays at rest, fewer packets). |
| Breakable | Unbreakable: no hit breaks it, not even from an operator (who is told how to remove it). |
| Gizmo | Reserved to administrators: players who may build there can no longer move or turn it (they are told so). |
| Note | A note for the staff, shown in the panel and in `/bdc settings list`. |
| Click commands | Commands run when a player clicks this block, with `%player%`, PlaceholderAPI and `{x} {y} {z} {world}`. |
| Run by | The console (anything: tp, heal...) or the player who clicks (only what he may do). |
| File's commands | Kept, or replaced by the block's own. Shown only when the file has some. |
| Click animation | Plays, or not, the click animation of the file. Shown only when the file has one. |
| Cooldown | Per player, between two clicks that do something. Left click goes to the next of `gizmo.admin-cooldowns`, right click to the one before, Shift + left click to type a duration (`90s`, `5m`, `2h30m`, `1d`). From one minute on, the wait outlives restarts and the player is told how long is left (`cooldown.wait` in `messages.yml`). |
| Permission | The permission a player needs for his click to do anything (`placed-denied.interact` in `messages.yml` otherwise). |
| Hitbox | Opens the hitbox page (below). |
| Copy / Paste | Copies these settings to paste them on another block (the size is not copied; a click box drawn for another model is drawn again around the one it is pasted on). |
| Reset | Shift + click: the block follows its file again (its place and size stay: the red button of the gizmo puts them back). |
| Break | Shift + click: removes the block, even unbreakable, and gives its item to you. |

Values to type are written with a command the panel suggests in the chat, on the block whose panel you opened last:

```
/bdc settings size <percent|default>
/bdc settings view-distance <blocks|default>
/bdc settings hitbox <width> <height> [floor] [x] [z]   /bdc settings hitbox file|model|none
/bdc settings collision on|off
/bdc settings command add <command>      /bdc settings command remove <number>      /bdc settings command clear
/bdc settings cooldown <duration|none>
/bdc settings permission <permission|none>
/bdc settings note <text|none>
/bdc settings list [radius]              (blocks with settings within the radius, 64 by default; click a line to teleport)
```

The texts and icons of the panel are in `messages.yml` (`gizmo-admin`), its limits, cooldown steps and sounds in `config.yml` (`gizmo`).

### Hitbox page

The click boxes and the collision of this one block (the other blocks of the same file keep those of their file):

| Icon | What it sets |
|---|---|
| Click box of the file | The click boxes its file gives it (none for a file without any). |
| Custom click box | One box with a square base, in place of those of the file (or for a file without any). It starts as the file's box (around the file's boxes when it has several, else around what the model draws), runs what the file's first click box runs (its commands, its click animation) and grows, shrinks and turns with the block. Width, height, floor, offset X and offset Z (along the red and blue arrows of the gizmo, in the model's axes): left/right click ±0.1 block, Shift ±1; "Around the model", "Around the file's" and "Type the values" set it at once. |
| No click box | Nothing of it can be clicked nor hit by players: its panel opens again with `/bdc settings` aiming at what it draws, and its Break button removes it (or a swing of an administrator aiming at it). |
| Collision | The collisions of its file, or none (players walk through it). Shown only when its file has some. |
| See the hitbox | Draws its click boxes (white) and collisions (orange) for you alone, while the page is open and `gizmo.hitbox-outline.seconds` more (`config.yml`: particles, colors). |
| Set with the gizmo | Closes the page and opens the gizmo of the click box on this block (above). |

Values are in blocks as the block stands now (its size included), up to `gizmo.hitbox-max` (32). The entities are summoned again at once; a block one of whose entities is not loaded gets its new hitbox when it is next read.

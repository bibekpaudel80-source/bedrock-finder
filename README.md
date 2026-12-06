# Bedrock Finder (Fabric, Minecraft Java 26.3)

Client-side mod. Press **Right Shift** in the Overworld, mark a 6x6 bedrock pattern, enter the world seed, press **Search**.
It scans a 100,000-block radius (a 200,000 x 200,000 square) around where you stood when you pressed Search, tests all four
rotations, and lists every verified match. No server-side install, no commands.

## Status - read this first
| Part | State |
|---|---|
| Search engine (`dev.bedrockfinder.engine`, no Minecraft dependency) | Compiled and tested (`EngineSelfTest`, all pass) |
| GUI / keybind / seed check (`dev.bedrockfinder.client`) | **Written but NOT compiled.** It was authored against the 26.x Mojang-named API (`GuiGraphicsExtractor`, `extractRenderState`, `MouseButtonEvent`, `setScreenAndShow`, `KeyMappingHelper`); the build sandbox had no internet, so it could not be built against the real 26.3 jars. Expect to fix a few signatures. |
| Release JAR | **Not produced** for the same reason. Build it with `./gradlew build` -> `build/libs/bedrock-finder-1.0.0.jar` |
| Match against a real 26.3 world | **Not done.** Use the in-game seed check below. |

## Requirements
JDK 25, Gradle 9.6.0 (run `gradle wrapper` once, or open in IntelliJ), Minecraft 26.3, Fabric Loader >= 0.19.5, Fabric API 0.160.5+26.3 (verify at fabricmc.net/develop).

## Build / install
1. `gradle wrapper --gradle-version 9.6.0` (first time only), then `./gradlew build`
2. Copy `build/libs/bedrock-finder-1.0.0.jar` (not the `-sources` jar) into `.minecraft/mods/` next to Fabric API.

## How it works
* Since 1.18 the Overworld bedrock floor is: y=-64 always bedrock; y=-63..-60 bedrock with probability 80/60/40/20 %; y>=-59 never.
  Each block's decision is `positionalRandom.at(x,y,z).nextFloat() < p(y)` where the random factory is derived **only from the world seed**
  (`Xoroshiro(seed).forkPositional().fromHashOf("minecraft:bedrock_floor").forkPositional()`). It does not depend on chunk order or terrain,
  so it can be recomputed for any coordinate. See the javadoc in `BedrockNoise.java`.
* The 6x6 grid is one horizontal layer (choose Y = -63..-60 with the **Layer** button; -64 is always bedrock and carries no information).
  Selected cell = bedrock. **Empty = no bedrock** (exact match) or **empty = don't care** (toggle).
* Orientation: top view, north (-Z) up, east (+X) right. Reported X/Z is the north-west block of the 6x6 area. "Rot" = the degrees you must turn your
  pattern clockwise to equal the world.
* Search: every X/Z origin in the square is examined (nothing skipped). Each block column of the layer is hashed once, 64 columns are packed
  into a word, and 59 origins x 4 rotations are tested per row with bit operations; strips run on a thread pool (cores-2, min priority).
  Every match is re-checked with a separate reference implementation before it is shown as VERIFIED.
  Measured on a single 1-CPU sandbox: ~107 M positions/s, i.e. the full 100k-radius scan is ~6 minutes on one core and roughly
  `6 min / (cores-2)` on a typical desktop.
* Sparse patterns match by chance very often (a 6x6 pattern at y=-60 carries only ~26 bits). The loading screen warns when thousands of
  chance matches are expected; at most 200,000 matches are stored (the screen says so if that cap is hit; the counter keeps counting).

## Seed validity (multiplayer)
The seed must be the server's real world seed, and the server must use vanilla Overworld generation. Before searching, the mod compares the seed's
prediction against the bedrock blocks the server has actually sent you (chunks near you, y=-63..-60). >= 99.5 % agreement = confirmed;
less = search refused with an explanation (a wrong seed agrees only ~70-85 %). If too few chunks are loaded the search runs with a warning.
Modified worldgen (datapacks, mods, some plugins) can invalidate predictions; this cannot be detected beyond that check.
The mod never contacts the server beyond normal gameplay and never reads other players' data.

## Testing
1. Engine: `./gradlew engineTest` (or `javac` the `engine` + `test` dirs and run `dev.bedrockfinder.engine.EngineSelfTest`). Checks: fast path == reference path,
   per-layer densities 80/60/40/20 %, rotation algebra, exhaustive scan-vs-naive equality with a planted rotated pattern, throughput.
2. In game (this is the real correctness test for 26.3): create a singleplayer Overworld with a known seed, `/tp @s 0 -60 0` in creative (or dig down), press
   Right Shift, enter the seed, mark any pattern you can see on the floor, Search - your location must appear (right rotation) in the results.
   Then repeat with a deliberately wrong seed: the search must be refused.
3. Keybind: Options > Controls > Key Binds > Bedrock Finder.

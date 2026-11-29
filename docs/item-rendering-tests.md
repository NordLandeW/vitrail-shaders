# Comparing item rendering with Iris

The gallery isolates the skeleton's bow and follows the same item through entity equipment, displays and first-person rendering. Run each scene on Minecraft 26.2 and 26.3 with iterationRP Alpha 0.8.22 and Complementary Unbound r5.9.3. Use the same game version, shader ZIP, saved shader options, resource-pack order, FOV, resolution and starting save for both renderers. Record the GPU backend with the captures.

Keep `iris-pipeline.tsv` next to the Iris frames. The comparators require a matching render ID, an active pack, the fallback flag cleared, the concrete `IrisRenderingPipeline` class and a consistent pack name for every frame. When the disposable instances are available, they verify the actual Vitrail Vulkan pack draw and compare the shader ZIP hash, shader settings, resource-pack order and enabled resource-pack contents.

For a negative control, clone the same prepared Iris instance and set
`enableShaders=false` in the clone's `config/iris.properties`. Record the same
camera sequence in both. The disabled capture must report `VanillaRenderingPipeline`,
`inUse=false` and `fallback=false` on every frame. Use the original pack ZIP and
its saved settings for the enabled reference. Keep diagnostic shader captures
alongside their own matching reference.

```console
python tools/iris_capture.py iris-enabled/capture iris-disabled/capture
```

This checks the per-frame pipeline state against the PNG render IDs in each
run, then compares camera poses, resolution, scene commands, shader settings
and enabled resource packs across the two runs.

## Gallery

The invisible level-13 light blocks at Y=282 illuminate the rows of exhibits.
They exercise a separate path from the sky. With iterationRP, check the light
on the opaque wall behind the skeletons as well as on the bow. The pack collects
these light sources into its 3D texture during the shadow geometry pass.

Use the [private desktop and frame recorder](temporal-tests.md). In a disposable world, run [pool.commands](../tools/temporal-fixture/features/pool.commands) followed by [items.commands](../tools/temporal-fixture/features/items.commands). Save and close the prepared world. Clone it for each run. In the clones execute the player, weather and time setup while retaining the saved blocks and entities. Constructing the room during capture can leave old section meshes visible after the server has already written the new blocks.

Set `-Dfixture.ground=280 -Dfixture.scene=items -Dfixture.count=96`. Use uncropped images and retain `poses.csv`. The camera faces south at four stations for 24 renders each.

| Renders | Scene | What to look for |
| --- | --- | --- |
| 1-24 | Three skeletons carrying no item, an ordinary bow, and a left-handed bow with enchantment glint | The ordinary bow should follow the hand. Compare the left-hand transform and glint separately. Inspect the sky outside the bodies for a displaced mesh. |
| 25-48 | Zombie with sword, shield and armor, pillager with crossbow, armor stand with a glass block, torch and helmet | Compare generated item sprites, the shield model, offhand transforms, armor layers, translucent blocks and illumination. |
| 49-72 | Dropped diamond sword, bow on an item display, bow in an item frame | Check the item display and frame separately from the frame backing. Compare the rotating drop over the interval. |
| 73-96 | Chest, sign with glowing letters, campfire with smoke, stained glass and leaves | Compare block-entity geometry and text, cutout and translucent terrain, fire and particles. Smoke varies with simulation time. |

For full modpacks with gradual exposure adaptation, set the same JVM argument (for example `-Dfixture.warmupSeconds=90`) on both clients. Inspect the per-frame variation before attributing a brightness change to the equipped item.

With a real shader pack, `--wall-light` measures a fixed patch of light-gray concrete above the first skeleton. It projects the patch from the recorded camera and FOV, and computes its median display luma (0-255) over frames 9-24 of each gallery cycle. The report includes the median and the 10th-90th percentile for each renderer, for both armed and empty captures when available. A difference greater than five luma units and 20% of Iris's median triggers review. The gallery saves contain level-13 `minecraft:light` blocks, so this check also exercises lighting from invisible block geometry.

For the bow control, run the identical scene from another clone and append [items-empty.commands](../tools/temporal-fixture/features/items-empty.commands) to the player setup. This clears the middle skeleton's main hand. Record one armed and one empty capture per renderer.

```console
python tools/compare_item_frames.py iris-armed/capture vitrail-armed/capture --iris-empty iris-empty/capture --vitrail-empty vitrail-empty/capture --sky-artifacts --wall-light
```

The checker projects each subject's world-space bounds using the recorded pose and vertical FOV. It reports bidirectional edge coverage within two pixels and RGB error for each subject. For the central bow it subtracts settled median images within each renderer, estimates noise from the two unchanged skeletons, and compares the remaining silhouettes. A missing Iris control signal or a large shape discrepancy triggers review. The sky check searches above the wall for locally dark pixels that persist across at least three quarters of settled renders and records their bounds when the Iris frames differ. Supply `--fov` in degrees if `options.txt` is unavailable.

For an unlit silhouette check, build the diagnostic packs with `tools/build_item_probe.py`, select `item-albedo.zip` and enable `item-markers.zip` above the normal resource packs. Use `--item-markers` to compare the coloured bow, crossbow and sword pixels in seven placements. On 26.3 a separate `item-foil.zip` run with [items-foil.commands](../tools/temporal-fixture/features/items-foil.commands) uses fixed item displays for a glinting sword, a glinting clock and an ordinary clock. With `--inline-foil` the red channel identifies `mc_hasGlint()` and green records `mc_sampleGlint().b`. The ordinary clock is the negative control.

## Third-person skeleton attack

For a close view of the monster, run [mob-bow.commands](../tools/temporal-fixture/features/mob-bow.commands) after the pool setup and use `-Dfixture.scene=mob-bow -Dfixture.count=144`. The stationary skeleton equips an ordinary bow. The fixture uses the same item-use and ranged-attack methods as its bow AI, holds it at full draw for at least 16 observed renders, then shoots the armor stand behind the camera. The client records the equipped item, aggression, active item, use ticks and arrows owned by the skeleton in `mob-bow.csv`.

```console
python tools/compare_mob_bow.py iris-mob/capture vitrail-mob/capture --sheet skeleton-attack.png
```

The comparison aligns the idle, drawing, full-draw and released states and requires a client-side arrow with the correct owner. The saved crop sheet uses the same world bounds for both renderers.

## First person

Prepare the wall from [held-view.commands](../tools/temporal-fixture/features/held-view.commands), following the pool setup. Save and close this world before copying it into both clients. When replaying the player setup in a copy, skip the `fill` and `setblock` commands. Use creative mode and the fixed player pose specified by those commands. The checker verifies the dark wall against clear sky in both captures to catch stale terrain meshes before comparing the hands.

| Scene | Frames | Additional setup | States |
| --- | --- | --- | --- |
| `held-view` | 256 | Copy [held-view.events](../tools/temporal-fixture/features/held-view.events) to `capture/events.txt`. | Ordinary bow, glinting sword, compass with shield, then glass with torch. |
| `use-bow` | 192 | Leave the event file empty. | Fully drawn during warmup, then released and drawn again. |
| `use-shield` | 192 | Append [held-shield.commands](../tools/temporal-fixture/features/held-shield.commands) and leave the event file empty. | Shield raised in the off hand, lowered, then raised again. |

The recorder exercises the game's Use action through the isolated client's key binding. Each render records both hand items, the active item, its hand and elapsed use ticks in `held.csv`. The checker selects fully drawn bows and raised shields from those game states, allowing the two clients to tick at different rates. When the Vitrail instance log is present, it also checks which shader programs recorded hand draws.

```console
python tools/compare_held_frames.py held-view iris-held/capture vitrail-held/capture
python tools/compare_held_frames.py use-bow iris-bow/capture vitrail-bow/capture
python tools/compare_held_frames.py use-shield iris-shield/capture vitrail-shield/capture
```

Compare the state changes as well as the final images. Drawing a bow changes FOV. The hold/release comparison estimates this zoom from the static wall and registers the background before measuring the moving hand. Transparent surfaces, night exposure and particles can affect RGB error even when outlines agree.

The checker compares each equipment swap and both holds against the released pose. It flags changes with less than 80% bidirectional mask agreement within two pixels, or with less than half as many changed pixels in one renderer. These thresholds apply to the isolated first-person scene.

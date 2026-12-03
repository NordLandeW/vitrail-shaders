# Multi-frame shader pack tests

## Fixture and capture

Use copies of one creative flat Overworld. Build a 32 by 32 pool of source water,
four blocks deep, with a shallow stone shelf on the left. Put a white wall with
alternating black pillars and one red pillar on the far bank. Leave a solid grey
patch on the near bank in view. A reflection losing the red pillar for one frame
is identifiable even when the waves keep moving. Include an opaque block and its
cast shadow in the iterationRP view. Set clear weather and a fixed sun angle that
shows the shadow. Keep the HUD, hand, view bob and automatic camera changes off.
Save the position, yaw and pitch. Start the crossing runs looking along +Z at
x=15.75, with the pillars visible near the centre of the water.

For a repeatable layout, these commands build the fixture in empty space above
a disposable flat world. Run them in that world with commands enabled. Use the
same save for each renderer. The platform holds the camera at the water's edge.

```text
/fill 0 95 0 31 95 31 minecraft:stone
/fill -1 96 -1 -1 99 32 minecraft:stone
/fill 32 96 -1 32 99 32 minecraft:stone
/fill 0 96 -1 31 99 -1 minecraft:stone
/fill 0 96 32 31 99 32 minecraft:stone
/fill 0 96 0 31 99 31 minecraft:water
/fill 0 96 0 9 98 31 minecraft:stone
/fill 8 99 12 8 104 12 minecraft:stone_bricks
/fill 0 100 32 31 107 32 minecraft:white_concrete
/fill 10 100 32 11 107 32 minecraft:black_concrete
/fill 15 100 32 16 107 32 minecraft:red_concrete
/fill 20 100 32 21 107 32 minecraft:black_concrete
/fill 5 99 -8 25 99 -2 minecraft:smooth_stone
/tp @s 15.75 100 -4.5 0 9
/weather clear
/time set 3000
```

Freeze the daylight and weather cycles for the run. For the waterline test move
over the water before descending. Use the same starting eye height and look angle
in both clients.

Compare the same game version, pack ZIP, pack option file, resource packs, scene,
window size, FOV, render scale, frame cap and render distance under Iris and
Vitrail. Record the renderer build, GPU, driver, actual resolution, frame times and
pack options with each run. Repeat the baseline three times per renderer to
measure normal variation. The reported setup uses 26.3, Complementary Unbound
r5.9.3, world-space reflections enabled, colored lighting 512 and detail quality 3.
Keep that preset as one run and make the shipped defaults a separate run.

Collect one final RGB image per rendered world frame, with its original render
ID. A recorder that samples the desktop on a timer can repeat or drop frames,
which invalidates parity measurements. Record the pack's frameCounter and camera
position alongside the render ID when checking parity or a block crossing.
Keep startup and steady-state sequences separate. Use short GPU captures around
identified events for the intermediate images. At the selected draw, export each
texture with the same mip and slice on both sides. [RenderDoc texture export](https://renderdoc.org/docs/python_api/examples/renderdoc/save_texture.html)

### Running captures while the workstation is in use

Launch the client JVM directly on a separate desktop. On Windows the
[capture launcher](../tools/windows_test_desktop.py) creates a private desktop
and keeps it inactive from startup through shutdown. It requires Python with
pywin32. Run it from the capture instance directory and pass the same Java
executable and argument file as the fixture uses, for example

```console
python path/to/tools/windows_test_desktop.py --log client.log --timeout 180 -- java @client.args
```

If creating that desktop fails, stop the run or use a separate GPU machine.
A hidden game window on the active desktop still moves the user's pointer.
For test-only input hooks, 26.3 warps the pointer in both
`InputConstants.grabMouse` and `releaseMouse` and also updates the SDL window
grab. On 26.2 cover both modes of `InputConstants.grabOrReleaseMouse`. Drive
camera movement inside the fixture. Offline frame analysis needs only the PNGs.

### Building and driving the capture mod

Build the fixture against the library classpath of the target client
using Java 25. The input file is a JSON array of absolute JAR paths, including
Minecraft, Mixin and LWJGL. Supply it separately for each game version.

```console
python tools/build_temporal_fixture.py 26.3 classpath.json capture-fixture.jar --javac javac
```

For a NeoForge run, pass `--neoforge-loader path/to/loader.jar` using that
installation's FML loader and include the runtime's mergetool API JAR in the
classpath for its distmarker types. This includes the JavaFML entry point and Mixin
registration in the fixture. Install the resulting JAR in a disposable instance. Under its game directory, create
`capture/commands.txt` containing the setup commands above without the leading
slash. Run the teleport as `tp AuditPlayer ...` for an offline test player
named AuditPlayer. The integrated server executes the commands. Set the game
to quick-play the copied single-player save, then use the private-desktop
launcher above. Each capture requires a new output directory.

Use `-Dfixture.scene=static`, `cross`, `block`, `control`, `turn`, `waterline`, `sign`, `beacon`,
`resize` or `reload`. The animation repeats every 96 captured renders. `fixture.count`
defaults to 240, and `fixture.ground` defaults to the pool platform at y=100.
For the underwater path, add `gamemode spectator AuditPlayer` after building
the scene. Optional `capture/events.txt` lines take a one-based captured frame
count, a space and a server command to send immediately after that frame.
The effect of a server command can appear a later frame when the client updates.
The `reload` scene requests a client resource reload one third of the way
through capture, waits for completion, and writes the render ID to
`capture/reloaded.txt`. Analyze the pre- and post-reload segments separately.

### Glass outlines and refraction

The [glass fixture](../tools/temporal-fixture/features/glass.md) supplies yellow stained-glass
blocks and panes with an opaque reference. Use its `glass` and `glass-unselected` scenes to
compare selected outlines and moving glass interiors against Iris with matching pack settings.
This fixture keeps the HUD visible for natural block selection and captures before HUD drawing.
Its per-frame selection record distinguishes an actual selected outline from a missing or stale
hit result; validate that record as well as the rendered frames.

### Shadow composites, tessellation, materials and signs

The [item gallery and first-person fixtures](item-rendering-tests.md) cover equipment, item displays, transparencies, item use and Iris pipeline verification.

Build the diagnostic packs with Python and Pillow.

```console
python tools/build_feature_fixtures.py build/feature-fixtures
```

Set the game window to 640 by 360 and pass `-Dfixture.ground=280` and
`-Dfixture.count=96`. Copy [pool.commands](../tools/temporal-fixture/features/pool.commands)
to the disposable instance as `capture/commands.txt`. Use the same saved world
and options for both renderers.

| Run | Shader pack | Scene and setup |
| --- | --- | --- |
| Shadow composites | `shadow.zip` | Use the static camera. |
| Tessellation | `tess.zip` and `tess-no-geometry.zip` | Use the static camera. Run both packs to exercise each evaluation output path. |
| Animated PBR | `pbr.zip` | Append [pbr.commands](../tools/temporal-fixture/features/pbr.commands) to the setup file and enable the generated `materials.zip` resource pack. Start with the wall saved in the world. Set Sodium's `animate_only_visible_textures` to false on both renderers. Use the static camera. For a separate reload run use `-Dfixture.scene=reload -Dfixture.count=144`. |
| Signs | iterationRP Alpha 0.8.22 and Complementary Unbound r5.9.3 | Append [sign.commands](../tools/temporal-fixture/features/sign.commands) and use `-Dfixture.scene=sign`. The camera circles the signs and pauses facing each side. |
| Beacons | `beacon.zip`, `beacon-fallback.zip` and iterationRP Alpha 0.8.22 | Append [beacon.commands](../tools/temporal-fixture/features/beacon.commands) to create the iron bases, white beam and red glass. Save the prepared world and copy it for both renderers. Use `-Dfixture.scene=beacon` for the level-to-sky camera sweep. |

After capturing on both renderers, run the checker with Python, NumPy and Pillow.
Use
`tess` for both tessellation packs and `sign` for both real shader packs. The
reload checker verifies a complete material cycle on each side of the reload
and reports how many renders elapsed before the wall reappeared.

```console
python tools/compare_feature_frames.py sign iris/capture vitrail/capture
python tools/compare_feature_frames.py sign-color iris/capture vitrail/capture
python tools/compare_feature_frames.py beacon iris-probe/capture vitrail-probe/capture
python tools/compare_feature_frames.py beacon-itrp iris-itrp/capture vitrail-itrp/capture --beam-mask iris-probe/capture --caster-log vitrail-itrp/logs/latest.log
```

The sign route checks the positions of front magenta and back blue lettering.
`sign-color` also compares the amount and strength of magenta on the glowing
oak sign and the ink contrast on the plain warped sign. Save the two signs
with their text before making the two renderer copies. Omit the `fill` and
`setblock` commands when loading the saved scene. The pool sets the daylight
clock to 3000. Append `sign-night.commands` for the 18000-tick comparison.

For a material-level check, build an instrumented copy of the real
Complementary Unbound r5.9.3 pack and select the same generated archive on
both renderers. Append `sign-control.commands` to spawn a separate text
display alongside the signs. Keep the sign route and record 96 frames.

```console
python tools/build_sign_probe.py ComplementaryUnbound_r5.9.3.zip sign-inputs.zip
python tools/compare_feature_frames.py sign-inputs iris/capture vitrail/capture
```

The probe reads the sign board's terrain material ID, the glyph's block entity
ID and lightmap, and a marker set inside Complementary's own sign material
branch. It checks that ordinary display text stays on the entity pass without
inheriting the sign ID. Set `mixin.features.render.gui.font=false` in the test
instance's `config/sodium-mixins.properties` and repeat to exercise
Minecraft's ordinary vertex builder. Check the launch log for the disabled
`font.BakedGlyphMixin` before counting that run.

For iterationRP at night, record one session with `sign-night.commands` and one
with `sign-lit-night.commands`. The latter places four froglights in the floor
beside the signs. The unlit magenta face can fall below the colour threshold
in Iris itself. The following check uses the matching diagnostic Iris frames
to locate glyphs and neighbouring wood independently of their final colour.
It reports how many front and back views meet the usual visibility threshold,
the centre offsets in those pairs, and RGB and chroma contrast at the two
stationary camera poses.

```console
python tools/compare_feature_frames.py sign-low-light iris/capture vitrail/capture --sign-mask iris-sign-inputs/capture
```

To record the same view with both beams off, clone the powered fixture and apply
[beacon-off.commands](../tools/temporal-fixture/features/beacon-off.commands).
It replaces the central iron block below each beacon. Use `-Dfixture.scene=beacon-off`
for the clone. Recording starts after both beacon block entities are loaded and
their beam sections are empty. The powered and unpowered fixtures follow the
same camera path, so the receiver surfaces can also be compared.
Pass `--unpowered iris-off/capture vitrail-off/capture` to the `beacon-itrp`
comparison. It measures the change on the rear wall and near stone floor when
the beams are powered, with the Iris result as the reference for scene noise.

The beacon diagnostic marks fullbright pixels at the block entity render stage.
Its deferred pass changes the core marker in colortex4. The halo writes a second
marker to the published target afterwards. Run the same comparison on the
fallback pack, which supplies only `gbuffers_textured` for the beam. The iterationRP
comparison uses the diagnostic Iris silhouette to locate both beams and measures
their positions and contrast against adjacent sky at each camera pose. The caster
check uses the same session's draw log. It requires a solid terrain shadow draw
and both camera beam draws, and flags either beam layer entering the shadow map.

Capture starts after 120 renders and seven seconds of warmup. The nine
`poses.csv` fields are render ID, eye X/Y/Z, monotonic nanoseconds, yaw, pitch,
render width and render height. `fixture.downsample=4` scales the completed
readback to one quarter of each dimension before writing the PNG. The recorded
width and height still describe the actual render. Use `fixture.crop=x,y,w,h`
with `fixture.downsample=1` for a native-resolution reflection region at a
lower PNG encoding cost. `-Dfixture.hud=true` takes the image after the HUD.
For the overlay test, place the player underwater in a roofed room, render a
constant grey final colour and capture three presets with both overlays off,
only `underwaterOverlay` on and only `vignette` on. Keep the game's vignette
option enabled. Measure the same corner and centre in each capture. `complete.txt` is written
after every requested PNG has reached disk. It gives the number of contiguous
segments. If world renders were skipped, `gaps.csv` records the last render
ID before and the first after each gap. Compare frames within a segment.
The fixture then closes the client.

## Scenes and failure criteria

| Pack and scene | Sequence | What to check |
| --- | --- | --- |
| iterationRP Alpha 0.8.22, cold entry | Start with an empty Vitrail shader cache in a test instance. Enter the fixture and keep the first 120 world frames. After warmup, record 120 more. Repeat on warm cache and after switching Complementary to iterationRP in-world. | A refusal of the active terrain or shadow geometry program fails the run immediately. Require a real solid terrain draw through the pack, populated shadow depth for the pillar and a visible shadow on the shelf. Observe both while turning and returning to the saved view. A final pass and a water draw can succeed during this failure. |
| Complementary, camera at rest | Hold the view still, warm up for 120 frames, then capture 240. Use separate crops inside the reflected pillar, ordinary water and the dry control patch. | Measure 1-, 2-, 4- and 8-frame differences. Look for the pillar disappearing and returning, or water alternating between states outside the repeated Iris baseline. The dry crop measures whole-frame changes. Keep the original waves, dithering and TAA in the first run. |
| Complementary, crossing a voxel boundary | With yaw and height fixed, take the camera from x=15.75 to 16.25 and back. Hold 32 frames at each end and repeat eight times. As a control repeat the same motion from 15.20 to 15.70 and back. Repeat on a non-chunk boundary from 14.75 to 15.25 to separate voxel and chunk boundaries. | Mark the rendered frame where floor(cameraX) changes in either direction. At that frame and its two neighbours, inspect the reflected pillar and both reflection volumes. Compare with the same direction and camera position on Iris. A one-frame displaced hit that recovers while stationary is a candidate anchor error. |
| Complementary, reflection leaving the screen | Rotate in place until the source pillar leaves the viewport while its reflection remains in the pool. Hold 64 frames, rotate back and hold 64. Repeat from one recorded camera path. | Inspect the transition between screen-space and world-space reflection. A disappearing hit with unchanged occupancy in the reflection volumes points downstream. Compare the water draw and the composite before examining the final TAA result. |
| Complementary, crossing the waterline and resetting history | Descend through the water surface, hold submerged for 64 frames and rise out. In separate stationary runs reload the pack and resize the window. Retain the last 32 frames before each event and the first 120 after. | Inspect depth before translucents, depth after water, and the first frame on which each history buffer is read. Compare settling time to Iris. Repeated flashes after settling, or a history read containing the previous scene after reload, merit a separate report. |

Test one change at a time from the reported Complementary preset. First change
`WORLD_SPACE_REFLECTIONS` from `1` to `-1`. Separately test `TAA_DEFINE=0`
and `WATER_REFLECT_QUALITY=-1`; restore the original preset between trials.
Record whether each change also switches off a dependent program in the pack.
For iterationRP, use the saved options including `PARALLAX_MODE=1`, then the
defaults. Run the geometry test separately on 26.2 with a geometry-capable
device. It exercises a different pipeline implementation.

## Tracing a flash

On the reported Complementary run, deferred1 writes colortex5 ALT and water binds
that half through gaux2. Check the output at the end of deferred1, the opaque
depth snapshot (depthtex1) and the value at the reflected UV. Water also binds a
pre-draw copy of colortex6. The pack's selection-outline read of that texture is
conditional; check the active branch before treating the copy as a cause. Follow
the water outputs, including colortex4 and colortex8 for the reported preset,
through the half-resolution composite. That pass reads the reflection histories
in colortex1 and colortex7. Composite1 combines the result and composite6 uses
colortex2 for TAA. Disabling final TAA still leaves a temporal reflection stage
to inspect. Once an intermediate differs, compare its last writer and its
actual reader on those same frames.

For a moving camera, compare the shadow-stage writer's camera block with the
composite reader's. Complementary stores one material per cell in wsr_img and
one occupancy value per four cells per axis in wsr_lod_img. Its reflection ray
tests the coarse grid before the fine grid. The Vitrail session log reports that
both retain the frame that filled them. Check a fixed world-space pillar in both
grids across a boundary. A crossing can change the fine index by one while the
coarse index stays unchanged. For a stationary flash, start with another
candidate: shadowcomp alternates its floodfill image by frameCounter parity.
Record the half written by compute and the half sampled by lighting for the same
frame. These are predictions to test independently.

For example, take the centre of the pillar block at world x=15. With a 512-wide
reflection volume and camera x moving from 15.875 to 16.0, its fine-grid x changes
from 256 to 255 and its coarse-grid x from 64 to 63. For the adjacent block at
x=16, the fine index changes from 257 to 256 while its coarse index stays at 64.
This address calculation predicts where to probe without requiring any particular
wave or lighting pattern. Visibility still depends on the actual contents and ray.

## Measuring stationary captures

For the Complementary waterline regression, clone a saved pool with the striped shore wall for each renderer. Apply [waterline.commands](../tools/temporal-fixture/features/waterline.commands), set the daytime to 3000 and record two cycles with `-Dfixture.scene=waterline -Dfixture.ground=280 -Dfixture.count=192`. Use uncropped 640x360 frames. The checker measures the reflected stripe contrast, the four surface crossings, and adjacent-frame changes while the camera holds or moves.

```console
python tools/compare_waterline.py iris-water/capture vitrail-water/capture --sheet waterline.png
```

With Python, Pillow and NumPy available, put lossless 8-bit RGB or RGBA images
named `frame_<render ID>.png` in one directory per sequence. Use the same
two disjoint, top-left-origin rectangles for repeated stationary runs. For example,
if these rectangles are inside the water and dry bank in the chosen view, run

```console
python tools/temporal_frames.py capture --water 320,300,80,40 --control 80,310,64,40 > changes.csv
```

Each cell is the mean absolute per-channel RGB difference, in 8-bit levels,
between a frame and the frame 1, 2, 4 or 8 renders earlier. A two-state signal
gives large lag-1 changes and small lag-2 changes. Compare per-frame peaks as
well as medians against the three reference runs; one flash can disappear from
a sequence median. Confirm a flagged frame by viewing it between its neighbours.
An entirely frozen capture also gives zeros. Verify elapsed render IDs and moving
water against the original capture. During camera motion, track the same world
feature or compare event-aligned images at matching poses; a fixed crop measures
camera motion too. Analyze each side of a resize separately.

## Sky and moon phases

Use the matching `sky-*.commands` setup from the [fixture scenes](../tools/temporal-fixture/features), then record 96 uncropped frames from the same fixed position in each renderer. Pass the expected time and weather with `--state day`, `sunset`, `night` or `rain`. The checker compares the sky and ground separately and verifies the saved world state.

```console
python tools/sky_compare.py sky iris-day/capture vitrail-day/capture --state day
python tools/sky_compare.py full-moon iris-full/capture vitrail-full/capture --client-jar minecraft-26.3.jar
```

Repeat the second comparison with `quarter-moon` and `new-moon`. The game JAR from the captured Minecraft version supplies the reference moon sprites for the texture comparisons.

The night check also measures persistent star positions after subtracting the local sky background
from the 96-frame median. It reports matches in both directions within one pixel. For BSL v10.1.5,
apply `sky-bsl-wind.commands` and its matching events and capture 256 frames. The scene includes
short grass and oak leaves at x=1,200,007.5 and z=−799,999.5. The derived wind probe evaluates the
pack's own animation at 640 equally spaced times for each row of grass or leaves, at the origin
and at those distant coordinates. Select the generated `wind-probe.zip` in each renderer and
capture 96 frames with the fixed `sky-day.commands` camera before running `compare`.

```console
python tools/sky_wind.py foliage iris-foliage/capture vitrail-foliage/capture
python tools/sky_wind.py build BSL_v10.1.5.zip wind-probe.zip
python tools/sky_wind.py compare iris-wind-probe/capture vitrail-wind-probe/capture
```

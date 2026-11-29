# Shader pack correctness on 26.2 and 26.3

## iterationRP Alpha 0.8.22

The original 26.3 Fabric capture contained 26 distinct RGB colours on its first frame.
Iris 1.11.7 rendered the pool, pillars and sky in the same world. Two independent
failures explained the Vitrail image. RenderPearl linked vertex directly to fragment
even when the pack needed a geometry stage. The fullscreen compatibility shader
also read explicitly declared `vaPosition` and `vaUV0` from constant inputs. This
collapsed the triangles in the passes that assemble the final image.

26.3 now compiles, links and binds a native geometry module on supporting devices.
Resource visibility includes the stage and each emitted vertex receives the clip
depth conversion. The fullscreen shaders receive the quad's positions and texture
coordinates. Resource names such as `minecraft:textures/atlas/blocks_s.png` resolve
to the live stitched PBR atlas. On 26.2 the existing native geometry path shares
the corrected shader translation.

With the saved pack options and SPBR, both game versions submitted the terrain
and shadow draws and captured 64 consecutive frames of the same recognizable
scene on Fabric. NeoForge 26.2.0.82 and 26.3.0.16-beta also rendered both
packs for 48 frames each in the same fixture. A corrected 26.3 frame contains about 26,400 distinct RGB colours.
That count detects the original collapse. It does not assess material accuracy.
The offline linker and SPIR-V validator covered 262 Overworld program cases
across both game versions, both packs and their default and saved options.
Both packs also completed 96-frame in-world resource reload runs on 26.3 Fabric
at their defaults. A 360-frame saved-preset sequence switched from iterationRP
to Complementary and back using the same settings operations as the pack menu.
The returning iterationRP frame showed the original terrain and reflections.
A separate 320-frame Complementary run visited a marked glowstone courtyard
in the Nether and returned to the pool. Both dimension-specific programs drew
the landmarks on Vitrail and Iris. Travel and resource reload introduce gaps
in recorded world renders, so their transition pairs were excluded from water
change measurements.

### Beacon beams

The old Fabric build drew a dark line away from the beacon. Both 26.2 and 26.3
now draw the white and red-glass beams from their bases throughout a 96-frame
camera sweep with the saved iterationRP options and SPBR. At 2562 by 1442 on
26.3, the largest per-frame median centre difference from Iris was 0.43 pixels
for red and 0.56 pixels for white. The surrounding sky was brighter on Vitrail.
The median red-minus-blue contrast against adjacent sky measured 86% and 78%
of Iris for the two respective beams.

Those measurements covered the camera pass. A later iterationRP session
recorded both beam layers drawing into the shadow map, which let the light
column cast a shadow on nearby surfaces. Iris 1.11.4 on 26.2 and 1.11.7 on
26.3 cancel the shared beam submission during shadow rendering. Vitrail now
does the same before either layer is queued.

A diagnostic pack tested both the dedicated beam program and its textured
fallback. With the same saved world on both renderers, both the opaque core
and the blended halo appeared on every frame. On 26.3 a separate 480-frame run
removed and replaced the white beacon while the red one remained visible. Some
26.3 diagnostic runs that constructed the whole scene during world startup
recorded no beam draw. The cause of that startup discrepancy is unresolved.
[Reproducing the beacon comparison](temporal-tests.md)

## Complementary Unbound r5.9.3

The saved preset enables world-space reflections, colored lighting at 512,
detail quality 3 and SPBR. The renderer now draws terrain and entities from
the light's visibility tree before shadow compute and prepare. Sodium keeps
separate section lists and draw batches for the camera and light. Restoring
the camera state also restores its prepared GPU commands on 26.3.

The following 26.3 Fabric captures compare Vitrail on Vulkan and Iris 1.11.7 on
OpenGL on the same RTX 5080. Daylight, weather and the camera path were fixed.
The reflection metric is the mean absolute difference per RGB channel between
adjacent frames in the selected area, expressed in 8-bit levels.

| Capture | Iris | Vitrail |
| --- | --- | --- |
| Five block-boundary crossings in 240 frames at 640 by 360, reflection change at the crossing, 95th percentile | 1.028 | 1.109 (1.216 on the previous build) |
| Five crossings at 2562 by 1442 with full PNG readback, same statistic at the crossing | 3.512 | 3.367 |
| Turn through 65 degrees, registered pillar region while moving, 95th percentile over 24 matched pairs | 6.145 | 5.739 |
| Five waterline crossings in 240 native-resolution frames, numbered from zero | 34, 69, 130, 165, 226 | 34, 69, 130, 165, 226 |

A further 26.3 run used a copy of a 32-chunk modpack world at its saved riverbank
position and native 2562 by 1442 resolution. Among 119 adjacent pairs of reduced
images, the far-bank reflection crop's 95th-percentile changes were 2.55 on the
installed build, 3.26 on the updated build and 2.96 on Iris. Median frame intervals
were 83, 104 and 108 ms respectively. The largest change in a subsequent native-pixel capture was a leaf passing
between the camera and water. In an unobstructed 180 by 84 part of that
reflection, the 95th percentiles were 2.15, 2.49 and 1.96 respectively.
The updated run still had more variation than Iris. Neither shoreline
sequence isolated a repeated flash. A final 120-frame capture copied the deployed
JAR back into the isolated full profile and confirmed consecutive render IDs.
The same unobstructed region measured 1.59 at the 95th percentile. Median
frame spacing was 17.1 ms in that run and 33.8 ms on Iris, so those per-frame
figures reflect different amounts of wave movement.

Full-resolution PNG recording lengthened frame intervals. Waterline images were
reduced to one quarter of the dimensions after rendering to limit this overhead.
The fixed 640 by 360 scene also ran for 64 frames on 26.2. These runs cover the
listed motion and immersion events. Reproduction in another world needs the camera
pose, pack options and an event frame for comparison. [Multi-frame fixtures](temporal-tests.md)

## Pack features

* Both target packs set `underwaterOverlay=false` and `vignette=false`.
  The active preset now controls the water overlay submission and the HUD's
  vignette independently. In a submerged enclosed room with the same grey
  shader output, the corner average in 24-frame captures was 166 with both
  disabled, 158 with just the underwater overlay and 50.79 with just the
  vignette. The three values matched on Vitrail and Iris.

* `setup*.csh` runs on initialization and after render-target resize. A GPU
  counter advanced once at 640 by 360, once at 800 by 450 and once on return
  to the original size, identically on Vitrail and Iris.
* Pack selection and preprocessing use a shared feature list. Shader source
  receives `IRIS_FEATURE_*` for supported, optionally declared features.
  `mc_chunkFade` reads Sodium's per-section timing data. A test shader observed
  newly loaded sections, fully visible sections and the shadow fallback.
* `voxelizeLightBlocks` adds invisible vertices carrying the material ID and
  light emission to the chunk mesh. In a saved section, a GPU probe read the
  configured ID 4242, emission 12 and zero mid-block displacement on both renderers.
  Placing the light after frame 16 made it visible on frame 20 in both runs.
  Removing it after frame 65 cleared the marker on frames 68 and 70 respectively.

## Shadow composites, tessellation, animated materials and sign text

The same 640 by 360 scenes ran on Vitrail with Vulkan and Iris with OpenGL on an
RTX 5080. Each pair captured 96 consecutive world renders. The reference builds
were Iris 1.11.4 on Minecraft 26.2 and Iris 1.11.7 on 26.3.

| Scene | Result on both game versions |
| --- | --- |
| Graphics `shadowcomp` | The probe alternated between RGB (0, 64, 191) and (255, 64, 191) on every frame. The green and blue channels check a mipmapped shadow attachment, an explicit flip override and compute reads and writes between and after graphics passes. |
| Tessellated terrain | Alternating tessellation levels produced silhouettes of 114,665 and 115,362 pixels. Every covered pixel matched the Iris silhouette, both with a geometry shader and with evaluation feeding the fragment shader directly. At most one covered pixel per frame differed by more than one red-channel level. |
| Animated PBR | Both renderers produced the same 12 normal and specular pairs in cycle order, including the interpolated values. The static material stayed constant. The comparison aligns the animation cycle since the two renderers can initialize the atlas on different ticks. On Vitrail each normal frame also matched its base colour throughout the capture. An additional 144-frame run on each renderer and version recovered all 12 pairs after resource reload. |
| Sign text | A camera orbit viewed the fronts and backs of two standing signs with glowing and ordinary text in Latin and Chinese. Each run compared 78 views within 35 degrees of either face. In iterationRP and Complementary the largest horizontal or vertical difference between the median coloured glyph positions was 2.5 pixels, and 2 pixels across the 35 settled views. |

The capture commands, diagnostic packs and comparison script are part of the
[multi-frame fixtures](temporal-tests.md#shadow-composites-tessellation-materials-and-signs).

## Outstanding coverage and implementation

| Feature or case | Required check |
| --- | --- |
| Scaled geometry attachments, raw 1D and rectangle textures | Read back the dimensions, filtered samples and mip levels after resize. |
| Distant Horizons shadows | Exercise an off-camera distant caster and a separate distant water draw under a pack with `dh_shadow`. |
| Loader and lifecycle coverage | The Fabric and NeoForge Gradle builds cover both game versions. Both loaders ran both target packs in-world. Other GPU vendors and modded dimensions need separate captures. |

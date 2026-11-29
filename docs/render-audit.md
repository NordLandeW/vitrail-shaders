# Iris render comparison

These results use Minecraft 26.2 and 26.3, iterationRP Alpha 0.8.22 and
Complementary Unbound r5.9.3. The [item fixtures](item-rendering-tests.md)
describe the scene contents, camera poses, control runs and comparison commands.
The [temporal fixtures](temporal-tests.md) cover the sky and beacon paths.

## Reference controls

Each Iris reference capture records the active pipeline class, selected pack,
fallback flag and render ID for every screenshot. The real-pack comparisons
check that the shader ZIP, option values, resource-pack order and enabled
resource files match between the two clients. On 26.3, a second Iris instance
ran the same gallery with shaders disabled. At 2562 by 1442, all 96 enabled
frames used `IrisRenderingPipeline` and all 96 disabled frames used
`VanillaRenderingPipeline`. Both runs reported fallback disabled.
Two diagnostic versions of `final.fsh` failed to compile in Iris because they
referenced undefined `RGBA16` or `RGBA8` constants. Iris disabled shaders for
those runs. Their images were excluded. The accepted iterationRP reference used
the original ZIP with SHA-256 `3563bb529535ffc901ffc25a6c37db70be050e2da5177f6a118a50e869db8304`.
The Vitrail comparisons also checked for an actual Vulkan world draw with
the selected pack. Iris used OpenGL on the same RTX 5080 and driver.

## Skeleton equipment and indirect light

Two different rendering errors were visible in the night gallery.

* On 26.3 the enchanted bow produced a displaced dark shape above the skeletons.
  Clearing only its enchantment glint removed the shape. In the corrected
  material path, the marked left-hand bow covered 13 pixels on each renderer
  and followed the same silhouette. Scanning the sky above the display found
  zero stable dark pixels on either renderer.
* The gallery contains 36 invisible level-13 light blocks. In a 32-frame
  iterationRP diagnostic, the original Vitrail shadow pass wrote zero of them
  to the expected locations in the shader's light volume. Iris wrote all 36.
  Reporting the opaque chunk group for the cutout material restored all 36
  locations in every frame. With the original iterationRP ZIP, the gray
  back-wall patch on 26.3 measured 24.86 in Vitrail and 25.57 in Iris, up from
  7.86 on the previous implementation (luminance on a 0-255 scale).
* Reading the horizontal block-light coordinate from the terrain G-buffer
  exposed another discrepancy. Sodium encodes it with a half-texel offset.
  Accounting for that offset restored the wall patch median to 83/255 on both
  renderers in both versions. It was 92/255 on the previous 26.3 build.

The ordinary bow has separate armed and empty controls. On 26.3 with iterationRP,
84 Iris pixels and 93 Vitrail pixels changed above each renderer's measured
noise floor. Their silhouettes matched at 95.7% with a two-pixel tolerance. The animated
third-person fixture recorded a skeleton drawing the ordinary bow and releasing
an arrow whose recorded owner was that skeleton. In the same version and pack,
the draw transition matched at 99.1%, and the four sampled poses differed by
0.44-0.62/255 in mean RGB in the measured region.

| Game | Pack | Paired frames of the skeleton shooting | Draw-transition silhouette match within 2 px |
| --- | --- | ---: | ---: |
| 26.2 | iterationRP | 144 | 98.7% |
| 26.2 | Complementary | 144 | 99.7% |
| 26.3 | iterationRP | 144 | 99.1% |
| 26.3 | Complementary | 144 | 99.7% |

The four stationary gallery comparisons each covered 12 subjects. The bow
occupies only a small number of pixels in the wide shot, so the subtraction
test records appearance separately from the close-up drawing animation.

| Game | Pack | Gallery subjects passing | Armed-minus-empty bow match within 2 px | Back-wall luminance, Iris / Vitrail |
| --- | --- | ---: | ---: | --- |
| 26.2 | iterationRP | 12/12 | 98.7% | 25.57 / 24.86 |
| 26.2 | Complementary | 12/12 | 74.6% | 39.19 / 39.28 |
| 26.3 | iterationRP | 12/12 | 95.7% | 25.57 / 24.86 |
| 26.3 | Complementary | 12/12 | 81.0% | 39.17 / 39.26 |

The 12 first-person runs covered four equipment states, drawing and releasing
a bow, and raising and lowering a shield, for 2,560 paired frames in total.
Changed-pixel coverage ranged from 98.6% to 99.9% within two pixels. Nine
captures used the lighting fix and three included the subsequent procedural sky
noise correction. The glint on the compass animates on independent client clocks.

The 26.3 modpack comparison used 48 mods, 2562 by 1442 output and a 90-second
warm-up. Its 384 frames cover both renderers with and without the ordinary bow.
The bow matched at 90.5% within two pixels, with 462 Iris pixels and 518 Vitrail
pixels above the shared strong-signal cutoff of 9/255. The back-wall luminance
was 26.78 in Iris and 26.57 in Vitrail for both equipment states. Vitrail
exited normally. The Iris
test processes timed out during shutdown after recording every frame and
pipeline state and logging a successful world save. The Vulkan NeoForge
instances on both game versions also passed the 12-subject iterationRP gallery.

## Sign text

In the 26.3 Complementary day scene the unrepaired front sign had 76 bright
magenta pixels, against 196 in Iris. The sign model and letters were already
in the right place. A diagnostic based on the pack's own block program
recorded its input material ID, the lightmap and entry into its sign-text
branch. On a front view with 159 fullbright and 34 ordinary glyph pixels,
Iris supplied material 5004 for all 193. Vitrail supplied it for none, even
though the lightmap correctly marked all 159 fullbright pixels.

Both clients now retain the block entity's material on the submitted glyphs.
In the same Complementary day scene, both produced 196 bright magenta pixels.
The 95th-percentile magenta strength was 140.6 in Iris and 141.5 in Vitrail.
The same frame contains a separate text display; neither renderer gave it
the sign material. Each supported game version passed the 96-frame material
check with Sodium's fast font path and again with that path disabled to
exercise the standard game vertex writer.

At night, the Complementary front sign had 222 bright magenta pixels in Iris
on both game versions. Vitrail measured 222 on 26.2 and 223 on 26.3. The
largest measured displacement of the lettering was one pixel on this route.

With iterationRP at midnight and no nearby lamps, the front letters have
less than 6/255 contrast against the wood in both renderers. The bright-ink
position test could resolve only 28 paired views on 26.2 and 27 on 26.3.
A separate measurement using the material masks covered the 35 stationary
front and back views. The blue text on the back retained a difference: on
26.3 its contrast was 78.72 in Iris and 69.69 in Vitrail (75.42 and 66.82
on 26.2). Adding lamps brought the forward-facing text to 74.39 and 72.62
on 26.3 and 75.07 and 74.63 on 26.2.

## Sky and beacons

Both versions completed 96 paired frames for each combination of shader pack
and daylight, sunset, clear night and steady rain (16 sequences). Each
comparison used the same weather, camera pose and game time for both clients.
The centered moon check below adds a direct texture check to those broad
background and ground measurements.

The original translator substituted a different noise function for
Complementary's procedural stars. A second comparison exposed different
rounding of the offset coordinates in the shader's dot product. Preserving
the shader's coefficients, rounding the first product and using an explicit
fused multiply-add for each remaining component recovered the star pattern.
The original night capture had zero
matching star pixels in the sky region. In the corrected 96-frame captures,
100% of the Iris pixels had a Vitrail match within one pixel in both versions.
The reverse match was 99.2% in both versions (124/125 bright pixels in 26.2,
124/124 in 26.3). The one unmatched 26.3 candidate had a local brightness
of 13 in Vitrail and 12 in Iris; only the former exceeded the 12-level cutoff.
The same rounding rule kept BSL 10.1.5 foliage moving continuously. At each
of 640 time samples for each of 360 sampled rows, the three-channel wind field
agreed with Iris within 1/255, including a location 1.2 million blocks from spawn.

The same expression occurs in Complementary's water program. Each version
completed 192 paired waterline frames with two descents and two ascents.
Both renderers crossed the surface at the same frame in each cycle. At the
stationary pose the largest mean RGB change between adjacent Vitrail frames
was 1.13/255 on 26.2 and 0.96 on 26.3. Iris measured 1.07 and 1.06. The
reflected stripe pattern correlated with Iris at 1.000 and 0.999.

The scene compositor used to copy the game's clear color over sky pixels the
shader pack had drawn without writing depth. With the corrected test for an
untouched scene pixel, the centered iterationRP full moon, third-quarter moon
and new moon matched their respective game textures on both renderers across
96 frames per phase on 26.3.

The beacon fixture checks core and halo geometry in the camera pass, their
absence from the shadow pass, and the change in the near floor and back wall
when the two beacons switch off. With iterationRP, the maximum frame-median
offsets from Iris were 0.24 pixels for the red beam and 0.19 for the white
beam on 26.2, and 0.30 and 0.24 pixels respectively on 26.3. Each sequence
contained 96 frames. The 99th-percentile change on the floor when the beams
were powered was 5.83/255 in Vitrail and 5.67 in Iris on 26.2. It was 4.00 and
6.00 respectively on 26.3. No camera beam geometry entered the shadow pass.

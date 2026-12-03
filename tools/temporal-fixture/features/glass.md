# Glass selection and motion fixture

Use `glass.commands` to prepare an otherwise empty disposable creative Overworld at y=280.
It creates a yellow stained-glass block, a three-pane window and an opaque stone reference in front of a
striped wall. The selected pane is the middle pane. Save the prepared world and copy it for each
renderer; omit the `fill` and `setblock` lines when replaying player/weather setup in a saved copy.
This avoids measuring asynchronous initial chunk rebuilding as a renderer difference.

Build the normal temporal fixture for the target game version. Run the private-desktop capture
launcher described in the [temporal test guide](../../../docs/temporal-tests.md), with a new capture
directory for each run and:

```text
-Dfixture.scene=glass -Dfixture.ground=280 -Dfixture.count=288 -Dfixture.downsample=1
```

Run a second copy with `-Dfixture.scene=glass-unselected` and all other settings unchanged.
Keep the game version, pack ZIP, options, resource packs, FOV, target size and frame cap identical
between Vitrail and Iris. Use first person, FOV 70, view bob off and a 640 by 360 target initially.
Keep `fixture.hud` off: capture occurs after the world draw, before the HUD is composited.

The fixture makes the HUD visible, selects first person and enables the normal block-outline gate
inside the disposable client. It uses ordinary camera picking, without replacing `hitResult` or
submitting synthetic lines. The empty hand avoids hiding the target. Each bay lasts 96 captured
renders: hold at -20 degrees, orbit to +20 degrees, hold, orbit back and hold. A full cycle of all
three bays takes 288 renders. Bay changes are camera cuts; analyze the bays separately and keep
the opening settling frames distinct from steady state.

`glass-unselected` follows the same positions and yaw angles, but looks 12 degrees higher. The
crosshair passes above the glass while it remains in view; the wall is beyond interaction reach.
The HUD, game mode and outline gate remain the same. Compare projected regions using `poses.csv`,
not identical pixel rectangles: the control has a different pitch.

## Evidence and acceptance

`glass.csv` has one header and one row per captured render. Join its `render` column with the PNG
filename and `poses.csv`. `capture` is zero-based. It includes:

- Bay, movement phase and the expected selected block position and registry ID.
- The game's actual hit type, block position, registry ID, face and camera-to-hit distance.
- The extracted block-outline position, registry ID, translucency, high-contrast and empty-shape
  flags, plus the actual `shouldRenderBlockOutline()` result for that world render.
- HUD/build-permission state, hit/outline agreement with the expected block, and `validSelection`.

Selection evidence is sampled at `renderLevel` entry and consumed only by that frame's capture.
The fixture rejects a missing or mismatched observation. Selected frames require the expected
block hit, a nonempty outline for the same block and the enabled outline gate. Unselected frames
require a real `MISS`, a null outline state and that same enabled gate. `validSelection=false` is
an invalid comparison sample, not proof of a rendering defect. Inspect it, including camera-cut
transitions, before interpreting image differences. `complete.txt` certifies completed readback;
it does not certify these selection conditions or image parity.

For each bay, require valid selection evidence during both holds and both moving intervals. In
the selected runs, require a visibly correct outline, including the narrow pane edges. In the
unselected runs, require no outline and compare glass interior motion against the opaque bay and
Iris. Check that Iris's recorded pipeline is active and not fallback. Keep startup, camera cuts,
dropped-frame gaps and steady motion separate.

The outline record proves that the real game selected and prepared that shape, and that its
render gate was enabled. GPU draw routing and the final outline pixels remain render-validation
checks; a CSV alone cannot prove that the pack consumed the draw or that its image was correct.

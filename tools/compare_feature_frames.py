"""Compare two 640x360 temporal fixture captures, using Iris as the reference."""

import argparse
import json
from pathlib import Path

import numpy as np
from PIL import Image

from iris_capture import verify_iris, verify_pack_pair
from temporal_frames import frames


def require(condition, message):
    if not condition:
        raise ValueError(message)


def pixels(path):
    with Image.open(path) as image:
        require(image.size == (640, 360), f"{path} has a different capture size")
        return np.asarray(image.convert("RGB"))


def shadow(sets):
    expected = {(0, 64, 191), (255, 64, 191)}
    for files in sets:
        previous = None
        observed = set()
        for _, path in files:
            region = pixels(path)[110:210, 230:410]
            rgb = tuple(int(c) for c in region[0, 0])
            require(rgb in expected and np.all(region == rgb), f"unexpected shadow result in {path}")
            require(rgb != previous, f"shadow phase repeated in {path}")
            previous = rgb
            observed.add(rgb)
        require(observed == expected, "missing shadow phase")
    return {"rgb_phases": sorted(expected)}


def tessellation(sets):
    phases = []
    for _, path in sets[0][:2]:
        image = pixels(path)
        mask = (image[:, :, 1] == 32) & (image[:, :, 2] == 223)
        require(mask.sum() > image.shape[0] * image.shape[1] / 4, "missing tessellated terrain")
        phases.append((mask, image[:, :, 0].astype(np.int16)))
    require(abs(int(phases[0][0].sum()) - int(phases[1][0].sum())) > 100,
            "changing tessellation density did not change the displaced silhouette")
    coverage_error = 0
    shading_error = 0
    for files in sets:
        previous = None
        for _, path in files:
            image = pixels(path)
            mask = (image[:, :, 1] == 32) & (image[:, :, 2] == 223)
            phase = min(range(2), key=lambda i: np.count_nonzero(mask ^ phases[i][0]))
            reference, red = phases[phase]
            require(phase != previous, f"tessellation phase repeated in {path}")
            previous = phase
            coverage_error = max(coverage_error, int(np.count_nonzero(mask ^ reference)))
            error = np.abs(image[:, :, 0].astype(np.int16) - red)
            shading_error = max(shading_error, int(np.count_nonzero((error > 1) & mask & reference)))
        require(coverage_error <= 12 and shading_error <= 32, "tessellated surface differs from Iris")
    return {"reference_coverage": sorted(int(m.sum()) for m, _ in phases),
            "max_coverage_difference_pixels": coverage_error, "max_shading_difference_pixels_above_1": shading_error}


def pbr(sets):
    cycle = [(200, 230), (200, 170), (200, 110), (20, 50), (20, 70), (20, 90),
             (80, 110), (80, 130), (80, 150), (80, 170), (80, 190), (80, 210)]
    albedo_for_normal = {20: 40, 80: 100, 200: 180}
    results = []
    for renderer, files in zip(("Iris", "Vitrail"), sets, strict=True):
        phases = []
        albedo = set()
        for _, path in files:
            image = pixels(path)
            require(tuple(image[160, 240]) == (85, 45, 145), f"static material changed in {path}")
            red, *material = map(int, image[160, 400])
            require(tuple(material) in cycle, f"invalid material frame in {path}")
            if renderer == "Vitrail":
                require(red == albedo_for_normal[material[0]], f"material atlas out of sync with albedo in {path}")
            albedo.add(red)
            phase = cycle.index(tuple(material))
            if not phases or phase != phases[-1]:
                phases.append(phase)
        require(albedo == {40, 100, 180}, "missing albedo frames")
        require(set(phases) == set(range(len(cycle))), "missing normal or specular frames")
        # A slow client can cross two game ticks between consecutive world renders.
        require(all((b - a) % len(cycle) in (1, 2, 3) for a, b in zip(phases, phases[1:])),
                "material frames ran backwards or jumped")
        results.append(len(phases))
    return {"material_phases": len(cycle), "phase_observations": results, "vitrail_albedo_matched": True}


def pbr_reload(directories):
    before = []
    after = []
    missing_wall = []
    evidence = None
    for folder in directories:
        marker = int((folder / "reloaded.txt").read_text())
        require(not (folder / "reload-error.txt").exists(), f"resource reload failed in {folder}")
        files = frames(folder, resume_after=marker)
        if folder == directories[0]:
            evidence = verify_pack_pair(*directories, [i for i, _ in files])
        pre = [(i, path) for i, path in files if i <= marker]
        post = [(i, path) for i, path in files if i > marker]
        require(len(pre) == len(files) // 3 and post, f"unexpected reload position in {folder}")
        # Chunk meshes are rebuilt after a reload. Wait until the static control block is visible.
        first_wall = next((i for i, (_, path) in enumerate(post)
                           if tuple(pixels(path)[160, 240]) == (85, 45, 145)), None)
        require(first_wall is not None, f"material wall did not return in {folder}")
        before.append(pre)
        after.append(post[first_wall:])
        missing_wall.append(first_wall)
    return {"reference": evidence, "before_reload": pbr(before), "after_reload": pbr(after),
            "frames_until_wall_returned": missing_wall}


def visible_sign_center(path, front):
    left, right = (302, 338) if front else (311, 329)
    red, green, blue = pixels(path)[168:193, left:right].astype(np.int16).transpose(2, 0, 1)
    ink = ((red > green + 18) & (blue > green + 18) & (red > blue * .82)
           if front else (blue > red + 35) & (blue > green + 26))
    y, x = np.where(ink)
    return (float(np.median(x)), float(np.median(y))) if len(x) >= 18 else None


def sign(sets):
    centers = []
    routes = []
    settled_indices = []
    for files in sets:
        poses = np.loadtxt(files[0][1].parent / "poses.csv", delimiter=",")
        require(len(poses) == len(files) and np.array_equal(poses[:, 0], [i for i, _ in files]),
                "pose log does not match captured frame IDs")
        require(poses[:, 5].min() == 0 and poses[:, 5].max() == 180, "missing front or back view")
        routes.append(poses[:, [1, 2, 3, 5, 6, 7, 8]])
        glyphs = []
        settled = []
        for i, (_, path) in enumerate(files):
            # At grazing angles individual letters are narrower than one capture pixel.
            yaw = poses[i, 5]
            if 35 < yaw < 145:
                continue
            center = visible_sign_center(path, yaw <= 35)
            require(center is not None, f"missing sign lettering in {path}")
            if i % 96 in range(5, 23) or i % 96 in range(45, 62):
                settled.append(len(glyphs))
            glyphs.append(center)
        centers.append(np.array(glyphs))
        settled_indices.append(settled)
    require(np.allclose(routes[0], routes[1], rtol=0, atol=0.0001), "sign camera paths differ")
    require(settled_indices[0] == settled_indices[1], "settled camera poses differ")
    delta = np.abs(centers[0] - centers[1])
    require(delta.max() <= 3.5, f"glyph positions disagree by {delta.max()} pixels")
    return {"compared_front_and_back_frames": len(delta), "max_ink_center_offset_pixels": float(delta.max()),
            "settled_front_and_back_frames": len(settled_indices[0]),
            "max_settled_ink_center_offset_pixels": float(delta[settled_indices[0]].max())}


def sign_color(sets):
    placement = sign(sets)
    signal = []
    dark_faces = []
    plain = []
    for files in sets:
        front, back, faces, wood_levels = [], [], [], []
        for index, (_, path) in enumerate(files):
            phase = index % 96
            if phase not in range(5, 23) and phase not in range(45, 62):
                continue
            picture = pixels(path).astype(np.int16)
            if phase >= 45:
                row = []
                for left, right in [(308, 332), (353, 377)]:
                    red, green, blue = picture[168:187, left:right].transpose(2, 0, 1)
                    row.extend([((blue > red + 35) & (blue > green + 26)).sum(),
                                np.percentile(np.minimum(blue - red, blue - green), 95)])
                back.append(row)
                continue
            red, green, blue = picture[170:191, 303:338].transpose(2, 0, 1)
            strength = np.minimum(red - green, blue - green)
            front.append([((strength > 18) & (red > blue * .82)).sum(), np.percentile(strength, 95)])
            # Remove each row's wood colour, sampled from the margins on the plain warped sign.
            wood = picture[170:190, 255:296].mean(axis=2)
            base = np.median(np.hstack((wood[:, :8], wood[:, -8:])), axis=1)
            wood_levels.append(np.median(base))
            faces.append((base[:, None] - wood)[:, 10:-10])
        fields = ("magenta_pixels", "magenta_p95", "oak_blue_pixels", "oak_blue_p95",
                  "warped_blue_pixels", "warped_blue_p95")
        values = [*np.median(front, axis=0), *np.median(back, axis=0)]
        signal.append(dict(zip(fields, map(float, values))))
        average = np.mean(faces, axis=0)
        dark_faces.append(average)
        # Plain ink darkens with the wood at night. Measure its contrast against the local
        # exposure and the observed frame-to-frame noise, calculated from the same 18 frames.
        wood_level = float(np.median(wood_levels))
        noise = float(np.median(np.std(faces, axis=0)))
        contrast = float(average.std())
        require(wood_level > 2 and contrast > max(1, wood_level * .05, noise * 4),
                f"plain sign contrast {contrast:.2f} lost against wood {wood_level:.2f} or noise {noise:.2f}")
        plain.append({"wood_level": wood_level, "contrast": contrast, "temporal_noise": noise})
    for field in signal[0]:
        iris, vitrail = (row[field] for row in signal)
        require(iris > 10 and .75 <= vitrail / iris <= 1.33,
                f"glowing sign {field} differs: Iris {iris:.1f}, Vitrail {vitrail:.1f}")
    correlation = float(np.corrcoef(dark_faces[0].ravel(), dark_faces[1].ravel())[0, 1])
    require(correlation >= .85, f"plain sign ink and wood contrast differ ({correlation:.3f})")
    return {**placement, "glowing_ink": dict(zip(("iris", "vitrail"), signal)),
            "plain_sign": dict(zip(("iris", "vitrail"), plain)), "plain_sign_correlation": correlation}


def sign_inputs(sets):
    # The probe adds one unused target to Complementary's own terrain and block programs.
    # Compare its raw material and lightmap markers before tonemapping or TAA changes the colour.
    recordings = []
    poses = []
    front_hold = []
    for files in sets:
        route = np.loadtxt(files[0][1].parent / "poses.csv", delimiter=",")
        require(np.array_equal(route[:, 0], [i for i, _ in files]), "missing sign input camera poses")
        poses.append(route[:, [1, 2, 3, 5, 6, 7, 8]])
        counts = []
        for index, (_, path) in enumerate(files):
            red, green, blue = pixels(path).transpose(2, 0, 1)
            normal_text = blue == 191
            require(not np.any(red[normal_text]), f"the text display inherited the sign ID in {path}")
            phase = index % 96
            if phase not in range(5, 23) and phase not in range(45, 62):
                continue
            front = phase < 23
            require(route[index, 5] == (0 if front else 180), f"wrong stable sign view in {path}")
            # These are the unfiltered values written into the diagnostic attachment.
            board = (red == 255) & (green == 0) & (blue == 64)
            glyph = (red == 255) & (blue == 223)
            # Both wooden boards lie within this window throughout each stationary hold.
            faces = np.s_[165:195, 245:392]
            require(not np.any((blue == 96)[faces]), f"sign glyph skipped the pack's sign material in {path}")
            require(int(board[faces].sum()) > 700, f"missing terrain sign-board material in {path}")
            if front:
                rows = [int((glyph & (green == 0))[170:192, 258:292].sum()),
                        int((glyph & (green == 255))[170:192, 302:338].sum())]
                require(rows[0] >= 15 and rows[1] >= 80, f"missing plain or fullbright front text in {path}")
                other = np.s_[165:195, 376:445]
            else:
                rows = [int((glyph & (green == 255))[170:192, left:right].sum())
                        for left, right in [(308, 332), (352, 378)]]
                require(min(rows) >= 25, f"missing fullbright back text on one sign in {path}")
                other = np.s_[165:195, 202:265]
            control_count = int(normal_text[other].sum())
            require(control_count >= 90 and not np.any(glyph[other]), f"missing or contaminated control in {path}")
            counts.append([int(board[faces].sum()), *rows, control_count])
            if not recordings:
                front_hold.append(front)
        require(len(counts) >= 35, "missing stationary views for the material probe")
        recordings.append(np.asarray(counts))
    require(np.allclose(poses[0], poses[1], rtol=0, atol=.0001), "sign camera paths differ")
    ratio = recordings[1] / recordings[0]
    require(ratio.min() >= .70 and ratio.max() <= 1.43, "sign marker coverage differs between renderers")
    stats = {}
    front_hold = np.asarray(front_hold)
    for key, rows in zip(("iris", "vitrail"), recordings):
        stats[key] = {"front_median_board_plain_glowing_control": np.median(rows[front_hold], axis=0).tolist(),
                      "back_median_board_glowing_left_right_control": np.median(rows[~front_hold], axis=0).tolist()}
    return {"settled_material_frames": len(recordings[0]), "materials": stats}


def dim_sign(sets, mask_files):
    verify_iris(mask_files[0][1].parent, [index for index, _ in mask_files])
    routes = []
    for files in [*sets, mask_files]:
        route = np.loadtxt(files[0][1].parent / "poses.csv", delimiter=",")
        require(np.array_equal(route[:, 0], [i for i, _ in files]), "missing sign camera poses")
        routes.append(route[:, [1, 2, 3, 5, 6, 7, 8]])
    require(all(r.shape == routes[0].shape and np.allclose(r, routes[0], rtol=0, atol=.0001) for r in routes),
            "dim sign and material-mask camera paths differ")
    visible = []
    for seq in sets:
        centers = [visible_sign_center(path, yaw <= 35) for (_, path), yaw in zip(seq, routes[0][:, 3])
                   if yaw <= 35 or yaw >= 145]
        visible.append(centers)
    deltas = [np.max(np.abs(np.subtract(a, b))) for a, b in zip(*visible) if a is not None and b is not None]
    require(deltas and max(deltas) <= 3.5, "visible low-light sign centers differ")
    result = {"eligible_front_and_back_frames": len(visible[0]),
              "visible": dict(zip(("iris", "vitrail"), [sum(c is not None for c in s) for s in visible])),
              "paired_visible_frames": len(deltas), "max_visible_center_offset_pixels": float(max(deltas))}
    for front in (True, False):
        region = np.s_[170:190, 300:340] if front else np.s_[170:190, 308:332]
        indices = range(5, 23) if front else range(45, 62)
        samples = [[], []]
        for i, (_, mask_path) in enumerate(mask_files):
            if i % 96 not in indices:
                continue
            require(routes[0][i, 3] == (0 if front else 180), "expected stationary sign camera")
            marker = pixels(mask_path)[region]
            glyph = (marker == (255, 255, 223)).all(axis=2)
            wood = (marker == (255, 0, 64)).all(axis=2)
            require(glyph.sum() >= 25 and wood.sum() >= 80, f"missing sign material mask in {mask_path}")
            for files, dst in zip(sets, samples):
                image = pixels(files[i][1])[region].astype(np.int16)
                red, green, blue = image.transpose(2, 0, 1)
                chroma = np.minimum(red - green, blue - green) if front else np.minimum(blue - red, blue - green)
                dst.append([*image[glyph].mean(axis=0), chroma[glyph].mean() - chroma[wood].mean()])
        iris, vitrail = [np.median(s, axis=0) for s in samples]
        require(min(iris[3], vitrail[3]) >= 3, "no resolvable glyph contrast against the sign board")
        require(abs(iris[3] - vitrail[3]) <= max(1.0, abs(iris[3]) * .2), "dim sign contrast differs from Iris")
        require(np.max(np.abs(iris[:3] - vitrail[:3])) <= 12, "dim sign RGB differs from Iris")
        result["front" if front else "back"] = {
            "stable_frames": len(samples[0]), "median_rgb_and_chroma_above_board":
                {"iris": iris.tolist(), "vitrail": vitrail.tolist()}}
    return result


def beacon_poses(sequences):
    routes = []
    for sequence in sequences:
        poses = np.loadtxt(sequence[0][1].parent / "poses.csv", delimiter=",")
        require(np.array_equal(poses[:, 0], [i for i, _ in sequence]), "missing beacon camera poses")
        routes.append(poses[:, [1, 2, 3, 5, 6, 7, 8]])
    require(all(np.allclose(route, routes[0], rtol=0, atol=.0001) for route in routes[1:]),
            "beacon camera paths differ")
    require(poses[:, 6].min() == -57 and poses[:, 6].max() == -5, "missing upward or level view")


def beam_markers(image):
    # Green records BLOCK_ENTITIES and blue the fullbright lightmap coordinate.
    red, green, blue = image.transpose(2, 0, 1)
    stage = (green == 104) & (blue == 255)
    return [stage & (np.abs(red.astype(np.int16) - value) <= 1) for value in (127, 64)]


def dilate_two_pixels(mask):
    padded = np.pad(mask, 2)
    height, width = mask.shape
    return np.logical_or.reduce([padded[y:y+height, x:x+width] for y in range(5) for x in range(5)])


def beacon(sets):
    beacon_poses(sets)
    overlap = {"core": 1., "halo": 1.}
    for pair in zip(*sets, strict=True):
        # The upper part of this camera route contains the beams above the terrain.
        masks = [beam_markers(pixels(path)[:198]) for _, path in pair]
        for name, reference, actual in zip(overlap, *masks, strict=True):
            for source, target in ((reference, actual), (actual, reference)):
                require(source.sum() >= 40, f"missing beacon {name} in {pair}")
                # The independently ticking clients can rotate the beam between samples.
                fraction = float(dilate_two_pixels(target)[source].mean())
                require(fraction >= .95, f"{name} failed to follow the Iris silhouette in {pair}")
                overlap[name] = min(overlap[name], fraction)
    return {"min_bidirectional_overlap_within_two_pixels": overlap}


def beam_signal(image, y, x):
    strip = image[y, x-10:x+11].astype(np.int16)
    chroma = strip[:, 0] - strip[:, 2]
    sky = np.median(chroma[:4]), np.median(chroma[-4:])
    local = chroma[6:15] - np.mean(sky)
    strength = float(local.max())
    weights = np.maximum(local - .2 * strength, 0)
    center = float(np.average(np.arange(-4, 5), weights=weights)) if weights.any() else 0.
    return strength, center, sky


def check_beacon_casters(log_path):
    log = log_path.read_text(encoding="utf-8", errors="replace")
    require("Drawing the shadow_solid chunk pass with " in log
            and "The shadow_solid pass records its first draw with " in log,
            "the capture has no solid terrain shadow draw")
    for piece in ("beacon_core", "beacon_halo"):
        require(f"The {piece} pass records its first draw with " in log, f"missing camera draw for {piece}")
        require(f"The shadow_{piece} pass records its first draw with " not in log,
                f"{piece} was drawn into the shadow map")


def beacon_receivers(powered, unpowered, powered_evidence):
    beacon_poses([*powered, *unpowered])
    iris, vitrail = unpowered
    unpowered_evidence = verify_pack_pair(iris[0][1].parent, vitrail[0][1].parent, [i for i, _ in iris])
    require(powered_evidence == unpowered_evidence, "beacon power controls used different packs or renderers")
    # At the first, level pose these rectangles lie on the striped rear wall and
    # near stone floor, away from the two visible beams and their bases.
    regions = {"wall": (slice(173, 187), slice(280, 333)), "floor": (slice(244, 343), slice(30, 535))}
    output = {}
    for name, region in regions.items():
        changes = []
        for on, off in zip(powered, unpowered, strict=True):
            crops = [np.median([pixels(path)[region] for _, path in sequence[8:24]], axis=0)
                     for sequence in (on, off)]
            difference = np.mean(np.abs(crops[0] - crops[1]), axis=2)
            changes.append(float(np.quantile(difference, 0.99)))
        output[name] = {"p99_rgb_change_iris_vitrail": changes}
        require(changes[1] <= changes[0] + 4, f"extra powered-beacon shading on {name}: {changes}")
    return output


def beacon_itrp(sets, marker):
    beacon_poses([*sets, marker])
    measurements = {"red": [], "white": []}
    for (_, reference), (_, actual), (_, marked) in zip(*sets, marker, strict=True):
        images = pixels(reference), pixels(actual)
        core, halo = beam_markers(pixels(marked))
        ink = core | halo
        rows = {name: [] for name in measurements}
        for y in range(12, 210, 5):
            x = np.flatnonzero(ink[y])
            groups = np.split(x, np.flatnonzero(np.diff(x) > 3) + 1)
            if len(groups) != 2 or groups[1][0] - groups[0][-1] < 20:
                continue
            for (name, samples), group in zip(rows.items(), groups, strict=True):
                center = int(np.round((group[0] + group[-1]) / 2))
                if len(group) > 12 or not 10 <= center < images[0].shape[1] - 10:
                    continue
                expected, ref_center, sky = beam_signal(images[0], y, center)
                # Select against Iris alone. Exclude cloud edges and terrain before comparing.
                if abs(sky[0] - sky[1]) > 12 or max(sky) > -15 or expected < (28 if name == "red" else 18):
                    continue
                observed, actual_center, _ = beam_signal(images[1], y, center)
                samples.append((observed / expected, abs(actual_center - ref_center)))
        for name, samples in rows.items():
            require(len(samples) >= 4, f"insufficient Iris sky samples for the {name} beam in {reference}")
            contrast, offset = np.median(samples, axis=0)
            require(contrast >= .25 and offset <= 1.5, f"{name} beam missing or displaced in {actual}")
            measurements[name].append((contrast, offset))
    return {name: {"median_contrast_relative_to_iris": float(np.median(values, axis=0)[0]),
                   "max_frame_median_center_offset_pixels": float(np.max(values, axis=0)[1])}
            for name, values in measurements.items()}


def main():
    checks = {"shadow": shadow, "tess": tessellation, "pbr": pbr, "sign": sign, "sign-color": sign_color,
              "sign-inputs": sign_inputs, "beacon": beacon}
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("feature", choices=[*checks, "pbr-reload", "beacon-itrp", "sign-low-light"])
    parser.add_argument("iris", type=Path)
    parser.add_argument("vitrail", type=Path)
    parser.add_argument("--beam-mask", type=Path, help="Iris beacon diagnostic capture for beacon-itrp")
    parser.add_argument("--sign-mask", type=Path, help="matching Iris sign-inputs capture for sign-low-light")
    parser.add_argument("--caster-log", type=Path, help="also check shadow casters in the Vitrail beacon-itrp run log")
    parser.add_argument("--unpowered", nargs=2, type=Path, metavar=("IRIS", "VITRAIL"),
                        help="matching beacon-off captures for wall and ground comparisons")
    args = parser.parse_args()
    if (args.feature == "beacon-itrp") != (args.beam_mask is not None):
        parser.error("beacon-itrp requires --beam-mask; other comparisons use the two capture directories")
    if (args.feature == "sign-low-light") != (args.sign_mask is not None):
        parser.error("use --sign-mask with sign-low-light")
    if args.caster_log:
        if args.feature != "beacon-itrp":
            parser.error("--caster-log applies to beacon-itrp")
        check_beacon_casters(args.caster_log)
    if args.unpowered and args.feature != "beacon-itrp":
        parser.error("--unpowered applies to beacon-itrp")
    if args.feature == "pbr-reload":
        print(json.dumps(pbr_reload([args.iris, args.vitrail])))
        return
    sets = [frames(folder) for folder in (args.iris, args.vitrail)]
    require(len(sets[0]) == len(sets[1]) and len(sets[0]) >= 96, "expected matching captures of at least 96 frames")
    evidence = verify_pack_pair(args.iris, args.vitrail, [i for i, _ in sets[0]])
    if args.beam_mask:
        result = beacon_itrp(sets, frames(args.beam_mask))
    elif args.sign_mask:
        result = dim_sign(sets, frames(args.sign_mask))
    else:
        result = checks[args.feature](sets)
    if args.unpowered:
        result["receivers"] = beacon_receivers(sets, [frames(folder) for folder in args.unpowered], evidence)
    print(json.dumps({"reference": evidence, "frames_per_renderer": len(sets[0]), **result}))


if __name__ == "__main__":
    main()

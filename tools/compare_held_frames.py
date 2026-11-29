"""Compare first-person hand geometry and actual item-use states in temporal fixture captures."""

import argparse
import csv
import json
import re
from pathlib import Path

import numpy as np
from PIL import Image

from compare_item_frames import edges, image, overlap
from iris_capture import verify_pack_pair
from temporal_frames import frames


EQUIPMENT = (("bow", "air"), ("diamond_sword", "air"), ("compass", "shield"), ("lime_stained_glass", "torch"))


def read_capture(folder, scene):
    sequence = frames(folder)
    poses = np.loadtxt(folder / "poses.csv", delimiter=",")
    ids = [i for i, _ in sequence]
    if not np.array_equal(poses[:, 0], ids):
        raise ValueError(f"pose log does not match frame files in {folder}")
    with (folder / "held.csv").open(encoding="utf-8", newline="") as f:
        rows = list(csv.reader(f))
    if any(len(row) != 6 for row in rows) or [int(row[0]) for row in rows] != ids:
        raise ValueError(f"hand state log does not match frame files in {folder}")
    phases = {}
    if scene == "held-view":
        if len(sequence) != 256:
            raise ValueError("held-view needs four 64-frame equipment phases")
        for phase, (main, off) in enumerate(EQUIPMENT):
            indices = list(range(phase * 64 + 44, (phase + 1) * 64))
            if not all(rows[i][1:3] == ["minecraft:" + main, "minecraft:" + off] for i in indices):
                raise ValueError(f"the expected {main}/{off} equipment did not settle in {folder}")
            phases[f"{main}/{off}"] = indices
    else:
        if len(sequence) != 192:
            raise ValueError("item-use cycle needs 192 frames")
        item, hand = ("bow", "MAIN_HAND") if scene == "use-bow" else ("shield", "OFF_HAND")
        def used(i):
            return (rows[i][3:5] == ["minecraft:" + item, hand]
                    and int(rows[i][5]) >= (20 if item == "bow" else 5))
        phases["initial hold"] = [i for i in range(32) if used(i)]
        phases["released"] = [i for i in range(48, 96) if rows[i][4] == "NONE"]
        phases["second hold"] = [i for i in range(106, 192) if used(i)]
        if min(map(len, phases.values())) < 4:
            counts = {phase: len(ids) for phase, ids in phases.items()}
            raise ValueError(f"incomplete hold/release/hold cycle in {folder}: {counts}")
    return sequence, poses[:, [1, 2, 3, 5, 6, 7, 8]], phases


def held_phase(seq, indices):
    # Keep the median for cross-engine geometry, and measure every consecutive pair for flashes.
    recent = []
    changes = []
    previous = None
    last_index = None
    contrast = []
    median_from = indices[max(0, len(indices) - 20)]
    for index in indices:
        current = image(seq[index][1])
        h, w = current.shape[:2]
        sky = current[int(.32*h):int(.4*h), int(.05*w):int(.14*w)]
        wall = current[int(.32*h):int(.4*h), int(.37*w):int(.46*w)]
        contrast.append(float(np.median(sky) - np.median(wall)))
        if last_index is not None and index == last_index + 1:
            lower = current.shape[0] // 2
            changes.append(float(np.abs(current[lower:] - previous[lower:]).mean()))
        if index >= median_from:
            recent.append(current)
        previous = current
        last_index = index
    stats = {"adjacent_pairs": len(changes), "max_lower_half_rgb_change": round(max(changes, default=0), 3),
             "min_wall_sky_contrast": round(min(contrast), 2)}
    if min(contrast) < 35:
        raise ValueError(f"reference wall missing or indistinguishable from the sky in {seq[indices[0]][1].parent}")
    return np.median(recent, axis=0).astype(np.int16), stats


def register_bow_fov(held, idle):
    # Fit the static room in the upper left, away from the right-hand bow. Drawing a bow
    # narrows the FOV; a raw subtraction would count the enlarged wall and floor as hand pixels.
    h, w = held.shape[:2]
    y, x = np.mgrid[h//12:h//2:2, w//16:5*w//8:2]
    cx, cy = (w-1)/2, (h-1)/2
    def room_error(scale):
        sx = np.rint((x - cx)/scale + cx).astype(int)
        sy = np.rint((y - cy)/scale + cy).astype(int)
        return np.minimum(np.abs(held[y, x] - idle[sy, sx]), 40).mean()
    scale = min(np.linspace(1, 1.55, 111), key=room_error)
    affine = (1/scale, 0, cx * (1-1/scale), 0, 1/scale, cy * (1-1/scale))
    aligned = Image.fromarray(idle.astype(np.uint8)).transform(
        (w, h), Image.Transform.AFFINE, affine, Image.Resampling.BILINEAR)
    return np.asarray(aligned, dtype=np.int16), float(scale)


def compare_change(earlier, later, area, compensate_bow=False):
    scales, masks = [], []
    for before, after in zip(earlier, later, strict=True):
        registered, scale = register_bow_fov(after, before) if compensate_bow else (before, 1.)
        masks.append(np.abs(after[area] - registered[area]).max(axis=2) >= 16)
        scales.append(round(scale, 3))
    if min(mask.sum() for mask in masks) < 50:
        raise ValueError("equipping or using the item did not produce a visible hand change")
    return {"pixels_over_16_rgb": [int(m.sum()) for m in masks],
            "room_scale_iris_vitrail": scales, "mask_match_2px": round(overlap(*masks, 2), 3)}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("scene", choices=("held-view", "use-bow", "use-shield"))
    parser.add_argument("iris", type=Path)
    parser.add_argument("vitrail", type=Path)
    args = parser.parse_args()
    captures = [read_capture(d, args.scene) for d in (args.iris, args.vitrail)]
    if not np.allclose(captures[0][1], captures[1][1], rtol=0, atol=.001):
        raise ValueError("hand camera poses or sizes differ")
    reference = verify_pack_pair(args.iris, args.vitrail, [i for i, _ in captures[0][0]])
    result = {"reference": reference, "equipment_telemetry_iris_vitrail": [True, True], "poses": {}}
    log = args.vitrail.parent / "logs" / "latest.log"
    if log.is_file():
        draws = re.findall(r"The (hand_\w+) pass records its first draw with ([^,\s]+)",
                           log.read_text(encoding="utf-8", errors="replace"))
        if not draws:
            raise ValueError(f"no Vitrail shader program recorded a first-person hand draw in {log}")
        reference["vitrail_hand_programs"] = sorted(set(draws))
    views = []
    for seq, poses, phases in captures:
        views.append({phase: held_phase(seq, ids) for phase, ids in phases.items()})
    h, w = next(iter(views[0].values()))[0].shape[:2]
    if (h, w) != tuple(captures[0][1][0, [-1, -2]]):
        raise ValueError("first-person hand comparison needs uncropped frames")
    halves = {"left": np.s_[h//2:h, :w//2], "right": np.s_[h//2:h, w//2:w]}
    for phase in views[0]:
        a, b = (v[phase][0] for v in views)
        result["poses"][phase] = {
            "state_samples": [len(c[2][phase]) for c in captures],
            "temporal_iris_vitrail": [v[phase][1] for v in views],
            "edge_match_2px": {hand: round(overlap(edges(a[area]), edges(b[area]), 2), 3)
                               for hand, area in halves.items()},
            "rgb_mae": {hand: round(float(np.abs(a[area]-b[area]).mean()), 2) for hand, area in halves.items()},
        }
    if args.scene == "held-view":
        swaps = (("bow/air", "diamond_sword/air", "right"), ("diamond_sword/air", "compass/shield", "left"),
                 ("compass/shield", "lime_stained_glass/torch", "right"))
        result["equipment_changes"] = {f"{a} to {b} ({hand})":
            compare_change([v[a][0] for v in views], [v[b][0] for v in views], halves[hand])
            for a, b, hand in swaps}
    else:
        area = halves["left" if args.scene == "use-shield" else "right"]
        for phase, name in (("initial hold", "hold_release_difference"), ("second hold", "release_hold_difference")):
            result[name] = compare_change([v["released"][0] for v in views], [v[phase][0] for v in views], area,
                                          compensate_bow=args.scene == "use-bow")
    changes = (result["equipment_changes"] if args.scene == "held-view" else
               {name: result[name] for name in ("hold_release_difference", "release_hold_difference")})
    result["review"] = []
    for name, difference in changes.items():
        a, b = difference["pixels_over_16_rgb"]
        if min(a, b) < .5 * max(a, b) or difference["mask_match_2px"] < .8:
            result["review"].append(name)
    print(json.dumps(result, indent=2))
    if result["review"]:
        raise SystemExit(1)


if __name__ == "__main__":
    main()

"""Compare the four item galleries at matched poses. All inputs are full-resolution capture directories."""

import argparse
import json
from itertools import product
from pathlib import Path

import numpy as np
from PIL import Image

from build_item_probe import COLORS
from iris_capture import verify_pack_pair
from temporal_frames import frames


# X, Z and vertical bounds in blocks relative to the fixture floor; the camera faces south.
GALLERIES = (
    (("empty skeleton", 5.5, 1.5, -.05, 2.15), ("skeleton bow", 8.5, 1.5, -.05, 2.15),
     ("left-hand enchanted bow", 11.5, 1.5, -.05, 2.15)),
    (("sword shield and armor", 21.5, 1.5, -.05, 2.25), ("pillager crossbow", 24.5, 1.5, -.05, 2.15),
     ("glass torch and helmet", 27.5, 1.5, -.05, 2.10)),
    (("dropped sword", 5.5, 13.5, .6, 1.55), ("display bow", 8.5, 13.5, .55, 1.85),
     ("framed bow", 11.5, 13.5, .95, 2.05)),
    (("chest and sign", 22, 13.5, -.03, 1.05), ("campfire and smoke", 24.5, 13.5, -.03, 2.5),
     ("glass and leaves", 27, 13.5, -.03, 1.05)),
)


def image(path):
    with Image.open(path) as source:
        return np.asarray(source.convert("RGB"), dtype=np.int16)


def capture(folder):
    sequence = frames(folder)
    poses = np.loadtxt(folder / "poses.csv", delimiter=",")
    if len(sequence) < 96 or len(sequence) % 96 or not np.array_equal(poses[:, 0], [i for i, _ in sequence]):
        raise ValueError(f"expected complete 96-frame gallery cycles with matching poses in {folder}")
    for i, pose in enumerate(poses):
        bay = i % 96 // 24
        expected = [8.5 + 16 * (bay % 2), -4.75 + 12 * (bay // 2), 0, 4]
        if not np.allclose(pose[[1, 3, 5, 6]], expected, atol=.001, rtol=0):
            raise ValueError(f"unexpected gallery camera at {sequence[i][1]}")
    return sequence, poses[:, [1, 2, 3, 5, 6, 7, 8]]


def fov_from_options(folder):
    lines = (folder.parent / "options.txt").read_text(encoding="utf-8").splitlines()
    value = next((float(line[4:]) for line in lines if line.startswith("fov:")), 0.)
    return int(70 + value * 40)


def rectangle(subject, pose, fov):
    _, world_x, world_z, low, high = subject
    corners = product((world_x - 1.12, world_x + 1.12), (280 + low, 280 + high),
                      (world_z - .5, world_z + .5))
    return project_bounds(corners, pose, fov)


def project_bounds(corners, pose, fov):
    cam_x, eye, cam_z, _, pitch, width, height = pose
    theta = np.deg2rad(pitch)
    focal = height / (2 * np.tan(np.deg2rad(fov / 2)))
    projected = []
    for x, y, z in corners:
        dy, dz = y - eye, z - cam_z
        depth = dz * np.cos(theta) - dy * np.sin(theta)
        projected.append((width / 2 + (cam_x - x) * focal / depth,
                          height / 2 - (dy * np.cos(theta) + dz * np.sin(theta)) * focal / depth))
    limits = np.array(projected)
    left, top = np.floor(limits.min(axis=0)).astype(int)
    right, bottom = np.ceil(limits.max(axis=0)).astype(int)
    return np.s_[top:bottom, left:right]


def edges(crop):
    dx = np.abs(np.diff(crop, axis=1, prepend=crop[:, :1])).max(axis=2)
    dy = np.abs(np.diff(crop, axis=0, prepend=crop[:1])).max(axis=2)
    strength = np.maximum(dx, dy)
    return strength >= max(6., .45 * np.percentile(strength, 90))


def near(mask, radius):
    padded = np.pad(mask, radius)
    h, w = mask.shape
    return np.logical_or.reduce([padded[y:y+h, x:x+w]
                                 for y, x in product(range(2 * radius + 1), repeat=2)])


def overlap(a, b, radius):
    if not a.any() or not b.any():
        return 0.
    return min(float(near(b, radius)[a].mean()), float(near(a, radius)[b].mean()))


def gallery_report(sequences, poses, fov):
    scores = {name: [] for bay in GALLERIES for name, *_ in bay}
    for i, pair in enumerate(zip(*sequences, strict=True)):
        images = [image(path) for _, path in pair]
        if any(im.shape[:2] != (poses[i, 6], poses[i, 5]) for im in images):
            raise ValueError("the gallery checker needs uncropped frames at the recorded resolution")
        for subject in GALLERIES[i % 96 // 24]:
            area = rectangle(subject, poses[i], fov)
            ref, current = (im[area] for im in images)
            a, b = edges(ref), edges(current)
            scores[subject[0]].append((overlap(a, b, 2), np.abs(ref-current).mean(), a.sum(), b.sum()))
    report = {}
    for name, values in scores.items():
        v = np.asarray(values)
        report[name] = {
            "frames": len(v), "edge_match_2px_median": round(float(np.median(v[:, 0])), 3),
            "edge_match_2px_min": round(float(v[:, 0].min()), 3),
            "rgb_mae_median": round(float(np.median(v[:, 1])), 2),
            "min_edge_pixels_iris_vitrail": v[:, 2:].min(axis=0).astype(int).tolist(),
        }
    return report


def wall_light_report(sequences, poses, fov):
    # A section of the light-gray concrete wall above the first skeleton, clear of equipment.
    # Compare display-code luma in the same world-space rectangle after the camera has settled.
    measures = []
    for i in range(len(poses)):
        if not 8 <= i % 96 < 24:
            continue
        area = project_bounds(product((5.4, 6.3), (282.4, 283.3), (4.0,)), poses[i], fov)
        pair = []
        for seq in sequences:
            with Image.open(seq[i][1]) as im:
                ys, xs = area
                crop = np.asarray(im.crop((xs.start, ys.start, xs.stop, ys.stop)).convert("RGB"))
                pair.append(float(np.median(crop @ np.array([.2126, .7152, .0722]))))
        measures.append(pair)
    data = np.asarray(measures)
    iris, vitrail = np.median(data, axis=0)
    tolerance = max(5., .20 * iris)
    return {"frames": len(data), "median_luma_iris_vitrail": [round(iris, 2), round(vitrail, 2)],
            "luma_p10_p90": np.percentile(data, (10, 90), axis=0).T.round(2).tolist(),
            "tolerance": round(tolerance, 2), "within_tolerance": bool(abs(iris - vitrail) <= tolerance)}


def bow_mask(armed, empty, poses, fov):
    # Use the settled portion of the first bay. Median images suppress subpixel jitter and glint.
    indices = [i for i in range(len(armed)) if 8 <= i % 96 < 24]
    areas = [rectangle(subject, poses[0], fov) for subject in GALLERIES[0]]
    masks = []
    for area in areas:
        pair = [np.median([image(seq[i][1])[area] for i in indices], axis=0) for seq in (armed, empty)]
        change = pair[0] - pair[1]
        change -= np.median(change, axis=(0, 1))
        masks.append(np.max(np.abs(change), axis=2))
    # The other two skeletons retain their equipment in both captures.
    noise = np.concatenate([masks[0].ravel(), masks[2].ravel()])
    return masks[1], max(2., float(np.percentile(noise, 98)))


MARKER_CASES = (
    ((1, "bow"), (2, "bow")),
    ((0, "diamond_sword"), (1, "crossbow")),
    ((0, "diamond_sword"), (1, "bow"), (2, "bow")),
    (),
)


def marker_report(sequences, poses, fov):
    report = {}
    for i, pair in enumerate(zip(*sequences, strict=True)):
        bay = i % 96 // 24
        if not MARKER_CASES[bay]:
            continue
        images = [image(path) for _, path in pair]
        for cell, item in MARKER_CASES[bay]:
            subject = GALLERIES[bay][cell]
            area = rectangle(subject, poses[i], fov)
            masks = [np.abs(im[area] - COLORS[item]).max(axis=2) <= 4 for im in images]
            score = overlap(*masks, 2)
            report.setdefault(subject[0], []).append((masks[0].sum(), masks[1].sum(), score))
    return {name: {"frames_with_marker": np.count_nonzero(np.asarray(v)[:, :2], axis=0).tolist(),
                   "median_marked_pixels": np.median(np.asarray(v)[:, :2], axis=0).tolist(),
                   "median_marker_match_2px": round(float(np.median(np.asarray(v)[:, 2])), 3)}
            for name, v in report.items()}


def foil_report(sequences, poses, fov):
    # items-foil.commands puts the ordinary foil, projected foil and unenchanted control in bay three.
    cases = (("enchanted sword", 5.5), ("enchanted clock", 8.5), ("plain clock", 11.5))
    samples = {name: [] for name, _ in cases}
    for i, pair in enumerate(zip(*sequences, strict=True)):
        if not 48 <= i % 96 < 72:
            continue
        images = [image(path) for _, path in pair]
        for name, x in cases:
            area = rectangle((name, x, 13.5, .55, 1.85), poses[i], fov)
            crops = [im[area] for im in images]
            masks = [(crop[:, :, 0] >= 250) & (crop[:, :, 2] <= 4) for crop in crops]
            green = [float(crop[:, :, 1][mask].mean()) if mask.any() else 0.
                     for crop, mask in zip(crops, masks, strict=True)]
            samples[name].append((masks[0].sum(), masks[1].sum(), *green, overlap(*masks, 1)))
    result = {}
    for name, values in samples.items():
        data = np.asarray(values)
        result[name] = {
            "min_foil_pixels": data[:, :2].min(axis=0).astype(int).tolist(),
            "max_foil_pixels": data[:, :2].max(axis=0).astype(int).tolist(),
            "mean_sampled_glint_iris_vitrail": data[:, 2:4].mean(axis=0).round(2).tolist(),
            "median_foil_match_1px": round(float(np.median(data[:, 4])), 3),
        }
    return result


def dark_sky_mask(frame, radius):
    luminance = frame.mean(axis=2)
    h, w = luminance.shape
    padded = np.pad(luminance, radius, mode="edge")
    offsets = ((0, 0), (radius, 0), (2*radius, 0), (0, radius), (2*radius, radius),
               (0, 2*radius), (radius, 2*radius), (2*radius, 2*radius))
    background = np.median([padded[y:y+h, x:x+w] for x, y in offsets], axis=0)
    return (luminance + 14 < background) & (luminance < .48 * background)


def sky_artifacts(sequences, poses, fov):
    # Stay above the projected top of the gallery wall. Stable dark islands in this
    # region cannot belong to any of the three correctly positioned skeleton models.
    width, height = poses[0, -2:].astype(int)
    wall = rectangle(("wall", 8.5, 4., 0., 5.), poses[0], fov)
    top_rows = int(max(1, min(height//2, wall[0].start - 3)))
    radius = max(4, round(width / 100))
    masks = []
    for seq in sequences:
        samples = [dark_sky_mask(image(path)[:top_rows], radius)
                   for i, (_, path) in enumerate(seq) if 4 <= i % 96 < 24]
        masks.append(np.mean(samples, axis=0) >= .75)
    extra = masks[1] & ~near(masks[0], 3)
    y, x = np.nonzero(extra)
    return {"stable_dark_pixels_iris_vitrail": [int(m.sum()) for m in masks],
            "examined_sky_rows": top_rows, "unmatched_pixels": len(x),
            "unmatched_bounds_xyxy": [int(x.min()), int(y.min()), int(x.max()), int(y.max())] if len(x) else None}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("iris", type=Path)
    parser.add_argument("vitrail", type=Path)
    parser.add_argument("--iris-empty", type=Path)
    parser.add_argument("--vitrail-empty", type=Path)
    parser.add_argument("--fov", type=float, help="vertical field of view, required for standalone captures")
    parser.add_argument("--item-markers", action="store_true", help="compare silhouettes from build_item_probe.py")
    parser.add_argument("--sky-artifacts", action="store_true", help="look for persistent detached dark geometry above the room")
    parser.add_argument("--inline-foil", action="store_true", help="compare item-foil.zip with items-foil.commands")
    parser.add_argument("--wall-light", action="store_true", help="compare the illuminated concrete wall in a real pack")
    args = parser.parse_args()
    if args.wall_light and (args.item_markers or args.inline_foil):
        parser.error("wall lighting requires the real shader pack")
    if bool(args.iris_empty) != bool(args.vitrail_empty):
        parser.error("both unarmed controls are required together")
    folders = [args.iris, args.vitrail]
    if args.iris_empty:
        folders += [args.iris_empty, args.vitrail_empty]
    values = [args.fov if args.fov is not None else fov_from_options(d) for d in folders]
    if len(set(values)) != 1 or not 30 <= values[0] <= 110:
        parser.error("capture FOVs must match and be in the supported range")
    runs = [capture(folder) for folder in folders]
    poses = runs[0][1]
    if any(p.shape != poses.shape or not np.allclose(poses, p, rtol=0, atol=.001) for _, p in runs[1:]):
        raise ValueError("gallery camera routes differ")
    sequences = [seq for seq, _ in runs]
    reference = verify_pack_pair(folders[0], folders[1], [i for i, _ in sequences[0]])
    if args.iris_empty and reference != verify_pack_pair(folders[2], folders[3], [i for i, _ in sequences[2]]):
        raise ValueError("the unarmed control used a different pack")
    result = {"reference": reference, "vertical_fov": values[0],
              "subjects": gallery_report(sequences[:2], poses, values[0])}
    review = [] if args.inline_foil else [name for name, metrics in result["subjects"].items()
              if min(metrics["min_edge_pixels_iris_vitrail"]) < 5 or metrics["edge_match_2px_median"] < .4]
    if args.inline_foil:
        result["inline_foil"] = foil_report(sequences[:2], poses, values[0])
        for name, values in result["inline_foil"].items():
            if name == "plain clock":
                if max(values["max_foil_pixels"]) > 0:
                    review.append("foil on the unenchanted clock")
            elif (min(values["min_foil_pixels"]) < 4 or values["median_foil_match_1px"] < .8
                  or min(values["mean_sampled_glint_iris_vitrail"]) <= 0):
                review.append(f"inline foil on {name}")
    if args.wall_light:
        result["back_wall"] = {}
        for scene, pair in zip(("armed", "empty"), (sequences[:2], sequences[2:])):
            if pair:
                lit = wall_light_report(pair, poses, values[0])
                result["back_wall"][scene] = lit
                if not lit["within_tolerance"]:
                    review.append(f"first gallery back wall lighting ({scene})")
    if args.item_markers:
        result["markers"] = marker_report(sequences[:2], poses, values[0])
        for name, metrics in result["markers"].items():
            if min(metrics["frames_with_marker"]) == 0 or metrics["median_marker_match_2px"] < .5:
                review.append(f"unlit sprite in {name}")
    if args.iris_empty:
        pairs = [bow_mask(sequences[i], sequences[i+2], poses, values[0]) for i in (0, 1)]
        a, b = [signal > noise for signal, noise in pairs]
        result["bow_control"] = {
            "changed_pixels_above_noise": [int(a.sum()), int(b.sum())],
            "changed_pixels_above_9_and_noise": [int((signal > max(9, noise)).sum()) for signal, noise in pairs],
            "noise_threshold_rgb": [round(noise, 2) for _, noise in pairs],
            "silhouette_match_2px_above_noise": round(overlap(a, b, 2), 3),
        }
        if a.sum() < 8:
            review.append("insufficient bow signal in Iris control")
        elif b.sum() < .4 * a.sum() or overlap(a, b, 2) < .55:
            review.append("equipping the skeleton bow")
    if args.sky_artifacts:
        result["sky_artifacts"] = sky_artifacts(sequences[:2], poses, values[0])
        if result["sky_artifacts"]["unmatched_pixels"] >= 5:
            review.append("stable detached dark pixels above the skeletons")
    result["review"] = review
    print(json.dumps(result, indent=2))
    if review:
        raise SystemExit(1)


if __name__ == "__main__":
    main()

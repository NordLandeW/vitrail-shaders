"""Compare an Iris and Vitrail sky sweep, or the overhead moon in the items fixture."""

import argparse
import gzip
import io
import json
import struct
from pathlib import Path
from zipfile import ZipFile

import numpy as np
from PIL import Image, ImageFilter

from compare_feature_frames import pixels, require
from iris_capture import verify_pack_pair
from temporal_frames import frames

PHASES = {"full-moon": "full_moon", "quarter-moon": "third_quarter", "new-moon": "new_moon"}
SKY_TICKS = {"day": 6000, "sunset": 12500, "night": 18000, "rain": 6000,
             "full-moon": 18000, "quarter-moon": 66000, "new-moon": 114000}


def saved_compound(path):
    # Both supported versions store clocks and weather as numeric NBT compounds.
    def read_compound(stream):
        fields = {}
        while (kind := stream.read(1)) != b"\0":
            require(kind in (b"\x01", b"\x02", b"\x03", b"\x04", b"\x05", b"\x06", b"\x0a"),
                    f"unexpected tag {kind!r} in {path}")
            length, = struct.unpack(">H", stream.read(2))
            name = stream.read(length).decode("utf-8")
            if kind == b"\x0a":
                fields[name] = read_compound(stream)
            else:
                fmt = ">" + "bhiqfd"[kind[0] - 1]
                fields[name], = struct.unpack(fmt, stream.read(struct.calcsize(fmt)))
        return fields

    with gzip.open(path, "rb") as stream:
        require(stream.read(3) == b"\x0a\x00\x00", f"missing root compound in {path}")
        return read_compound(stream)["data"]


def verify_world(folders, state):
    for folder in folders:
        data = folder.parent / "saves/Bench/data/minecraft"
        ticks = saved_compound(data / "world_clocks.dat")["minecraft:overworld"]["total_ticks"]
        weather = saved_compound(data / "weather.dat")
        require(ticks == SKY_TICKS[state], f"expected {SKY_TICKS[state]} overworld ticks in {data}, got {ticks}")
        require(weather["raining"] == (state == "rain") and not weather["thundering"],
                f"unexpected saved weather in {data}: {weather}")
    return {"overworld_ticks": ticks, "raining": bool(weather["raining"])}


def captures(folders, mode="sky"):
    sequences = [frames(folder) for folder in folders]
    require(len(sequences[0]) == len(sequences[1]) >= 96, "expected at least 96 consecutive frames per renderer")
    routes = []
    for folder, sequence in zip(folders, sequences, strict=True):
        poses = np.loadtxt(folder / "poses.csv", delimiter=",")
        require(np.array_equal(poses[:, 0], [i for i, _ in sequence]), f"missing camera poses in {folder}")
        routes.append(poses[:, [1, 2, 3, 5, 6, 7, 8]])
    require(np.allclose(*routes, atol=.0001, rtol=0), "camera paths differ")
    if mode == "sky":
        require(np.allclose(routes[0], routes[0][0], atol=.0001, rtol=0)
                and np.allclose(routes[0][0, 3:5], [90, -22]), "expected the fixed sky camera")
    elif mode in PHASES:
        require(np.allclose(routes[0], routes[0][0], atol=.0001, rtol=0)
                and np.allclose(routes[0][0, 3:5], [0, -55]), "expected the centered lunar camera")
    return sequences


def measure_sky(sequences):
    # At pitch -22 these tiles are above both the horizon and the pool wall.
    rows = []
    ground_bias = []
    for pair in zip(*sequences, strict=True):
        tiles = []
        ground = []
        for _, path in pair:
            image = pixels(path)
            sky = image[8:120, 16:624]
            tiles.append(np.median(sky.reshape(4, 28, 8, 76, 3), axis=(1, 3)))
            # The near end of the smooth stone walkway is visible in all four weather/time views.
            ground.append(np.median(image[320:352, 172:268], axis=(0, 1)))
        rows.append(tiles)
        ground_bias.append(ground[1] - ground[0])
    data = np.asarray(rows)
    require(np.ptp(data[0, 0].mean(axis=-1)) > 3, "the Iris sky reference is flat")
    delta = data[:, 1] - data[:, 0]
    per_frame_bias = np.median(delta, axis=(1, 2))
    bias = float(abs(per_frame_bias).max())
    # Cloud patterns can move between the two independently ticking clients.
    # The frame bias catches systematic differences. The tile metric retains local discrepancies.
    flicker = np.max(abs(np.diff(data, axis=0)), axis=(2, 3, 4))
    return {"frames": len(rows), "median_rgb_bias": np.median(per_frame_bias, axis=0).tolist(),
            "max_frame_rgb_bias": bias, "tile_abs_error_p95": float(np.percentile(abs(delta), 95)),
            "ground_median_rgb_bias": np.median(ground_bias, axis=0).tolist(),
            "max_ground_frame_rgb_bias": float(np.abs(ground_bias).max()),
            "max_adjacent_tile_change_p95": np.percentile(flicker, 95, axis=0).tolist(),
            "sky_within_8_levels": bias <= 8.0,
            "ground_within_8_levels": bool(np.abs(ground_bias).max() <= 8.0),
            "within_8_levels": bool(bias <= 8.0 and np.abs(ground_bias).max() <= 8.0)}


def measure_moon(sequences):
    areas = []
    offsets = []
    for pair in zip(*sequences, strict=True):
        sizes = []
        centers = []
        for _, path in pair:
            region = pixels(path)[:38, 294:345].astype(float).mean(axis=2)
            halo = np.median(region[:, [2, 3, -4, -3]])
            y, x = np.where(region > halo + 25)
            sizes.append(len(x))
            centers.append([x.mean(), y.mean()] if len(x) else [np.nan, np.nan])
        require(sizes[0] > 100, "the Iris item scene has no textured moon in the reference window")
        areas.append(sizes[1] / sizes[0])
        offsets.append(float(np.max(np.abs(np.subtract(*centers)))) if sizes[1] else None)
    present = [x for x in offsets if x is not None]
    return {"frames": len(areas), "min_area_ratio": min(areas), "max_area_ratio": max(areas),
            "missing_frames": len(areas) - len(present), "max_center_offset": max(present, default=None),
            "matched": len(present) == len(areas) and min(areas) >= .7 and max(areas) <= 1.3 and max(present) <= 2}


def measure_stars(sequences):
    masks = []
    for sequence in sequences:
        samples = []
        for _, path in sequence:
            with Image.open(path) as image:
                samples.append(np.asarray(image.convert("L").crop((16, 8, 624, 120))))
        stable = np.median(samples, axis=0).astype(np.uint8)
        background = np.asarray(Image.fromarray(stable).filter(ImageFilter.MedianFilter(5)))
        masks.append(stable.astype(float) - background > 12)
    hits = []
    counts = [int(mask.sum()) for mask in masks]
    require(counts[0] > 12, "no stable reference stars in the night sky")
    for mask, other in (masks, masks[::-1]):
        near = np.asarray(Image.fromarray(other.astype(np.uint8)).filter(ImageFilter.MaxFilter(3)), dtype=bool)
        hits.append(float((mask & near).sum() / max(1, mask.sum())))
    return {"star_pixels": counts, "star_positions_matched_within_1px": hits,
            "stars_matched": min(hits) >= .8}


def ranks(values):
    # Midranks give equal-intensity texels equal weight after exposure and tone mapping.
    _, indices, counts = np.unique(values.ravel(), return_inverse=True, return_counts=True)
    return (counts.cumsum() - (counts + 1) / 2)[indices]


def measure_phase(sequences, phase, client_jar):
    templates = []
    with ZipFile(client_jar) as archive:
        for sprite in PHASES.values():
            asset = "assets/minecraft/textures/environment/celestial/moon/" + sprite + ".png"
            with Image.open(io.BytesIO(archive.read(asset))) as image:
                # Eight central texels form the moon's face. The remainder carries its halo.
                face = image.convert("L").crop((12, 12, 20, 20)).resize((10, 10), Image.Resampling.BILINEAR)
            # The fixed camera faces south. The source +U projects up, +V projects left.
            templates.append(ranks(np.asarray(face)[::-1, ::-1].T))
    expected = list(PHASES).index(phase)
    scores = []
    differences = []
    for pair in zip(*sequences, strict=True):
        observed = []
        for _, path in pair:
            roi = pixels(path)[175:185, 315:325].astype(float).mean(axis=2)
            observed.append(roi)
        row = []
        for roi in observed:
            data = ranks(roi)
            row.append([float(np.corrcoef(template, data)[0, 1]) if data.std() else 0 for template in templates])
        scores.append(row)
        differences.append(float(np.mean(np.abs(observed[0] - observed[1]))))
    scores = np.asarray(scores)
    recognized = np.all(np.argmax(scores, axis=2) == expected, axis=0)
    min_score = scores[:, :, expected].min(axis=0)
    return {"frames": len(scores), "expected": phase, "min_texture_rank_correlation": min_score.tolist(),
            "recognized_every_frame": recognized.tolist(), "max_frame_face_mae": max(differences),
            "matched": bool(recognized.all() and min_score.min() >= .55 and max(differences) <= 8.0)}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("mode", choices=("sky", "moon", *PHASES))
    parser.add_argument("iris", type=Path)
    parser.add_argument("vitrail", type=Path)
    parser.add_argument("--client-jar", type=Path, help="version-matched Minecraft archive with official moon sprites")
    parser.add_argument("--state", choices=("day", "sunset", "night", "rain"),
                        help="check the saved fixture clocks and weather")
    args = parser.parse_args()
    sequences = captures([args.iris, args.vitrail], args.mode)
    identity = verify_pack_pair(args.iris, args.vitrail, [i for i, _ in sequences[0]])
    if args.state or args.mode in PHASES:
        identity.update(verify_world([args.iris, args.vitrail], args.state or args.mode))
    if args.mode in PHASES:
        if args.client_jar is None:
            parser.error("--client-jar is required for lunar phases")
        result = measure_phase(sequences, args.mode, args.client_jar)
    else:
        result = measure_sky(sequences) if args.mode == "sky" else measure_moon(sequences)
    if args.mode == "sky" and args.state == "night":
        result.update(measure_stars(sequences))
    print(json.dumps({**identity, **result}))
    return 0 if result.get("within_8_levels", result.get("matched")) and result.get("stars_matched", True) else 1


if __name__ == "__main__":
    raise SystemExit(main())

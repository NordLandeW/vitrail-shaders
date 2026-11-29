"""Compare two cycles of the pool waterline route, including the reflected shore markers."""

import argparse
import json
import re
from pathlib import Path

import numpy as np
from PIL import Image, ImageDraw

from compare_item_frames import image
from iris_capture import verify_pack_pair
from temporal_frames import frames


def measure(directory):
    sequence = frames(directory)
    pose = np.loadtxt(directory / "poses.csv", delimiter=",")
    ids = [i for i, _ in sequence]
    if len(sequence) != 192 or list(pose[:, 0]) != ids:
        raise ValueError(f"the waterline check needs two consecutive 96-render cycles in {directory}")
    if not np.allclose(pose[:, [1, 3, 5, 6, 7, 8]], [15.75, 10.5, 0, 5, 640, 360], atol=.001, rtol=0):
        raise ValueError(f"unexpected waterline camera, orientation or target size in {directory}")
    phase = np.arange(192) % 96
    depth = np.clip((phase-23)/16, 0, 1) - np.clip((phase-63)/16, 0, 1)
    if not np.allclose(pose[:, 2], 280.62 - depth*1.4, atol=.002, rtol=0):
        raise ValueError(f"camera did not complete the expected surface crossings in {directory}")
    regions = {"water": np.s_[226:315, 210:450], "reflection": np.s_[181:202, 265:375],
               "sky control": np.s_[70:112, 330:430]}
    changes = {name: [] for name in regions}
    flashes = {name: [] for name in regions}
    movement = []
    panels, reflections = [], []
    previous = earlier = None
    for i, (_, file) in enumerate(sequence):
        current = image(file)
        if current.shape != (360, 640, 3):
            raise ValueError("waterline analysis needs uncropped 640x360 frames")
        if previous is not None:
            movement.append(float(np.abs(current[::3, ::3] - previous[::3, ::3]).mean()))
        for name, roi in regions.items():
            changes[name].append(float(np.abs(current[roi] - previous[roi]).mean()) if previous is not None else 0.)
            if earlier is not None:
                flashes[name].append(float(np.abs(2*previous[roi] - earlier[roi] - current[roi]).mean() / 2))
        if 6 <= phase[i] <= 23 or phase[i] >= 86:
            # Horizontal luminance profiles cross the three black/red shore stripes and their water image.
            panels.append(current[143:167, 279:355].mean(axis=(0, 2)))
            reflections.append(current[182:199, 279:355].mean(axis=(0, 2)))
        earlier, previous = previous, current
    stable = {"above": ((phase >= 7) & (phase <= 22)) | ((phase >= 86) & (phase <= 94)),
              "underwater": (phase >= 46) & (phase <= 62)}
    stats = {}
    for place, mask in stable.items():
        stats[place] = {}
        for name in regions:
            delta = np.asarray(changes[name])[mask]
            # flashes[j] belongs to the middle render j+1 of three consecutive frames.
            flash = np.asarray(flashes[name])[mask[1:-1]]
            stats[place][name] = {"p95_adjacent": round(float(np.percentile(delta, 95)), 3),
                                 "peak_adjacent": round(float(delta.max()), 3),
                                 "peak_one_frame_excursion": round(float(flash.max()), 3)}
    # movement[i-1] is the mean change on entering render i.
    movement = np.r_[0., movement]
    crossings = []
    for start in (0, 96):
        for lo, hi in ((24, 41), (64, 81)):
            peak = lo + int(np.argmax(movement[start+lo:start+hi]))
            crossings.append({"phase": peak, "eye_y": round(float(pose[start+peak, 2]), 3),
                              "mean_rgb_change": round(float(movement[start+peak]), 2)})
    trajectory = {"whole image": movement, "water": changes["water"], "reflection": changes["reflection"]}
    return ids, sequence, stats, crossings, np.median(panels, axis=0), np.median(reflections, axis=0), trajectory


def correlation(a, b):
    return float(np.corrcoef(a, b)[0, 1]) if a.std() > 0 and b.std() > 0 else 0.


def make_sheet(path, runs):
    states = ((15, "Above the surface"), (33, "Entering the water"), (51, "Underwater"), (74, "Leaving the water"))
    canvas = Image.new("RGB", (1280, 404), (23, 26, 31))
    pen = ImageDraw.Draw(canvas)
    for row, (renderer, run) in enumerate(zip(("Iris", "Vitrail"), runs, strict=True)):
        for col, (i, name) in enumerate(states):
            x, y = col*320, row*202
            pen.text((x+5, y+4), f"{renderer} - {name}", fill="white")
            with Image.open(run[1][i][1]) as source:
                canvas.paste(source.convert("RGB").resize((320,180), Image.Resampling.LANCZOS), (x,y+22))
    canvas.save(path)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("iris", type=Path)
    parser.add_argument("vitrail", type=Path)
    parser.add_argument("--sheet", type=Path)
    args = parser.parse_args()
    a, b = runs = [measure(d) for d in (args.iris, args.vitrail)]
    result = {"reference": verify_pack_pair(args.iris, args.vitrail, a[0]),
              "stationary_iris_vitrail": [a[2], b[2]], "crossings_iris_vitrail": [a[3], b[3]]}
    log = (args.vitrail.parent / "logs/latest.log").read_text(encoding="utf-8", errors="replace")
    water_draw = re.search(r"The translucent pass records its first draw with ([^,]*gbuffers_water),", log)
    if not water_draw:
        raise ValueError("the translucent terrain did not record a pack water draw")
    result["water_program"] = water_draw.group(1)
    match = correlation(a[5], b[5])
    contrast = [round(float(np.percentile(s[5], 90) - np.percentile(s[5], 10)), 2) for s in runs]
    panel_match = [round(correlation(s[4], s[5]), 3) for s in runs]
    result["reflected_stripes"] = {"contrast_iris_vitrail": contrast, "wall_correlation_iris_vitrail": panel_match,
                                   "between_renderers": round(match, 3)}
    review = []
    if min(contrast) < 6 or min(panel_match) < .55 or match < .75:
        review.append("reflected shore stripes")
    for p, q in zip(a[3], b[3], strict=True):
        if abs(p["phase"]-q["phase"]) > 1:
            review.append("surface crossing")
    result["moving"] = {}
    for name, reference in a[6].items():
        candidate = b[6][name]
        outliers, margin = [], []
        for i in range(192):
            if 24 <= i % 96 <= 40 or 64 <= i % 96 <= 80:
                expected = max(reference[i-1:i+2])
                margin.append(candidate[i] - expected)
                if candidate[i] > max(5., 2.5*expected + 1.):
                    outliers.append(i)
        result["moving"][name] = {"max_excess_over_nearby_iris": round(float(max(margin)), 3),
                                  "outlier_frame_offsets": outliers}
        if outliers:
            review.append(f"moving / {name}")
    for place in a[2]:
        for name in a[2][place]:
            for metric in ("peak_adjacent", "peak_one_frame_excursion"):
                if b[2][place][name][metric] > max(5., 2.5*a[2][place][name][metric] + 1.):
                    review.append(f"{place} / {name} / {metric}")
    result["review"] = review
    if args.sheet:
        make_sheet(args.sheet, runs)
    print(json.dumps(result, indent=2))
    if review:
        raise SystemExit(1)


if __name__ == "__main__":
    main()

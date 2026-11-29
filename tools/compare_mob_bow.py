"""Compare third-person skeleton bow poses using the client entity state from each captured render."""

import argparse
import csv
import json
from pathlib import Path

import numpy as np
from PIL import Image, ImageDraw

from compare_item_frames import edges, fov_from_options, image, overlap, rectangle
from iris_capture import verify_pack_pair
from temporal_frames import frames


def stages(folder):
    seq = frames(folder)
    poses = np.loadtxt(folder / "poses.csv", delimiter=",")
    camera = poses[:, [1, 2, 3, 5, 6, 7, 8]]
    with (folder / "mob-bow.csv").open(encoding="utf-8", newline="") as f:
        rows = list(csv.reader(f))
    ids = [i for i, _ in seq]
    if len(seq) != 144 or list(poses[:, 0]) != ids or [int(r[0]) for r in rows] != ids:
        raise ValueError(f"expected 144 matching pose, entity-state and image records in {folder}")
    if not np.allclose(camera, camera[0]) or not np.allclose(camera[0, [0, 2, 3, 4]], [8.5, -.9, 0, 12]):
        raise ValueError(f"unexpected skeleton camera in {folder}")
    phase = {"at rest": [], "drawing": [], "full draw": [], "released": []}
    arrow_frames = []
    started = False
    for index, (_, held, aggressive, used, tick, arrows) in enumerate(rows):
        if held != "minecraft:bow":
            raise ValueError(f"expected an equipped bow in {folder} at render {ids[index]}")
        if int(arrows) > 0:
            arrow_frames.append(ids[index])
        if used == "minecraft:bow" and aggressive == "true":
            started = True
            if 1 <= int(tick) < 20:
                phase["drawing"].append(index)
            elif int(tick) >= 20:
                phase["full draw"].append(index)
        elif aggressive == "false" and used == "minecraft:air":
            if not started:
                phase["at rest"].append(index)
            elif arrow_frames:
                phase["released"].append(index)
    counts = {name: len(indices) for name, indices in phase.items()}
    if min(counts.values()) < 3 or not arrow_frames:
        raise ValueError(f"incomplete ranged attack in {folder}: {counts}, "
                         f"{len(arrow_frames)} owner-matched arrow frames")
    if arrow_frames[0] < ids[phase["full draw"][0]]:
        raise ValueError(f"an arrow already existed before full draw in {folder}")
    for earlier, later in zip(("at rest", "drawing", "full draw"), ("drawing", "full draw", "released")):
        if phase[earlier][-1] >= phase[later][0]:
            raise ValueError(f"unexpected ranged-attack state order in {folder}")
    fov = fov_from_options(folder)
    area = rectangle(("skeleton", 8.5, 1.5, -.02, 2.2), camera[0], fov)
    pictures = {}
    for name, selected in phase.items():
        # Medians suppress animated lighting. The draw median captures the middle of the transition.
        center = len(selected) // 2
        indices = selected[max(0, center - 3):center + 4]
        pictures[name] = np.median([image(seq[i][1])[area] for i in indices], axis=0).astype(np.int16)
    return ids, camera[0], pictures, counts, arrow_frames


def sheet(path, first, second):
    h, w, _ = first["at rest"].shape
    result = Image.new("RGB", (4 * (w + 4) + 54, 2 * (h + 5) + 24), (24, 26, 31))
    pen = ImageDraw.Draw(result)
    for column, state in enumerate(first):
        x = 54 + column * (w + 4)
        pen.text((x, 4), state, fill="white")
        for y, tag, photos in ((24, "Iris", first), (29 + h, "Vitrail", second)):
            if column == 0:
                pen.text((5, y + 3), tag, fill="white")
            result.paste(Image.fromarray(photos[state].astype(np.uint8)), (x, y))
    result.save(path)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("iris", type=Path)
    parser.add_argument("vitrail", type=Path)
    parser.add_argument("--sheet", type=Path, help="save matching skeleton crops by attack state")
    args = parser.parse_args()
    a, b = [stages(folder) for folder in (args.iris, args.vitrail)]
    if not np.allclose(a[1], b[1], rtol=0, atol=.001):
        raise ValueError("ranged-attack camera poses or dimensions differ")
    result = {"reference": verify_pack_pair(args.iris, args.vitrail, a[0]),
              "state_frames_iris_vitrail": [a[3], b[3]], "arrow_render_ids_iris_vitrail": [a[4], b[4]], "poses": {}}
    for name in a[2]:
        x, y = a[2][name], b[2][name]
        result["poses"][name] = {"edge_match_2px": round(overlap(edges(x), edges(y), 2), 3),
                                "rgb_mae": round(float(np.abs(x-y).mean()), 2)}
    changes = [np.abs(cap[2]["full draw"] - cap[2]["at rest"]).max(axis=2) >= 9 for cap in (a, b)]
    score = overlap(*changes, 2)
    sizes = [int(change.sum()) for change in changes]
    result["raised_bow"] = {"pixels_over_9_rgb": sizes, "mask_match_2px": round(score, 3)}
    result["review"] = [] if min(sizes) >= 20 and score >= .65 else ["skeleton arm and bow at full draw"]
    if args.sheet:
        sheet(args.sheet, a[2], b[2])
    print(json.dumps(result, indent=2))
    if result["review"]:
        raise SystemExit(1)


if __name__ == "__main__":
    main()

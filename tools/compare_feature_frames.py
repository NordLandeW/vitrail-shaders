"""Compare two 640x360 temporal fixture captures, using Iris as the reference."""

import argparse
import json
from pathlib import Path

import numpy as np
from PIL import Image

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
    for folder in directories:
        marker = int((folder / "reloaded.txt").read_text())
        require(not (folder / "reload-error.txt").exists(), f"resource reload failed in {folder}")
        files = frames(folder, resume_after=marker)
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
    return {"before_reload": pbr(before), "after_reload": pbr(after),
            "frames_until_wall_returned": missing_wall}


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
            front = yaw <= 35
            left, right = (302, 338) if front else (311, 329)
            red, green, blue = pixels(path)[168:193, left:right].astype(np.int16).transpose(2, 0, 1)
            ink = ((red > green + 18) & (blue > green + 18) & (red > blue * .82)
                   if front else (blue > red + 35) & (blue > green + 26))
            y, x = np.where(ink)
            require(len(x) >= 18, f"missing sign lettering in {path}")
            if i % 96 in range(5, 23) or i % 96 in range(45, 62):
                settled.append(len(glyphs))
            glyphs.append((float(np.median(x)), float(np.median(y))))
        centers.append(np.array(glyphs))
        settled_indices.append(settled)
    require(np.allclose(routes[0], routes[1], rtol=0, atol=0.0001), "sign camera paths differ")
    require(settled_indices[0] == settled_indices[1], "settled camera poses differ")
    delta = np.abs(centers[0] - centers[1])
    require(delta.max() <= 3.5, f"glyph positions disagree by {delta.max()} pixels")
    return {"compared_front_and_back_frames": len(delta), "max_ink_center_offset_pixels": float(delta.max()),
            "settled_front_and_back_frames": len(settled_indices[0]),
            "max_settled_ink_center_offset_pixels": float(delta[settled_indices[0]].max())}


def main():
    checks = {"shadow": shadow, "tess": tessellation, "pbr": pbr, "sign": sign}
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("feature", choices=[*checks, "pbr-reload"])
    parser.add_argument("iris", type=Path)
    parser.add_argument("vitrail", type=Path)
    args = parser.parse_args()
    if args.feature == "pbr-reload":
        print(json.dumps(pbr_reload([args.iris, args.vitrail])))
        return
    sets = [frames(folder) for folder in (args.iris, args.vitrail)]
    require(len(sets[0]) == len(sets[1]) and len(sets[0]) >= 96, "expected matching captures of at least 96 frames")
    result = checks[args.feature](sets)
    print(json.dumps({"frames_per_renderer": len(sets[0]), **result}))


if __name__ == "__main__":
    main()

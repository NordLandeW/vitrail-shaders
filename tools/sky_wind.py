"""Build and compare the BSL 10.1.5 wind fixture against the same pack in Iris."""

import argparse
import json
from pathlib import Path
from zipfile import ZipFile

import numpy as np
from PIL import Image

from compare_feature_frames import pixels, require
from iris_capture import verify_pack_pair
from sky_compare import captures


def build_probe(source, destination):
    require(source.resolve() != destination.resolve(), "choose a separate output archive")
    with ZipFile(source) as pack, ZipFile(destination, "w") as probe:
        waves = pack.read("shaders/lib/vertex/waving.glsl").decode().replace("\r", "")
        wind = waves[waves.index("float GetNoise("):waves.index("float CalcLilypadMove(")]
        overrides = {
            "shaders/world0/final.vsh": "#version 430 compatibility\nvoid main() { gl_Position = ftransform(); }\n",
            "shaders/world0/final.fsh": """#version 430 compatibility
const float ANIMATION_STRENGTH = 1.0;
float time;
""" + wind + """
void main() {
    vec2 cell = floor(gl_FragCoord.xy);
    time = cell.x / 60.0;
    vec3 origin = cell.y < 180.0 ? vec3(1200000.0, 280.0, -800000.0) : vec3(0.0, 280.0, 0.0);
    vec3 position = origin + vec3(mod(cell.y, 16.0), 0.0, floor(mod(cell.y, 180.0) / 16.0));
    bool leaf = mod(cell.y, 2.0) > 0.5;
    vec2 amplitude = leaf ? vec2(0.08) : vec2(0.25, 0.06);
    vec3 delta = CalcMove(position, leaf ? 0.25 : 0.35, 1.0, amplitude);
    gl_FragColor = vec4(delta / amplitude.xyx + 0.5, 1.0);
}
"""
        }
        for entry in pack.infolist():
            value = overrides[entry.filename].encode() if entry.filename in overrides else pack.read(entry)
            probe.writestr(entry, value)


def compare_probe(folders):
    sequences = captures(folders)
    evidence = verify_pack_pair(*folders, [n for n, _ in sequences[0]])
    grids = []
    for seq in sequences:
        grid = pixels(seq[0][1]).astype(np.int16)
        require(all(np.array_equal(grid, pixels(path)) for _, path in seq[1:]), "wind table changed between frames")
        require(grid.std() > 22 and np.ptp(grid, axis=1).mean() > 100, "wind table was not rendered")
        grids.append(grid)
    # gl_FragCoord starts at the bottom. Each column advances the wind by 1/60 second.
    report = {}
    for name, rows in (("near", slice(0, 180)), ("far", slice(180, 360))):
        data = [grid[rows] for grid in grids]
        error = abs(data[1] - data[0])
        adjacent = [abs(np.diff(grid, axis=1)) for grid in data]
        report[name] = {"p99_component_error": float(np.percentile(error, 99)),
                        "max_component_error": int(error.max()),
                        "peak_1_60s_step": [int(step.max()) for step in adjacent]}
    return {**evidence, "frames": len(sequences[0]), "samples_per_location": 640, "results": report,
            "matched": all(v["p99_component_error"] <= 2 and v["max_component_error"] <= 8
                           for v in report.values())}


def compare_foliage(folders):
    sequences = captures(folders, "foliage")
    evidence = verify_pack_pair(*folders, [n for n, _ in sequences[0]])
    regions = {"short_grass": (240, 186, 400, 206), "oak_leaves": (352, 146, 405, 168),
               "backdrop": (250, 125, 320, 146)}
    renderers = []
    for folder, sequence in zip(folders, sequences, strict=True):
        poses = np.loadtxt(folder / "poses.csv", delimiter=",")
        require(len(sequence) >= 256 and np.allclose(poses[:, 1:4], [1200007.5, 281.62, -799999.5],
                                                      rtol=0, atol=.0001), "expected the far wind fixture")
        samples = {name: [] for name in regions}
        # The fixture builds the platform on the first render. Exclude the initial chunk uploads.
        for _, path in sequence[16:]:
            with Image.open(path) as raw:
                view = raw.convert("L")
                for name, box in regions.items():
                    samples[name].append(np.asarray(view.crop(box), dtype=np.int16))
        stats = {}
        for name, values in samples.items():
            array = np.stack(values)
            step = np.percentile(abs(np.diff(array, axis=0)), 95, axis=(1, 2))
            stats[name] = {"max_adjacent_luma_p95": float(step.max()),
                           "temporal_range_p90": float(np.percentile(np.ptp(array, axis=0), 90))}
        renderers.append({"duration_s": float((poses[-1, 4] - poses[16, 4]) / 1e9), **stats})
    iris, vitrail = renderers
    moving = all(row[name]["temporal_range_p90"] > 8 for row in renderers
                 for name in ("short_grass", "oak_leaves"))
    continuous = all(vitrail[name]["max_adjacent_luma_p95"] <= iris[name]["max_adjacent_luma_p95"] + 4
                     for name in regions)
    return {**evidence, "frames": len(sequences[0]), "iris": iris, "vitrail": vitrail,
            "matched": moving and continuous}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    tasks = parser.add_subparsers(dest="action", required=True)
    create = tasks.add_parser("build")
    create.add_argument("pack", type=Path)
    create.add_argument("output", type=Path)
    for action in ("compare", "foliage"):
        compare = tasks.add_parser(action)
        compare.add_argument("iris", type=Path)
        compare.add_argument("vitrail", type=Path)
    args = parser.parse_args()
    if args.action == "build":
        build_probe(args.pack, args.output)
        return 0
    compare = compare_foliage if args.action == "foliage" else compare_probe
    result = compare([args.iris, args.vitrail])
    print(json.dumps(result))
    return 0 if result["matched"] else 1


if __name__ == "__main__":
    raise SystemExit(main())

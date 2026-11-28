"""Measure changes in two regions of consecutive lossless game frames."""

import argparse
import csv
import re
import sys
from collections import deque
from pathlib import Path

import numpy as np
from PIL import Image


LAGS = (1, 2, 4, 8)


def box(value):
    try:
        x, y, width, height = map(int, value.split(","))
    except ValueError:
        raise argparse.ArgumentTypeError("expected x,y,width,height") from None
    if min(x, y) < 0 or min(width, height) < 1:
        raise argparse.ArgumentTypeError("expected a positive area inside the frame")
    return x, y, x + width, y + height


def frames(directory, *, resume_after=None):
    files = []
    for path in directory.glob("frame_*.png"):
        match = re.fullmatch(r"frame_([0-9]+)\.png", path.name)
        if not match:
            raise ValueError(f"invalid frame name: {path.name}")
        files.append((int(match[1]), path))
    files.sort()
    if len(files) < max(LAGS) + 1:
        raise ValueError("need at least nine frames")
    for (old, _), (new, _) in zip(files, files[1:]):
        if new != old + 1 and not (resume_after is not None and old <= resume_after < new):
            raise ValueError(f"nonconsecutive frame IDs: {old}, {new}")
    return files


def measure(directory, regions, output):
    files = frames(directory)
    history = deque(maxlen=max(LAGS))
    size = None
    writer = csv.writer(output, lineterminator="\n")
    writer.writerow(["frame"] + [f"{name}_lag{lag}" for name in regions for lag in LAGS])
    for number, path in files:
        with Image.open(path) as image:
            if size is None:
                size = image.size
                for name, (_, _, right, bottom) in regions.items():
                    if right > image.width or bottom > image.height:
                        raise ValueError(f"{name} exceeds capture size {size}")
            if image.size != size:
                raise ValueError(f"capture size changed at frame {number}; analyze each size separately")
            if image.mode not in ("RGB", "RGBA"):
                raise ValueError(f"expected an 8-bit RGB or RGBA capture at frame {number}")
            current = {name: np.asarray(image.crop(rect).convert("RGB"), dtype=np.int16)
                       for name, rect in regions.items()}
        row = [number]
        for name, pixels in current.items():
            for lag in LAGS:
                if lag > len(history):
                    row.append("")
                else:
                    delta = np.abs(pixels - history[-lag][name])
                    row.append(f"{delta.mean():.5f}")
        writer.writerow(row)
        history.append(current)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("directory", type=Path, help="contains frame_<render ID>.png")
    parser.add_argument("--water", type=box, required=True, metavar="X,Y,W,H")
    parser.add_argument("--control", type=box, required=True, metavar="X,Y,W,H")
    args = parser.parse_args()
    a, b = args.water, args.control
    if max(a[0], b[0]) < min(a[2], b[2]) and max(a[1], b[1]) < min(a[3], b[3]):
        parser.error("water and control regions overlap")
    try:
        measure(args.directory, {"water": a, "control": b}, sys.stdout)
    except (OSError, ValueError) as error:
        parser.exit(2, f"{error}\n")


if __name__ == "__main__":
    main()

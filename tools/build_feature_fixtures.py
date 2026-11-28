"""Build shader and resource packs for the temporal rendering fixtures (requires Pillow)."""

import argparse
from io import BytesIO
import json
from pathlib import Path
from zipfile import ZIP_DEFLATED, ZipFile

from PIL import Image


FEATURES = Path(__file__).resolve().parent / "temporal-fixture" / "features"


def shader_pack(feature, destination, geometry=True):
    folder = FEATURES / ("beacon" if feature == "beacon-fallback" else feature)
    with ZipFile(destination, "w", ZIP_DEFLATED) as archive:
        for source in sorted(folder.iterdir()):
            name = source.name
            if feature == "beacon-fallback":
                name = name.replace("gbuffers_beaconbeam", "gbuffers_textured")
            if not geometry and source.suffix == ".gsh":
                continue
            if not geometry and feature == "tess" and source.suffix == ".fsh":
                archive.writestr("shaders/" + source.name, source.read_text().replace("generated", "evaluated"))
            else:
                archive.write(source, "shaders/" + name)
        archive.write(FEATURES / "fullscreen.vsh", "shaders/final.vsh")
        if feature == "shadow":
            for name in ("shadowcomp", "shadowcomp1"):
                archive.write(FEATURES / "fullscreen.vsh", f"shaders/{name}.vsh")
        elif folder.name == "beacon":
            archive.write(FEATURES / "fullscreen.vsh", "shaders/deferred.vsh")
        else:
            archive.write(FEATURES / "present.fsh", "shaders/final.fsh")


def write_image(archive, block, suffix, colors, interpolate=False):
    image = Image.new("RGBA", (16 * len(colors), 16))
    for index, red in enumerate(colors):
        image.paste((red, 128, 255, 255), (16 * index, 0, 16 * (index + 1), 16))
    contents = BytesIO()
    image.save(contents, format="PNG")
    path = f"assets/minecraft/textures/block/{block}{suffix}.png"
    archive.writestr(path, contents.getvalue())
    if len(colors) > 1:
        animation = {"width": 16, "height": 16, "frametime": 3, "interpolate": interpolate,
                     "frames": [2, 0, {"index": 1, "time": 6}]}
        archive.writestr(path + ".mcmeta", json.dumps({"animation": animation}))


def material_pack(destination):
    with ZipFile(destination, "w", ZIP_DEFLATED) as archive:
        archive.writestr("pack.mcmeta", json.dumps({"pack": {
            "description": "Animated and static material witnesses", "min_format": 84, "max_format": 130}}))
        for suffix, frames, reference in (("", [40, 100, 180], 85), ("_n", [20, 80, 200], 45),
                                           ("_s", [50, 110, 230], 145)):
            write_image(archive, "red_concrete", suffix, frames, suffix == "_s")
            write_image(archive, "white_concrete", suffix, [reference])


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("output", type=Path)
    args = parser.parse_args()
    args.output.mkdir(parents=True, exist_ok=True)
    for name in ("shadow", "tess", "pbr", "beacon", "beacon-fallback"):
        shader_pack(name, args.output / f"{name}.zip")
    shader_pack("tess", args.output / "tess-no-geometry.zip", geometry=False)
    material_pack(args.output / "materials.zip")


if __name__ == "__main__":
    main()

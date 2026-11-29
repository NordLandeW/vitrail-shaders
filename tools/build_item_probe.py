"""Build an unlit geometry probe and recolour item sprites while preserving the supplied alpha masks."""

import argparse
from io import BytesIO
import json
from pathlib import Path
from zipfile import ZipFile, ZIP_DEFLATED

from PIL import Image


COLORS = {"bow": (253, 18, 205), "crossbow": (8, 232, 250), "diamond_sword": (224, 248, 20)}

VERTEX = """#version 330 compatibility
out vec2 uv;
void main() {
    uv = (gl_TextureMatrix[0] * gl_MultiTexCoord0).xy;
    gl_Position = gl_ProjectionMatrix * gl_ModelViewMatrix * gl_Vertex;
}
"""

ALBEDO = """#version 330 compatibility
/* RENDERTARGETS: 0 */
uniform sampler2D gtexture;
in vec2 uv;
layout(location=0) out vec4 color;
void main() {
    color = texture(gtexture, uv);
    if (color.a < 0.1) discard;
}
"""


def build(output, textures):
    output.mkdir(parents=True, exist_ok=True)
    with ZipFile(output / "item-markers.zip", "w", ZIP_DEFLATED) as archive, ZipFile(textures) as source:
        archive.writestr("pack.mcmeta", json.dumps({"pack": {"description": "Item silhouette markers",
                                                              "min_format": 84, "max_format": 130}}))
        for item, color in COLORS.items():
            prefix = f"assets/minecraft/textures/item/{item}"
            for name in source.namelist():
                base = name.removeprefix(prefix).removesuffix(".png")
                if not name.startswith(prefix) or not name.endswith(".png") or base not in (
                        "", "_standby", "_pulling_0", "_pulling_1", "_pulling_2", "_arrow", "_firework"):
                    continue
                with Image.open(BytesIO(source.read(name))) as image:
                    marker = Image.new("RGBA", image.size, (*color, 255))
                    marker.putalpha(image.convert("RGBA").getchannel("A"))
                    png = BytesIO()
                    marker.save(png, format="PNG")
                archive.writestr(name, png.getvalue())
            if not any(key in archive.namelist() for key in (prefix + ".png", prefix + "_standby.png")):
                raise ValueError(f"Missing item sprite {prefix} in {textures}")
    write_pack(output, "item-albedo.zip", ALBEDO, isolate_albedo=True)
    write_pack(output, "item-foil.zip", ALBEDO.replace("if (color.a < 0.1) discard;", """
        if (color.a < 0.1) discard;
        color = vec4(0.0, 0.0, 0.0, 1.0);
        #ifdef IRIS_INLINE_GLINT
        if (mc_hasGlint()) color.rgb = vec3(1.0, mc_sampleGlint().b, 0.0);
        #endif
    """))


def write_pack(output, filename, fragment, isolate_albedo=False):
    with ZipFile(output / filename, "w", ZIP_DEFLATED) as archive:
        for program in ("gbuffers_textured", "gbuffers_terrain", "gbuffers_entities", "gbuffers_hand", "gbuffers_block"):
            archive.writestr(f"shaders/{program}.vsh", VERTEX)
            archive.writestr(f"shaders/{program}.fsh", fragment)
        if isolate_albedo:
            # 26.2 draws foil over the item's albedo in a separate pass.
            archive.writestr("shaders/gbuffers_armor_glint.vsh", VERTEX)
            archive.writestr("shaders/gbuffers_armor_glint.fsh",
                             "#version 330 compatibility\nvoid main() { discard; }\n")
        folder = Path(__file__).parent / "temporal-fixture/features"
        archive.write(folder / "fullscreen.vsh", "shaders/final.vsh")
        archive.write(folder / "present.fsh", "shaders/final.fsh")
        archive.writestr("shaders/shaders.properties", "shadow.enabled=false\n")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("textures", type=Path, help="resource or game archive containing item sprites")
    parser.add_argument("output", type=Path)
    args = parser.parse_args()
    build(args.output, args.textures)

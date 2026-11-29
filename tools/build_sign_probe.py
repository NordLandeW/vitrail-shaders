"""Add a material-ID readout to a local Complementary Unbound r5.9.3 archive."""

import argparse
from pathlib import Path
from zipfile import ZIP_DEFLATED, ZipFile


def replace_once(source, old, new):
    if source.count(old) != 1:
        raise ValueError(f"unexpected Complementary source around {old!r}")
    return source.replace(old, new)


def build(original, output):
    if original.resolve() == output.resolve():
        raise ValueError("choose a separate output path for the diagnostic copy")
    key = "shaders/program/gbuffers_block.glsl"
    material = "shaders/lib/materials/specificMaterials/others/signText.glsl"
    with ZipFile(original) as source, ZipFile(output, "w", ZIP_DEFLATED) as target:
        required = {key, material, "shaders/program/gbuffers_terrain.glsl", "shaders/shaders.properties",
                    "shaders/world0/gbuffers_entities_translucent.fsh", "shaders/world0/final.fsh"}
        missing = required.difference(source.namelist())
        if missing:
            raise ValueError(f"missing Complementary shader source: {', '.join(sorted(missing))}")
        for entry in source.infolist():
            name = entry.filename
            data = source.read(entry)
            if name == key:
                text = data.decode("utf-8")
                text = replace_once(text, "vec4 color = texture2D(tex, texCoord);",
                                    "float fixtureSignBranch = 0.0;\n    vec4 color = texture2D(tex, texCoord);")
                text = replace_once(text, "/* DRAWBUFFERS:036 */", "/* DRAWBUFFERS:0369 */")
                text = replace_once(text, "/* DRAWBUFFERS:0364 */", "/* DRAWBUFFERS:03649 */")
                value = """vec4 fixtureMarker = vec4(blockEntityId == 5004, lmCoord.x > 0.99,
        0.125 + fixtureSignBranch * 0.5, 1.0);
    #ifdef GBUFFERS_BLOCK_TRANSLUCENT
        fixtureMarker.b += 0.25;
    #endif"""
                text = replace_once(text, "gl_FragData[0] = color;", value + "\n    gl_FragData[0] = color;")
                old = "gl_FragData[3] = vec4(mat3(gbufferModelViewInverse) * normalM, 1.0);"
                text = replace_once(text, old, old + "\n        gl_FragData[4] = fixtureMarker;\n    #else\n        gl_FragData[3] = fixtureMarker;")
                data = text.encode()
            elif name == material:
                data = replace_once(data.decode(), "normalM = upVec;", "fixtureSignBranch = 1.0;\nnormalM = upVec;").encode()
            elif name == "shaders/program/gbuffers_terrain.glsl":
                text = data.decode()
                text = replace_once(text, "/* DRAWBUFFERS:06 */", "/* DRAWBUFFERS:069 */")
                text = replace_once(text, "/* DRAWBUFFERS:064 */", "/* DRAWBUFFERS:0649 */")
                old = "gl_FragData[2] = vec4(mat3(gbufferModelViewInverse) * normalM, 1.0);"
                value = "mat == 5004 ? vec4(1.0, 0.0, 0.25, 1.0) : vec4(0.0)"
                text = replace_once(text, old, old + "\n        gl_FragData[3] = " + value + ";\n    #else\n        gl_FragData[2] = " + value + ";")
                data = text.encode()
            elif name == "shaders/world0/gbuffers_entities_translucent.fsh":
                data = b"""#version 130
/* DRAWBUFFERS:9 */
uniform int blockEntityId;
uniform sampler2D tex;
in vec2 texCoord;
in vec2 lmCoord;
in vec4 glColor;
void main() {
    if ((texture2D(tex, texCoord) * glColor).a < 0.1) discard;
    gl_FragData[0] = vec4(blockEntityId == 5004, lmCoord.x > 0.99, 0.75, 1.0);
}
"""
            elif name == "shaders/world0/final.fsh":
                data = b"""#version 330 compatibility
uniform sampler2D colortex9;
const bool colortex9Clear = true;
const vec4 colortex9ClearColor = vec4(0.0, 0.0, 0.0, 0.0);
out vec4 color;
void main() { color = vec4(texelFetch(colortex9, ivec2(gl_FragCoord.xy), 0).rgb, 1.0); }
"""
            elif name == "shaders/shaders.properties":
                data += (b"\nblend.gbuffers_block.colortex9=off\nblend.gbuffers_block_translucent.colortex9=off\n"
                         b"blend.gbuffers_entities_translucent.colortex9=off\n")
            target.writestr(entry, data)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("complementary", type=Path)
    parser.add_argument("output", type=Path)
    args = parser.parse_args()
    build(args.complementary, args.output)

"""Build the isolated capture mod against an existing Minecraft and Fabric classpath."""

import argparse
import json
import os
import subprocess
import tempfile
import zipfile
from pathlib import Path


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("game", choices=("26.2", "26.3"))
    parser.add_argument("classpath", type=Path, help="UTF-8 JSON array of absolute client library paths")
    parser.add_argument("output", type=Path, help="test mod JAR for a disposable Fabric instance")
    parser.add_argument("--javac", default="javac", help="Java 25 compiler")
    args = parser.parse_args()
    sources = Path(__file__).resolve().parent / "temporal-fixture"
    jars = json.loads(args.classpath.read_text(encoding="utf-8"))
    if not isinstance(jars, list) or not jars or not all(isinstance(p, str) and Path(p).is_file() for p in jars):
        parser.error("classpath must list existing JARs, including Minecraft, Mixin and LWJGL")
    args.output.parent.mkdir(exist_ok=True, parents=True)
    with tempfile.TemporaryDirectory(dir=args.output.parent) as temporary:
        work = Path(temporary)
        classes = work / "classes"
        classes.mkdir()
        java = sorted((sources / "common").glob("*.java")) + sorted((sources / args.game).glob("*.java"))
        subprocess.run([args.javac, "-proc:none", "-cp", os.pathsep.join(jars), "-d", str(classes),
                        *map(str, java)], check=True)
        jar = work / "fixture.jar"
        with zipfile.ZipFile(jar, "w", compression=zipfile.ZIP_DEFLATED) as archive:
            for path in sorted(classes.rglob("*.class")):
                archive.write(path, path.relative_to(classes).as_posix())
            mod = {"schemaVersion": 1, "id": "temporal_fixture", "version": "1", "environment": "client",
                   "mixins": ["fixture.mixins.json"], "depends": {"minecraft": args.game}}
            mixins = {"required": True, "package": "dev.vitrail.fixture.mixin", "compatibilityLevel": "JAVA_25",
                      "client": ["HiddenWindow", "NoMouse", "Capture"], "injectors": {"defaultRequire": 1}}
            archive.writestr("fabric.mod.json", json.dumps(mod))
            archive.writestr("fixture.mixins.json", json.dumps(mixins))
        jar.replace(args.output)


if __name__ == "__main__":
    main()

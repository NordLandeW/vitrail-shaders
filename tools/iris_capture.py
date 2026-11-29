"""Verify the Iris world pipeline sampled in each captured render."""

import argparse
import csv
import hashlib
import json
from pathlib import Path


def verify_iris(directory, frame_ids, *, pack=None, enabled=True):
    """Return the stable pack name, rejecting missing renders, fallback and unexpected pipelines."""
    path = Path(directory) / "iris-pipeline.tsv"
    with path.open(encoding="utf-8", newline="") as source:
        rows = list(csv.reader(source, delimiter="\t"))
    ids = list(frame_ids)
    if not ids or len(rows) != len(ids):
        raise ValueError(f"expected {len(ids)} Iris pipeline records in {path}, found {len(rows)}")
    pipeline = "net.irisshaders.iris.pipeline." + ("IrisRenderingPipeline" if enabled else "VanillaRenderingPipeline")
    for frame, row in zip(ids, rows, strict=True):
        if len(row) != 5 or row[:4] != [str(frame), str(enabled).lower(), "false", pipeline]:
            raise ValueError(f"Iris pipeline mismatch at render {frame} in {path}: {row}")
        if pack is None:
            pack = row[4]
        if row[4] != pack or (enabled and pack in ("", "null")):
            raise ValueError(f"Iris pack mismatch at render {frame} in {path}: {row[4]}")
    return pack


def _options(path):
    if not path.is_file():
        return {}
    return dict(line.split("=", 1) for line in path.read_text(encoding="utf-8").splitlines()
                if "=" in line and not line.lstrip().startswith(("#", "!")))


def checksum(path):
    digest = hashlib.sha256()
    with path.open("rb") as source:
        for chunk in iter(lambda: source.read(1024 * 1024), b""):
            digest.update(chunk)
    return digest.hexdigest()


def resource_files(path):
    if path.is_dir():
        return {entry.relative_to(path).as_posix(): checksum(entry) for entry in path.rglob("*") if entry.is_file()}
    return {"": checksum(path)}


def matching_inputs(folders, pack):
    names = [d / "shaderpacks" / pack for d in folders]
    result = {}
    hashes = [checksum(name) for name in names]
    if hashes[0] != hashes[1] or _options(Path(str(names[0]) + ".txt")) != _options(Path(str(names[1]) + ".txt")):
        raise ValueError(f"shader pack bytes or options differ for {pack}")
    result["pack_sha256"] = hashes[0]
    game_options = []
    for folder in folders:
        options = (folder / "options.txt").read_text(encoding="utf-8").splitlines()
        game_options.append(dict(line.split(":", 1) for line in options if ":" in line))
    for setting in ("fov", "fovEffectScale", "entityDistanceScaling", "renderDistance", "gamma"):
        if game_options[0].get(setting) != game_options[1].get(setting):
            raise ValueError(f"Minecraft option {setting} differs between the two instances")
    layers = [json.loads(opts["resourcePacks"]) for opts in game_options]
    if layers[0] != layers[1]:
        raise ValueError("resource-pack order differs between the two instances")
    resource_hashes = {}
    for layer in layers[0]:
        if layer.startswith("file/"):
            files = [d / "resourcepacks" / layer[5:] for d in folders]
            entries = resource_files(files[0])
            if entries != resource_files(files[1]):
                raise ValueError(f"resource-pack bytes differ for {layer}")
            resource_hashes[layer] = entries.get("", entries)
    result["resource_packs"] = layers[0]
    result["resource_sha256"] = resource_hashes
    return result


def renderer_jar(instance, mod):
    archives = list((instance / "mods").glob(f"{mod}-*.jar"))
    if len(archives) != 1:
        raise ValueError(f"expected one {mod} mod JAR in {instance}")
    return {"name": archives[0].name, "sha256": checksum(archives[0])}


def verify_pack_pair(iris_dir, vitrail_dir, frame_ids):
    """Check frame identities and compare pack files and option values when the instance is available."""
    pack = verify_iris(iris_dir, frame_ids)
    result = {"iris_active_every_frame": True, "pack": pack}
    folders = [Path(d).parent for d in (iris_dir, vitrail_dir)]
    folders_available = [(d / "shaderpacks").is_dir() for d in folders]
    if any(folders_available) and not all(folders_available):
        raise ValueError("both instances are needed to verify shader pack identity")
    if all(folders_available):
        for folder in folders:
            log = folder / "logs/latest.log"
            if log.is_file():
                failures = ("failed to create shader rendering pipeline", "failed to load the shaderpack",
                            "shadercompileexception", "shaderlinkexception")
                for line in log.read_text(encoding="utf-8", errors="replace").splitlines():
                    message = line.lower()
                    if any(marker in message for marker in failures):
                        raise ValueError(f"shader loading, compilation or linking failed in {log}: {line}")
        selected = _options(folders[1] / "vitrail/pack.txt")
        if selected.get("enabled") != "true" or selected.get("pack") != pack:
            raise ValueError(f"Vitrail was configured with a different pack in {folders[1]}")
        log_path = folders[1] / "logs/latest.log"
        log = log_path.read_text(encoding="utf-8", errors="replace")
        if ("Client setup reached on the Vulkan backend" not in log
                or f"Drawing {Path(pack).stem} from " not in log):
            raise ValueError(f"no Vulkan world draw for the selected Vitrail pack in {log_path}")
        result["vitrail_vulkan_pack_draw"] = True
        result.update(matching_inputs(folders, pack))
        for folder, mod in zip(folders, ("iris", "vitrail"), strict=True):
            if (folder / "mods").is_dir():
                result[mod + "_jar"] = renderer_jar(folder, mod)
    return result


def verify_on_off(enabled_dir, disabled_dir):
    from temporal_frames import frames

    poses = []
    counts = []
    for directory, enabled in ((enabled_dir, True), (disabled_dir, False)):
        ids = [n for n, _ in frames(directory)]
        name = verify_iris(directory, ids, enabled=enabled, pack=None if enabled else "(off)")
        if enabled:
            pack = name
        with (directory / "poses.csv").open(encoding="utf-8", newline="") as source:
            rows = list(csv.reader(source))
        if [int(row[0]) for row in rows] != ids:
            raise ValueError(f"camera and capture render IDs differ in {directory}")
        # The render ID and wall clock are local to each client.
        poses.append([row[1:4] + row[5:] for row in rows])
        counts.append(len(ids))
    if poses[0] != poses[1]:
        raise ValueError("the Iris on/off camera paths or capture dimensions differ")
    instances = [d.parent for d in (enabled_dir, disabled_dir)]
    settings = [_options(instance / "config/iris.properties") for instance in instances]
    if [options.pop("enableShaders", None) for options in settings] != ["true", "false"]:
        raise ValueError("Iris on/off instances have the wrong enableShaders settings")
    if settings[0] != settings[1] or settings[0].get("shaderPack") != pack:
        raise ValueError("the two Iris control configurations differ")
    if (enabled_dir / "commands.txt").read_bytes() != (disabled_dir / "commands.txt").read_bytes():
        raise ValueError("the Iris on/off setup commands differ")
    jars = [renderer_jar(instance, "iris") for instance in instances]
    if jars[0] != jars[1]:
        raise ValueError("the Iris on/off instances use different Iris binaries")
    return {"pack": pack, "enabled_frames": counts[0], "disabled_frames": counts[1],
            "fallback_frames": 0, "matching_camera_poses": True, "iris_jar": jars[0], **matching_inputs(instances, pack)}


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description="Check a shader-enabled Iris capture and its disabled control.")
    parser.add_argument("enabled", type=Path)
    parser.add_argument("disabled", type=Path)
    args = parser.parse_args()
    print(json.dumps(verify_on_off(args.enabled, args.disabled), indent=2))

"""Build a Prism import ZIP using the shared InfdevMP and AlphaMP Ornithe template."""

from argparse import ArgumentParser
from hashlib import sha1
import json
from pathlib import Path
import re
import sys
from zipfile import ZIP_DEFLATED, ZipFile

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "indev-coop" / "tools"))
from prism_legacyfix import bundle_legacyfix, configure_session_arguments

ALPHA_RELEASES = {
    "a1.0.1_01": "2010-07-02",
    "a1.0.2_01": "2010-07-06",
}

def package(template, client, game, legacyfix, destination, mapping_version=None):
    with ZipFile(client) as mod:
        build = mod.read("indevmp-build.txt").decode("ascii").strip()
        metadata = json.loads(mod.read("fabric.mod.json"))
        version = metadata["version"]
        brand = metadata["name"]
    alpha = re.fullmatch(r"a1\.\d+\.\d+(?:_\d+)?(?:-[a-z0-9]+)*", build) is not None
    if not alpha and not re.fullmatch(r"inf-\d{8}(?:-\d{4})?", build):
        raise ValueError(f"Invalid game build {build}")
    release = ALPHA_RELEASES.get(build)
    alpha_download = f"https://files.betacraft.uk/launcher/assets/versions/{build}.jar"
    if alpha and game.with_name("version.json").is_file():
        version_info = json.loads(game.with_name("version.json").read_text(encoding="utf-8"))
        original = version_info["downloads"]["client"]
        if version_info["id"] != build or original["sha1"] != sha1(game.read_bytes()).hexdigest():
            raise ValueError(f"Original client metadata does not match {build}")
        release = version_info["releaseTime"][:10]
        alpha_download = version_info.get("verifiedClientUrl", original["url"])
    if alpha and not release:
        raise ValueError(f"Missing original client metadata for {build}")

    destination.mkdir(parents=True, exist_ok=True)
    output = destination / f"{brand.replace(' ', '-')}-Prism-{version}-{build}.zip"
    with ZipFile(template) as source, ZipFile(output, "w", ZIP_DEFLATED) as target:
        old_build = json.loads(source.read("patches/net.minecraft.json"))["version"]
        for entry in source.namelist():
            if entry.startswith(".minecraft/mods/") or (alpha and entry.startswith(".minecraft/licenses/")):
                continue
            content = source.read(entry)
            if entry in ("mmc-pack.json", "patches/net.minecraft.json", "patches/net.fabricmc.intermediary.json"):
                patch = json.loads(content.decode("utf-8").replace(old_build, build))
                if entry == "patches/net.minecraft.json":
                    date = build[4:12]
                    patch["releaseTime"] = (f"{release}T00:00:00Z" if alpha
                                            else f"{date[:4]}-{date[4:6]}-{date[6:]}T00:00:00Z")
                    artifact = patch["mainJar"]["downloads"]["artifact"]
                    if alpha:
                        artifact["url"] = alpha_download
                        configure_session_arguments(patch)
                    artifact["sha1"] = sha1(game.read_bytes()).hexdigest()
                    artifact["size"] = game.stat().st_size
                elif entry == "patches/net.fabricmc.intermediary.json" and mapping_version:
                    for library in patch["libraries"]:
                        if library["name"].startswith("net.ornithemc:calamus-intermediary-gen2:"):
                            library["name"] = f"net.ornithemc:calamus-intermediary-gen2:{mapping_version}"
                content = json.dumps(patch, indent=2).encode("utf-8")
            elif entry == "instance.cfg":
                content = re.sub(r"(?m)^name=.*$", f"name={brand} {version} ({build})",
                                 content.decode("utf-8")).encode("utf-8")
            target.writestr(entry, content)
        target.write(client, f".minecraft/mods/{client.name}")
        if alpha:
            bundle_legacyfix(target)
        else:
            target.write(legacyfix, ".minecraft/mods/legacyfix.jar")
    return output


if __name__ == "__main__":
    parser = ArgumentParser(description=__doc__)
    for name in ("template", "client", "game", "legacyfix", "destination"):
        parser.add_argument(name, type=Path)
    parser.add_argument("--mapping-version")
    args = parser.parse_args()
    print(package(**vars(args)))

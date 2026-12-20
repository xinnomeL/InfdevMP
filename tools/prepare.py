"""Set up the shared source and local build dependencies for a checkout."""

from argparse import ArgumentParser
from hashlib import sha1
from io import BytesIO
import json
import os
from pathlib import Path
import shutil
import subprocess
from urllib.request import urlopen
from zipfile import ZipFile


root = Path(__file__).resolve().parents[1]
project = json.loads((root / "project.json").read_text())
work = root / "work"
source_names = {"IndevMP": "indev-coop", "InfdevMP": "infdev-mp", "ClassicMP": "classic-mp", "PCMP": "pcmp"}
fabric = "https://maven.fabricmc.net"
legacy = "https://maven.legacyfabric.net"
ornithe = "https://maven.ornithemc.net/releases/net/ornithemc/calamus-intermediary-gen2"


def fetch(url, target, digest=None):
    if not target.is_file():
        with urlopen(url, timeout=30) as response:
            data = response.read()
        if digest and sha1(data).hexdigest() != digest.lower():
            raise ValueError(f"Checksum mismatch for {url}")
        target.parent.mkdir(parents=True, exist_ok=True)
        target.write_bytes(data)
    if digest and sha1(target.read_bytes()).hexdigest() != digest.lower():
        raise ValueError(f"Checksum mismatch for {target}")
    return target


def original_jar(asset, target, filename=None):
    digest = asset["sha1"]
    filename = filename or target.name
    if args.originals:
        supplied = args.originals / filename
        if supplied.is_file() and not target.is_file():
            if sha1(supplied.read_bytes()).hexdigest() != digest.lower():
                raise SystemExit(f"The original game JAR has an unexpected checksum: {supplied}")
            target.parent.mkdir(parents=True, exist_ok=True)
            shutil.copyfile(supplied, target)
    urls = dict.fromkeys((asset["url"],
                         f"https://launcher.mojang.com/v1/objects/{digest}/client.jar",
                         f"https://files.betacraft.uk/launcher/assets/versions/{filename}"))
    for url in urls:
        try:
            return fetch(url, target, digest)
        except OSError:
            if target.is_file():
                raise
    raise SystemExit(f"Could not download the archived client. Supply {filename} with --originals or place it at {target}.")


def link_sources():
    for dependency in project["dependencies"]:
        folder = source_names[dependency]
        target = work / folder
        sibling = root.parent / dependency
        if not sibling.is_dir():
            raise SystemExit(f"Clone https://github.com/Xinnomel/{dependency} beside this checkout first.")
        marker = target / ".legacy-mp-import"
        if target.exists() and not marker.exists() and any(target.iterdir()):
            raise SystemExit(f"{target} already exists. Keep the shared source in {sibling}.")
        paths = subprocess.check_output(["git", "-C", str(sibling), "ls-files", "-z", f"work/{folder}"])
        for name in paths.decode("utf-8").split("\0"):
            if not name or not (sibling / name).is_file():
                continue
            dest = root / name
            dest.parent.mkdir(parents=True, exist_ok=True)
            shutil.copyfile(sibling / name, dest)
        target.mkdir(parents=True, exist_ok=True)
        marker.write_text(dependency + "\n", encoding="utf-8")


def libraries():
    directory = work / "indev-coop/build"
    directory.mkdir(parents=True, exist_ok=True)
    packages = [(fabric, "net/fabricmc/fabric-loader", "fabric-loader", "0.19.5", None),
                (fabric, "net/fabricmc/sponge-mixin", "sponge-mixin", "0.17.4+mixin.0.8.7",
                 "5f66cc9f59b8efaa942155a3d5a30599bf6640dd"),
                (legacy, "org/lwjgl/lwjgl/lwjgl", "lwjgl", "2.9.4+legacyfabric.15",
                 "4aa4a428a0af94c82d4cb700708733a9d448c8d7"),
                (legacy, "org/lwjgl/lwjgl/lwjgl_util", "lwjgl_util", "2.9.4+legacyfabric.15", None)]
    packages += [(fabric, f"org/ow2/asm/{name}", name, "9.10.1", None)
                 for name in ("asm", "asm-commons", "asm-tree", "asm-analysis", "asm-util")]
    paths = []
    for server, coordinates, name, version, digest in packages:
        filename = f"{name}-{version}.jar"
        local = directory / filename
        paths.append(fetch(f"{server}/{coordinates}/{version}/{filename}", local, digest))
        if name in ("asm", "asm-commons"):
            with ZipFile(local) as jar:
                for member in jar.namelist():
                    if member.startswith("org/objectweb/asm/") and member.endswith(".class"):
                        target = directory / "asm-classes" / member
                        target.parent.mkdir(parents=True, exist_ok=True)
                        target.write_bytes(jar.read(member))
    classpath = os.pathsep.join(map(str, paths))
    (work / "feb14-client-classpath.txt").write_text(classpath, encoding="utf-8")
    subprocess.run(["javac", "-cp", classpath, "-d", str(work / "remap-feb19"), str(work / "Remap.java")],
                   check=True) if (work / "Remap.java").is_file() else None
    return classpath


def game_profile(game):
    config = json.loads((root / "profiles" / f"{game}.prism.json").read_text())
    minecraft = json.loads(config["patches/net.minecraft.json"])
    original = minecraft["mainJar"]["downloads"]["artifact"]
    profile = config.get("patches/net.fabricmc.intermediary.json")
    mapping = None
    if profile:
        for library in json.loads(profile)["libraries"]:
            if "calamus-intermediary-gen2:" in library["name"]:
                mapping = library["name"].rsplit(":", 1)[1]
                break
    return original, mapping


def games(game, classpath):
    original, mapping = game_profile(game)
    base = work / project["source"] / "build"
    if project["name"] in {"InfdevMP", "AlphaMP"}:
        early = {"inf-20100227-1433": "", "inf-20100313": "mar13",
                 "inf-20100316": "mar16", "inf-20100320": "mar20"}
        port = base / early.get(game, f"port-{game.removeprefix('inf-')}")
        jar = base / f"{game}.jar" if game in early else port / "game.jar"
        mappings = port / "mappings.tiny"
        classes = port / "intermediary"
    else:
        jar = base / f"{game}.jar"
        mappings = base / f"{game}.tiny"
        classes = base / f"intermediary-{game}"
        if project["name"] == "ClassicMP" and game == "c0.30_01c":
            classes = base / "intermediary"
        elif project["name"] == "PCMP":
            overrides = {
                "c0.0.15a": ("calamus.tiny", "intermediary-fixed"),
                "c0.0.14a_08": ("calamus-14.tiny", "intermediary-14"),
                "c0.0.12a_03": ("calamus-c0.0.12a_03.tiny", "intermediary-c0.0.12a_03"),
                "c0.0.13a_03": ("calamus-c0.0.13a_03.tiny", "intermediary-c0.0.13a_03"),
            }
            if game in overrides:
                mapping_file, class_folder = overrides[game]
                mappings, classes = base / mapping_file, base / class_folder
    original_jar(original, jar, f"{game}.jar")
    if mapping:
        prepare_mapping(mapping, mappings)
        if not classes.is_dir():
            subprocess.run(["java", "-cp", classpath, str(work / "Remap.java"),
                            str(jar), str(classes), str(mappings)], check=True)
    if project["name"] in {"AlphaMP", "InfdevMP"}:
        prepare_mapping("inf-20100618", base / "port-20100618/mappings.tiny")
    print(f"Prepared {game} in {base}")


def prepare_survival(classpath):
    classic = work / "classic-mp" / "build"
    build = work / "stmp" / "build"
    for game in json.loads((root / "versions.json").read_text()):
        original, mapping = game_profile(game)
        dest = classic if game.startswith("c0.30") else build
        original_jar(original, dest / f"{game}.jar")
        if game == "c0.30-s":
            tiny = classic / f"{game}.tiny"
            prepare_mapping(mapping, tiny)
            if not (build / "intermediary").is_dir():
                subprocess.run(["java", "-cp", classpath, str(work / "Remap.java"),
                                str(classic / f"{game}.jar"), str(build / "intermediary"), str(tiny)], check=True)
    source = (work / "pcmp/src/coop/ClassicHover.java").read_text()
    (classic / "ClassicHover.java").write_text(
        source.replace("camera.yRotI", "(camera.yRot - camera.yRotO)")
        .replace("camera.xRotI", "(camera.xRot - camera.xRotO)")
        .replace("entity.heightOffset", "SharedClassicSession.remoteFeetOffset()"), encoding="utf-8")


def prepare_mapping(version, tiny):
    if not tiny.is_file():
        with urlopen(f"{ornithe}/{version}/calamus-intermediary-gen2-{version}.jar", timeout=30) as response:
            with ZipFile(BytesIO(response.read())) as mapping:
                tiny.parent.mkdir(parents=True, exist_ok=True)
                tiny.write_bytes(mapping.read("mappings/mappings.tiny"))


parser = ArgumentParser(description=__doc__)
parser.add_argument("--game", help="Download and remap one of this repository's documented builds")
parser.add_argument("--originals", type=Path, help="Optional directory containing verified original game JARs")
args = parser.parse_args()
if project["name"] != "IndevMP" or args.game:
    link_sources()
    classpath = libraries()
    (root / "outputs").mkdir(exist_ok=True)
    if project["name"] == "STMP":
        prepare_survival(classpath)
    elif args.game:
        games(args.game, classpath)

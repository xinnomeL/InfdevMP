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


def games(game, classpath):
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
    fetch(original["url"], jar, original["sha1"])
    if mapping:
        prepare_mapping(mapping, mappings)
        if not classes.is_dir():
            subprocess.run(["java", "-cp", classpath, str(work / "Remap.java"),
                            str(jar), str(classes), str(mappings)], check=True)
    if project["name"] in {"AlphaMP", "InfdevMP"}:
        prepare_mapping("inf-20100618", base / "port-20100618/mappings.tiny")
    print(f"Prepared {game} in {base}")


def prepare_mapping(version, tiny):
    if not tiny.is_file():
        with urlopen(f"{ornithe}/{version}/calamus-intermediary-gen2-{version}.jar", timeout=30) as response:
            with ZipFile(BytesIO(response.read())) as mapping:
                tiny.parent.mkdir(parents=True, exist_ok=True)
                tiny.write_bytes(mapping.read("mappings/mappings.tiny"))


parser = ArgumentParser(description=__doc__)
parser.add_argument("--game", help="Download and remap one of this repository's documented builds")
args = parser.parse_args()
if project["name"] != "IndevMP" or args.game:
    link_sources()
    classpath = libraries()
    if args.game:
        games(args.game, classpath)

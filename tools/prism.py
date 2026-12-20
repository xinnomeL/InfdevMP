"""Package a built client mod with a checked-in Prism profile."""

from argparse import ArgumentParser
import json
from pathlib import Path
from zipfile import ZipFile, ZIP_DEFLATED


parser = ArgumentParser(description=__doc__)
parser.add_argument("game")
parser.add_argument("client", type=Path)
parser.add_argument("destination", type=Path)
parser.add_argument("--legacyfix", type=Path)
args = parser.parse_args()
root = Path(__file__).resolve().parents[1]
config = json.loads((root / "profiles" / f"{args.game}.prism.json").read_text())
with ZipFile(args.client) as jar:
    built_for = jar.read("indevmp-build.txt").decode().strip()
    if built_for not in {args.game, f"in-{args.game}"}:
        raise SystemExit(f"The client targets {built_for}, expected {args.game}")
    metadata = json.loads(jar.read("fabric.mod.json"))
    if metadata["environment"] != "client":
        raise SystemExit("Expected a client mod")
if any("pcmp-" in value and ".jar" in value for value in config.values()):
    raise SystemExit("This profile needs its matching PCMP bootstrap. Use work/pcmp/package-test1.py.")
args.destination.parent.mkdir(parents=True, exist_ok=True)
with ZipFile(args.destination, "w", ZIP_DEFLATED) as pack:
    for name, data in config.items():
        if name == "instance.cfg":
            data = "\n".join(
                f"name={metadata['name']} {metadata['version']} ({args.game})" if line.startswith("name=") else line
                for line in data.splitlines()
            ) + "\n"
        pack.writestr(name, data)
    pack.write(args.client, f".minecraft/mods/{args.client.name}")
    if args.legacyfix:
        pack.write(args.legacyfix, f".minecraft/mods/{args.legacyfix.name}")

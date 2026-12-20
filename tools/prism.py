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
parser.add_argument("--legacyfix-source", type=Path)
parser.add_argument("--bootstrap", type=Path, help="The compiled PCMP RubyDung bootstrap when the profile uses it")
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
needs_bootstrap = any("pcmp-ruby-bootstrap.jar" in value for value in config.values())
if needs_bootstrap and not args.bootstrap:
    raise SystemExit("This profile needs --bootstrap work/pcmp/build/pcmp-ruby-bootstrap.jar")
if bool(args.legacyfix) != bool(args.legacyfix_source):
    raise SystemExit("Provide both --legacyfix and --legacyfix-source when bundling LegacyFix")
if args.legacyfix:
    with ZipFile(args.legacyfix_source) as source:
        name = next(name for name in source.namelist() if Path(name).name.lower() in {"license", "license.txt"})
        legacyfix_license = source.read(name)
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
    if needs_bootstrap:
        pack.write(args.bootstrap, ".minecraft/pcmp-ruby-bootstrap.jar")
    if args.legacyfix:
        pack.write(args.legacyfix, f".minecraft/mods/{args.legacyfix.name}")
        pack.writestr(".minecraft/licenses/LegacyFix-LICENSE.txt", legacyfix_license)
        pack.write(args.legacyfix_source, f".minecraft/licenses/{args.legacyfix_source.name}")

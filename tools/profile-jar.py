"""Apply a version profile to a freshly built shared client or server JAR."""

from argparse import ArgumentParser
import json
from pathlib import Path
from zipfile import ZipFile, ZIP_DEFLATED


parser = ArgumentParser(description=__doc__)
parser.add_argument("game")
parser.add_argument("kind", choices=("client", "server"))
parser.add_argument("version")
parser.add_argument("base", type=Path)
parser.add_argument("destination", type=Path)
args = parser.parse_args()
root = Path(__file__).resolve().parents[1]
profile = json.loads((root / "profiles" / f"{args.game}.{args.kind}.json").read_text())
if "fabric.mod.json" in profile:
    metadata = json.loads(profile["fabric.mod.json"])
    metadata["version"] = args.version
    profile["fabric.mod.json"] = json.dumps(metadata, indent=2) + "\n"
if args.base.resolve() == args.destination.resolve():
    raise SystemExit("Use separate input and output JAR paths")
args.destination.parent.mkdir(parents=True, exist_ok=True)
with ZipFile(args.base) as source, ZipFile(args.destination, "w", ZIP_DEFLATED) as target:
    for entry in source.infolist():
        if entry.filename not in profile:
            target.writestr(entry, source.read(entry))
    for name, data in profile.items():
        target.writestr(name, data)
print(args.destination)

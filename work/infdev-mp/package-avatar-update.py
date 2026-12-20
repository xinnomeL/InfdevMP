"""Build the shared avatar fixes into the released Alpha and Infdev Prism instances."""

import concurrent.futures
import json
from pathlib import Path
import subprocess
import sys
from zipfile import ZIP_DEFLATED, ZipFile


root = Path(__file__).resolve().parents[2]
outputs = root / "outputs"
builder = root / "work/infdev-mp/build-client.ps1"
shell = sys.argv[1]


def build(template, game, brand, release, rewrite):
    destination = outputs / f"{brand}-{release}"
    args = [shell, "-NoProfile", "-File", str(builder), "-GameVersion", game,
            "-Release", release, "-Destination", str(destination)]
    if rewrite:
        args.append("-Rewrite")
    mod = destination / f"{brand}-client-{release}-{game}.jar"
    old_release = template.name.split("-Prism-", 1)[1].split("-", 1)[0]
    target = destination / template.name.replace(f"-Prism-{old_release}-", f"-Prism-{release}-")
    if "--missing" in sys.argv[2:] and mod.is_file() and target.is_file():
        return game
    result = subprocess.run(args, capture_output=True, text=True, cwd=root)
    if result.returncode:
        raise RuntimeError(f"{game}\n{result.stdout}\n{result.stderr}")
    with ZipFile(mod) as archive:
        metadata = json.loads(archive.read("fabric.mod.json"))
        if metadata["version"] != release or archive.read("indevmp-build.txt").decode().strip() != game:
            raise ValueError(f"Incorrect client metadata in {mod.name}")
    with ZipFile(template) as source, ZipFile(target, "w", ZIP_DEFLATED) as pack:
        for entry in source.namelist():
            if entry.startswith(f".minecraft/mods/{brand}-client-"):
                continue
            data = source.read(entry)
            if entry == "instance.cfg":
                data = data.replace(old_release.encode(), release.encode())
            pack.writestr(entry, data)
        pack.write(mod, f".minecraft/mods/{mod.name}")
    return game


jobs = []
for template in sorted((outputs / "alphamp-rewrite-0.1.12").glob("*-Prism-*.zip")):
    game = template.stem.split("-Prism-0.1.12-", 1)[1]
    jobs.append((template, game, "alphamp-rewrite", "0.1.13", True))
infdev = {}
for old_release in ("0.2.13", "0.2.14"):
    for template in sorted((outputs / f"infdevmp-{old_release}").glob("*-Prism-*.zip")):
        game = template.stem.split(f"-Prism-{old_release}-", 1)[1]
        infdev[game] = template
for game, template in infdev.items():
    jobs.append((template, game, "infdevmp", "0.2.16", False))

with concurrent.futures.ThreadPoolExecutor(max_workers=6) as pool:
    futures = [pool.submit(build, *job) for job in jobs]
    errors = []
    for future in concurrent.futures.as_completed(futures):
        try:
            print(f"Built {future.result()}", flush=True)
        except Exception as failure:
            errors.append(str(failure))
    if errors:
        raise SystemExit("\n".join(errors))

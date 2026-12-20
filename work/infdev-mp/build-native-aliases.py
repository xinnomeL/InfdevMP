"""Translate the June 18 adapter's native names using Calamus for a later build."""

from pathlib import Path
import re
import sys


def read_mappings(path):
    classes = {}
    members = {}
    for line in path.read_text(encoding="utf-8").splitlines():
        parts = line.split("\t")
        if parts[0] == "CLASS":
            _, original, stable = parts
            classes[stable] = original
        elif parts[0] in ("FIELD", "METHOD"):
            kind, owner, desc, original, stable = parts
            members[kind, stable] = (owner, desc, original)
    return classes, members


def write_aliases(baseline, target, output):
    old_classes, old_members = read_mappings(baseline)
    classes, members = read_mappings(target)
    names = {old: classes[stable] for stable, old in old_classes.items() if stable in classes}
    lines = [f"C\t{old}\t{new}" for old, new in sorted(names.items())]
    alpha_members = {
        "f_71042462", "f_85586729", "m_28732435", "m_94300398", "m_07155133", "m_23901323",
        "f_03824457", "f_31600557", "f_51003174", "f_00508683",
        "m_18370723", "m_67892865", "m_36335635", "m_95125644", "f_13014900", "m_09825512", "m_97885468", "f_18127644", "f_99754174", "f_79785162",
    }
    lines.extend(f"I\t{stable}\t{name}" for (_, stable), (_, _, name) in sorted(members.items())
                 if stable in alpha_members)
    for stable in ("C_22077616", "C_88238998", "C_58653554", "C_62568306", "C_90532916", "C_99454192",
                   "C_87391831", "C_13860305", "C_34253829", "C_71021207", "C_08565163", "C_72103717", "C_74087615"):
        name = classes.get(f"net/minecraft/unmapped/{stable}")
        if name:
            lines.append(f"I\t{stable}\t{name}")
    for key, (owner, desc, name) in sorted(old_members.items()):
        if key not in members or owner not in names:
            continue
        target_owner, target_desc, target_name = members[key]
        if key[0] == "FIELD":
            lines.append(f"F\t{target_owner}/{name}\t{target_name}")
        elif "(" in desc and ")" in target_desc:
            translated = re.sub(r"L([^;]+);", lambda m: f"L{names.get(m[1], m[1])};", desc)
            parameters = translated.split(")", 1)[0] + ")"
            if target_desc.startswith(parameters):
                lines.append(f"M\t{target_owner}/{name}{parameters}\t{target_name}")
    output.write_text("\n".join(lines) + "\n", encoding="utf-8")


if __name__ == "__main__":
    write_aliases(*map(Path, sys.argv[1:]))

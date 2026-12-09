#!/usr/bin/env python3
"""Report the strings each translated locale is missing compared with res/values.

Counts <string> and <plurals> names across every XML file of a values folder. Entries marked translatable="false" and plain references to another string are not expected in a translation. Arrays are not checked, because most hold stored values.

Usage:
  python scripts/check_translations.py           one line per locale
  python scripts/check_translations.py --names   also list the missing names

The exit code is 0 even when strings are missing. This is a report, not a gate.
"""
import argparse
import pathlib
import re
import sys
import xml.etree.ElementTree as ET

RES = pathlib.Path(__file__).resolve().parent.parent / "app" / "src" / "main" / "res"
ANDROID_NAME = "{http://schemas.android.com/apk/res/android}name"
# Matches values-de, values-ckb and values-pt-rBR, not values-v21 or values-sw600dp
LOCALE_DIR = re.compile(r"^values-([a-z]{2,3})(-r[A-Z]{2})?$")


def names(folder):
    """Return (all defined names, names a translation is expected to have)."""
    defined, wanted = set(), set()
    for xml in sorted(folder.glob("*.xml")):
        for node in ET.parse(xml).getroot():
            if node.tag not in ("string", "plurals"):
                continue
            key = (node.tag, node.get("name"))
            defined.add(key)
            text = "".join(node.itertext()).strip()
            if node.get("translatable") != "false" and not (node.tag == "string" and text.startswith("@string/")):
                wanted.add(key)
    return defined, wanted


def picker_folders():
    """Folder names of the languages the app offers in its language picker."""
    folders = set()
    for node in ET.parse(RES / "xml" / "locales_config.xml").getroot():
        language, _, region = node.get(ANDROID_NAME).partition("-")
        if language != "en":
            folders.add("values-%s-r%s" % (language, region) if region else "values-" + language)
    return folders


def report():
    """Return (expected count, [(folder name, in picker, sorted missing names)])."""
    _, wanted = names(RES / "values")
    picker = picker_folders()
    rows = []
    for folder in sorted(RES.iterdir()):
        match = LOCALE_DIR.match(folder.name)
        # English regional folders fall back to the base strings by design
        if not match or match.group(1) == "en":
            continue
        defined, _ = names(folder)
        if defined:
            rows.append((folder.name, folder.name in picker, sorted(name for _, name in wanted - defined)))
    return len(wanted), rows


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--names", action="store_true", help="list the missing string names")
    args = parser.parse_args()

    total, rows = report()
    print("%d translatable strings in values/" % total)
    for folder, in_picker, missing in rows:
        print("%-18s %4d missing%s" % (folder, len(missing), "" if in_picker else "  (not in the language picker)"))
        if args.names:
            for name in missing:
                print("    " + name)
    print("%d locales, %d of them in the language picker" % (len(rows), sum(1 for row in rows if row[1])))
    return 0


if __name__ == "__main__":
    sys.exit(main())

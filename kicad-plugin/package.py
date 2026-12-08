#!/usr/bin/env python3
"""Builds the plugin's package for KiCad's Plugin and Content Manager ("Install from File..."):
build/kicad-plugin/rubberrouter-kicad-VERSION.zip, with the router's jar inside it.

usage: python3 kicad-plugin/package.py [JAR]   (from the repository's root; JAR: default the newest
                                               build/libs/rr-*-all.jar; build it first with ./gradlew fatJar)

The zip holds metadata.json, plugins/ (the plugin, its jar in plugins/jar/) and resources/icon.png, the
layout the manager installs from.
"""
import glob
import json
import os
import sys
import zipfile

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
HERE = os.path.join(ROOT, "kicad-plugin")


def main():
    jars = [sys.argv[1]] if len(sys.argv) > 1 else sorted(glob.glob(os.path.join(ROOT, "build", "libs", "rr-*-all.jar")), key=os.path.getmtime)
    if not jars or not os.path.isfile(jars[-1]):
        sys.exit("no router jar: build it first (./gradlew fatJar) or name it")
    jar = jars[-1]
    meta = json.load(open(os.path.join(HERE, "metadata.json"), encoding="utf-8"))
    version = meta["versions"][0]["version"]
    out_dir = os.path.join(ROOT, "build", "kicad-plugin")
    os.makedirs(out_dir, exist_ok=True)
    out = os.path.join(out_dir, "rubberrouter-kicad-%s.zip" % version)
    with zipfile.ZipFile(out, "w", zipfile.ZIP_DEFLATED) as z:
        z.write(os.path.join(HERE, "metadata.json"), "metadata.json")
        z.write(os.path.join(HERE, "resources", "icon.png"), "resources/icon.png")
        package = os.path.join(HERE, "rubberrouter")
        for name in sorted(os.listdir(package)):
            path = os.path.join(package, name)
            if os.path.isfile(path) and not name.endswith(".pyc"):
                z.write(path, "plugins/" + name)
        z.write(jar, "plugins/jar/" + os.path.basename(jar))
    print("%s (%s, %.1f MB)" % (out, os.path.basename(jar), os.path.getsize(out) / 1e6))


if __name__ == "__main__":
    main()

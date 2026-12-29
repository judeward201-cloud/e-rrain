"""Which of moddev's mods a test viewer loads (used by testenv.ps1 client, G5.4.17), and which a server with
all of them loads (server -AllMods, G5.4.32: --server, see below).

The slot server only has mcpfabric, C2ME and Distant Horizons. A viewer with content mods (Create, ...) can't join it, so
those are left out. Decided from the jars' own metadata, so mods the user adds later are handled too:
  1. a jar that ships game data (data/**/*.json, .nbt, .mcfunction), itself or in a jar nested in it, is left out;
  2. so is a jar with a required dependency on a left-out one (repeated);
  3. so is a library that other jars require on both sides, when all of those are left out (repeated). A mod that says it
     is client-only is never such a library: Submarine requires Sodium (on the client), but Sodium stays.
Jars matching --keep (what the server loads too) always stay. earth_terrain-*.jar is ignored: testenv.ps1 handles it.

With --server, the other way round, only client-only mods are left out (Sodium crashes a dedicated server): a jar that says so
in its neoforge.mods.toml (its minecraft and neoforge dependencies have side="CLIENT", or clientSideOnly=true), and a jar
that requires one of those on both sides. --keep only counts for the viewer.

  python viewer_mods.py <mods folder> [--server] [--keep PATTERN ...]    prints JSON: {"keep": [names], "out": {name: reason}}

Only reads. Tests: python tools/testenv/test_viewer_mods.py
"""
import argparse
import fnmatch
import io
import json
import re
import sys
import tomllib
import zipfile
from pathlib import Path

DATA = re.compile(r"data/.+\.(json|nbt|mcfunction)$")


class Jar:
    def __init__(self):
        self.ids, self.requires, self.data = set(), set(), 0
        self.requires_both = set()  # the part of requires that isn't only for the client
        self.client_only = False    # the jar's own mods need minecraft or neoforge on the client only


def read_jar(source, jar=None):
    """Mod ids, required mod ids and number of data files of a jar, with those of the jars nested in it."""
    nested = jar is not None
    jar = jar or Jar()
    with zipfile.ZipFile(source) as z:
        for name in z.namelist():
            if DATA.match(name):
                jar.data += 1
            elif name.startswith("META-INF/jarjar/") and name.endswith(".jar"):
                read_jar(io.BytesIO(z.read(name)), jar)
            elif name == "META-INF/neoforge.mods.toml":
                toml = tomllib.loads(z.read(name).decode("utf-8-sig"))
                jar.ids |= {m["modId"] for m in toml.get("mods", []) if "modId" in m}
                deps = toml.get("dependencies", {})
                deps = [d for v in deps.values() for d in v] if isinstance(deps, dict) else deps
                if not nested:
                    sides = {str(d.get("side", "BOTH")).upper() for d in deps if d.get("modId") in ("minecraft", "neoforge")}
                    jar.client_only = sides == {"CLIENT"} or toml.get("clientSideOnly") is True
                for dep in deps:
                    # "type" defaults to required; "mandatory" is the older spelling.
                    if str(dep.get("type", "required")).lower() == "required" and dep.get("mandatory", True):
                        jar.requires.add(dep.get("modId"))
                        if str(dep.get("side", "BOTH")).upper() != "CLIENT":
                            jar.requires_both.add(dep.get("modId"))
    return jar


def owners_of(jars):
    """A function: file names of the other jars that have one of the mod ids."""
    owner = {}
    for name, jar in jars.items():
        for i in jar.ids:
            owner.setdefault(i, set()).add(name)
    return lambda name, ids: {o for i in ids - jars[name].ids for o in owner.get(i, ())} - {name}


def choose_server(jars):
    """{file name: reason} of the jars a dedicated server can't load."""
    owners = owners_of(jars)
    out = {n: "client-only" for n, j in jars.items() if j.client_only}
    changed = True
    while changed:
        changed = False
        for n, j in jars.items():
            gone = sorted(owners(n, j.requires_both) & out.keys())
            if n not in out and gone:
                out[n] = "needs " + ", ".join(gone)
                changed = True
    return out


def choose(jars, keep=()):
    """jars: {file name: Jar}. Returns {file name: reason} of those to leave out."""
    fixed = {n for n in jars if any(fnmatch.fnmatch(n.lower(), k.lower()) for k in keep)}
    owners = owners_of(jars)
    needs = {n: owners(n, j.requires) for n, j in jars.items()}
    users_of = {n: set() for n in jars}
    for n, j in jars.items():
        for o in owners(n, j.requires_both):
            users_of[o].add(n)
    out = {n: f"{j.data} data files" for n, j in jars.items() if j.data and n not in fixed}
    changed = True
    while changed:
        changed = False
        for n in jars:
            if n in out or n in fixed:
                continue
            gone = sorted(needs[n] & out.keys())
            users = users_of[n]
            if gone:
                out[n] = "needs " + ", ".join(gone)
            elif users and users <= out.keys() and not jars[n].client_only:
                out[n] = "only used by " + ", ".join(sorted(users))
            else:
                continue
            changed = True
    return out


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("mods")
    ap.add_argument("--server", action="store_true")
    ap.add_argument("--keep", nargs="*", default=[])
    a = ap.parse_args()
    jars = {}
    for f in sorted(Path(a.mods).glob("*.jar")):
        if f.name.lower().startswith("earth_terrain-"):
            continue
        try:
            jars[f.name] = read_jar(f)
        except Exception as e:
            sys.exit(f"Can't read {f}: {e}")
    out = choose_server(jars) if a.server else choose(jars, a.keep)
    print(json.dumps({"keep": [n for n in jars if n not in out], "out": out}))


if __name__ == "__main__":
    main()

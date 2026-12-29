"""Tests for viewer_mods.py on made-up jars: python tools/testenv/test_viewer_mods.py"""
import io
import json
import subprocess
import sys
import tempfile
import unittest
import zipfile
from pathlib import Path

SCRIPT = Path(__file__).with_name("viewer_mods.py")
DATA = ["data/x/recipe/a.json"]


def jar(ids=(), deps=(), files=(), nested=(), side="BOTH", head=""):
    """deps: (mod id, type or None, side)."""
    buf = io.BytesIO()
    with zipfile.ZipFile(buf, "w") as z:
        if ids:
            toml = head + "".join(f'[[mods]]\nmodId="{i}"\n' for i in ids)
            for d, kind, s in [("minecraft", "required", side), *deps]:
                toml += f'[[dependencies.{ids[0]}]]\nmodId="{d}"\nside="{s}"\n' + (f'type="{kind}"\n' if kind else "")
            z.writestr("META-INF/neoforge.mods.toml", toml)
        for f in files:
            z.writestr(f, "{}")
        for i, n in enumerate(nested):
            z.writestr(f"META-INF/jarjar/n{i}.jar", n)
    return buf.getvalue()


class ViewerMods(unittest.TestCase):
    def left_out(self, jars, *keep, server=False):
        with tempfile.TemporaryDirectory() as d:
            for name, content in jars.items():
                (Path(d) / f"{name}.jar").write_bytes(content)
            r = subprocess.run([sys.executable, str(SCRIPT), d, *(["--server"] if server else []), "--keep", *keep], capture_output=True, text=True)
        self.assertEqual(r.returncode, 0, r.stderr)
        res = json.loads(r.stdout)
        self.assertFalse(set(res["keep"]) & res["out"].keys())
        return {n[:-4] for n in res["out"]}

    def test_data_files(self):
        self.assertEqual(self.left_out({
            "content": jar(["content"], files=DATA),
            "bundle": jar(nested=[jar(["inner"], files=["data/x/structure/a.nbt"])]),
            "client": jar(["client"], files=["assets/x/lang/en_us.json", "data/", "pack.mcmeta"]),
        }), {"content", "bundle"})

    def test_requires_left_out(self):
        self.assertEqual(self.left_out({
            "create": jar(["create"], files=DATA),
            "addon": jar(["addon"], [("create", None, "BOTH")]),
            "addon2": jar(["addon2"], [("addon", "required", "BOTH")]),
            "clientaddon": jar(["ca"], [("create", "required", "CLIENT")]),
            "compat": jar(["compat"], [("create", "optional", "BOTH")]),
        }), {"create", "addon", "addon2", "clientaddon"})

    def test_libraries(self):
        self.assertEqual(self.left_out({
            "content": jar(["content"], [("lib", "required", "BOTH"), ("shared", "required", "BOTH")], DATA),
            "lib": jar(["lib"], [("deeplib", "required", "BOTH")]),
            "deeplib": jar(["deeplib"]),
            "shared": jar(["shared"]),
            "client": jar(["client"], [("shared", "required", "BOTH")]),
            "alone": jar(["alone"]),
        }), {"content", "lib", "deeplib"})

    def test_client_mods_are_no_library(self):
        self.assertEqual(self.left_out({
            "content": jar(["content"], [("sodium", "required", "CLIENT"), ("iris", "required", "BOTH")], DATA),
            "sodium": jar(["sodium"]),
            "iris": jar(["iris"], side="CLIENT"),
        }), {"content"})

    def test_nested_ids(self):
        self.assertEqual(self.left_out({
            "jei": jar(["jei"], [("mezz_config", "required", "BOTH")]),
            "mezz": jar(nested=[jar(["mezz_config"])]),
            "content": jar(["content"], [("mezz_config", "required", "BOTH")], DATA),
        }), {"content"})

    def test_keep(self):
        self.assertEqual(self.left_out({
            "c2me-1": jar(["c2me"], files=DATA),
            "earth_terrain-1": jar(["earth_terrain"], files=DATA),
        }, "c2me-*.jar"), set())

    def test_server_leaves_out_client_only(self):
        self.assertEqual(self.left_out({
            "content": jar(["content"], [("sodium", "required", "CLIENT"), ("map", "optional", "CLIENT")], DATA),
            "sodium": jar(["sodium"], side="CLIENT"),
            "old": jar(["old"], head="clientSideOnly=true\n"),
            "oldboth": jar(["oldboth"], head="clientSideOnly=false\n"),
            "addon": jar(["addon"], [("sodium", "required", "BOTH")]),
            "addon2": jar(["addon2"], [("addon", None, "BOTH")]),
            "compat": jar(["compat"], [("sodium", "optional", "BOTH")]),
            "map": jar(["map"]),
            "bundle": jar(["bundle"], nested=[jar(["renderer"], side="CLIENT")]),
        }, server=True), {"sodium", "old", "addon", "addon2"})


if __name__ == "__main__":
    unittest.main()

"""Compare both checkouts and inspect their release artifacts without changing files."""
import hashlib
import json
import re
import zipfile
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]


def require(value, message):
    if not value:
        raise SystemExit(message)


def inspect(project):
    props = dict(line.split("=", 1) for line in (project / "gradle.properties").read_text().splitlines()
                 if "=" in line and not line.startswith("#"))
    version = props["mod_version"]
    game = props["minecraft_version"]
    require(version.endswith("+" + game), "Wrong game suffix")
    src = {f.name: f.read_text(encoding="utf8") for f in (project / "src").rglob("*") if f.is_file()}
    network = src["PlayerListNetwork.java"]
    controls = sorted(re.findall(r'action\("(\w+)", "([a-z_ ]+)"', src["PlayerControlScreen.java"]))
    require(len(controls) == 14, "Unexpected control count")
    for key, path in controls:
        require(f'"{key}", "{path}"' in network, f"Missing server action {key}")
    require('sendCommand("player "' not in src["PlayerControlScreen.java"], "Unguarded action")
    languages = {}
    for lang in ("en_us", "zh_cn"):
        data = json.loads(src[lang + ".json"])
        if "category.org-player-controller" in data:
            data["key.category.org-player-controller.main"] = data.pop("category.org-player-controller")
        languages[lang] = data
    require({k: v.count("%s") for k, v in languages["en_us"].items()} ==
            {k: v.count("%s") for k, v in languages["zh_cn"].items()}, "Language keys or arguments differ")
    jar = project / "build/libs" / (props["archives_base_name"] + "-" + version + ".jar")
    with zipfile.ZipFile(jar) as archive:
        meta = json.loads(archive.read("fabric.mod.json"))
        require(meta["version"] == version.lstrip("v"), "Stale jar")
        require(not any(name.endswith(("/Probe.class", "/ControllerTest.class")) for name in archive.namelist()),
                "Tests in release")
        for lang in languages:
            name = lang + ".json"
            require(json.loads(archive.read("assets/org-player-controller/lang/" + name)) == json.loads(src[name]),
                    "Stale language resource")
    print(version, hashlib.sha256(jar.read_bytes()).hexdigest())
    return {
        "version": version.split("+")[0],
        "screens": sorted(n for n in src if n.endswith("Screen.java")),
        "controls": controls,
        "commands": sorted(re.findall(r'\.literal\("(opc\w+)"', network)),
        "channels": sorted(re.findall(r'MOD_ID, "(\w+)"', network)),
        "codecs": re.findall(r'(?:PacketCodecs|ByteBufCodecs)\.(\w+)(?:\((\w+)\))?',
                             network.replace("stringUtf8", "string").replace("BOOLEAN", "BOOL")),
        "records": re.findall(r'public record (\w+\(.*?\))', " ".join(network.split())),
        "languages": languages,
        "tests": sorted(re.findall(r'@Test public void (\w+)', src["ControllerTest.java"])),
    }


if __name__ == "__main__":
    a, b = [inspect(ROOT / name) for name in ("org-player-controller", "org-player-controller-26.3")]
    for field in a:
        require(a[field] == b[field], "Mismatch in " + field)
    print("PASS", len(a["controls"]), "controls,", len(a["tests"]), "tests,",
          len(a["languages"]["en_us"]), "translation keys per language")

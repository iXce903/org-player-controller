"""Compare both checkouts and inspect their release artifacts without changing files."""
import hashlib
import json
import re
import zipfile
from pathlib import Path

LEGACY = Path(__file__).resolve().parents[1]
MULTI = LEGACY.with_name("org-player-controller-26.x")


def require(value, message):
    if not value:
        raise SystemExit(message)


def properties(folder):
    lines = (folder / "gradle.properties").read_text(encoding="utf8").splitlines()
    pairs = (line.split("=", 1) for line in lines if "=" in line and not line.lstrip().startswith(("#", "!")))
    return {key.strip(): value.strip() for key, value in pairs}


def stonecutter_games(project):
    settings = (project / "settings.gradle").read_text(encoding="utf8")
    match = re.search(r"^\s*versions\s*\(([^)]*)\)", settings, re.M)
    require(match, "Missing Stonecutter versions(...) in settings.gradle")
    games = re.findall(r"""['"](\d+\.\d+(?:\.\d+)?)['"]""", match[1])
    configured = {p.parent.name for p in (project / "versions").glob("*/gradle.properties")}
    require(games and len(set(games)) == len(games) and set(games) == configured,
            f"Stonecutter targets {games} differ from version configs {sorted(configured)}")
    return games


def releases(project, props):
    version = props["mod_version"]
    if "minecraft_version" in props:
        game = props["minecraft_version"]
        require(version.endswith("+" + game), f"{project.name}: wrong game suffix")
        depends = json.loads((project / "src/main/resources/fabric.mod.json").read_bytes())["depends"]
        require(depends["minecraft"] == game, f"{project.name}: wrong Minecraft dependency")
        yield version, depends
        return

    require("+" not in version, f"{project.name}: expected a shared version without game suffix")
    for game in stonecutter_games(project):
        config = properties(project / "versions" / game)
        require(config["fabric_api_version"].endswith("+" + game), f"{game}: wrong Fabric API target")
        with zipfile.ZipFile(project / "deps" / config["org_jar"]) as org:
            metadata = json.loads(org.read("fabric.mod.json"))
        require(metadata["id"] == "carpet-org-addition", f"{game}: unexpected Org dependency")
        yield f"{version}+{game}", {
            "minecraft": game if game.count(".") == 2 else game + ".x",
            "fabricloader": metadata["depends"]["fabricloader"],
            "carpet-org-addition": ">=" + config["org_min_version"],
        }


def check_jar(jar, version, depends, src):
    with zipfile.ZipFile(jar) as archive:
        meta = json.loads(archive.read("fabric.mod.json"))
        require(meta["id"] == "org-player-controller" and meta["version"] == version.removeprefix("v"),
                f"{jar.name}: unexpected mod ID or version")
        for key, expected in depends.items():
            actual = meta["depends"].get(key)
            require(actual == expected, f"{jar.name}: {key} expected {expected}, got {actual}")
        require(not any(name.endswith(("/Probe.class", "/ControllerTest.class")) for name in archive.namelist()),
                f"{jar.name}: tests in release")
        for name in src:
            if name.endswith("Screen.java"):
                entry = "com/ixce/orgplayercontroller/client/screen/" + Path(name).stem + ".class"
                require(entry in archive.namelist(), f"{jar.name}: missing {entry}")
        for name in ("en_us.json", "zh_cn.json"):
            require(json.loads(archive.read("assets/org-player-controller/lang/" + name)) == json.loads(src[name]),
                    f"{jar.name}: stale {name}")
    print(version, hashlib.sha256(jar.read_bytes()).hexdigest())


def inspect(project):
    src = {f.name: f.read_text(encoding="utf8") for f in (project / "src").rglob("*")
           if f.suffix in (".java", ".json") and f.is_file()}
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
    props = properties(project)
    base = props["archives_base_name"]
    targets = list(releases(project, props))
    for version, depends in targets:
        check_jar(project / "build/libs" / f"{base}-{version}.jar", version, depends, src)
    # Compare concrete screens across branches, including all base classes in each JAR check above.
    return len(targets), {
        "screens": sorted(n for n in src if n.endswith("Screen.java")
                          and not re.search(r"\babstract\s+class\s+" + Path(n).stem + r"\b", src[n])),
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
    try:
        count_a, a = inspect(LEGACY)
        count_b, b = inspect(MULTI)
    except (OSError, KeyError, ValueError, zipfile.BadZipFile) as error:
        raise SystemExit(f"Parity check failed: {error}") from error
    for field in a:
        require(a[field] == b[field], "Mismatch in " + field)
    print("PASS", count_a + count_b, "JARs,", len(a["screens"]), "screens,",
          len(a["controls"]), "controls,", len(a["tests"]), "test names,",
          len(a["languages"]["en_us"]), "translation keys per language")

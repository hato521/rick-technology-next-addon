"""Prepare a separate Forge probe mod after build.py; use only a disposable test server."""
import argparse
import json
import os
import re
from pathlib import Path
import shutil
import subprocess
import zipfile


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--server", type=Path, required=True, help="Disposable Forge 1.20.1 server directory")
    args = parser.parse_args()
    project = Path(__file__).resolve().parents[1]
    version = re.search(r'^VERSION = "([^"]+)"', (project / "build.py").read_text(encoding="utf-8"), re.MULTILINE).group(1)
    build = project / "build"
    scratch = build / "parallel-probe"
    classes, sources = scratch / "classes", scratch / "sources"
    classes.mkdir(parents=True, exist_ok=True)
    sources.mkdir(exist_ok=True)
    names = ["ParallelProbeMod", "HuntWorldsRuntimeProbe", "Beta10LootRuntimeProbe", "PortalWeaponRuntimeProbe", "MirrorInventorySafetyTest", "PortableContainersRuntimeProbe", "NetherLocateRuntimeProbe", "ParallelEndTickRuntimeProbe", "ParallelEndProbeReadMixin", "ParallelWorldRuntimeProbe", "MultiverseCoreRuntimeProbe", "ParallelRefusalRuntimeProbe", "UniverseTravelRuntimeProbe", "NetherRuinRuntimeProbe", "ParallelEndRuntimeProbe", "ParallelEndEntitiesRuntimeProbe", "ParallelEndProbeSupport", "ParallelEndProbeFaults", "MacroTerrainRuntimeProbe", "MacroTerrainProbeFixture", "MirrorSourceRuntimeProbe",
             "MirrorPipelineRuntimeProbe", "UniverseLifecycleRuntimeProbe", "UniverseRecoveryRuntimeProbe",
             "UniverseLoginRuntimeProbe", "UniverseAsyncTravelRuntimeProbe", "UniverseBorderRuntimeProbe",
             "ModCompatibilityFixtures", "ModCompatibilityRuntimeProbe", "LazyLootRuntimeProbe", "ParallelThemeRuntimeProbe", "UniverseDiskRuntimeProbe", "ContainerProvenanceRuntimeProbe", "ParallelRuinLootRuntimeProbe", "Beta4RulesRuntimeProbe", "ParallelStructureRuntimeProbe", "Beta5ResourcesRuntimeProbe"]
    generated = []
    for name in names:
        source = project / f"src/test/java/cn/zzydd/ricktechnology/addon/parallel/{name}.java"
        text = source.read_text(encoding="utf-8").replace("package cn.zzydd.ricktechnology.addon.parallel;",
            "package cn.zzydd.ricktechnology.probe;\nimport cn.zzydd.ricktechnology.addon.parallel.*;")
        for probe_name in names:
            text = text.replace("cn.zzydd.ricktechnology.addon.parallel." + probe_name, "cn.zzydd.ricktechnology.probe." + probe_name)
        if name == "ParallelEndProbeReadMixin":
            text = text.replace("package cn.zzydd.ricktechnology.probe;",
                "package cn.zzydd.ricktechnology.probe.mixin;\nimport cn.zzydd.ricktechnology.probe.ParallelEndTickRuntimeProbe;")
        text = text.replace("WorldMountAdapter.atomicWrite(result,expected)",
                            "NbtIo.writeCompressed(expected,result.toFile())")
        target = sources / source.name
        target.write_text(text, encoding="utf-8")
        generated.append(str(target))
    generated.extend(str(path) for path in sorted((project / "src/test/java/cn/zzydd/ricktechnology/probe/citadel").glob("*.java")))

    compile_args = read_args(build / "compile.args")
    classpath = str(build / "classes") + os.pathsep + compile_args[compile_args.index("-classpath") + 1]
    run_args("javac", scratch / "compile.args", ["--release", "17", "-encoding", "UTF-8", "-proc:none",
             "-cp", classpath, "-d", str(classes), *generated])
    development = scratch / "probe-named.jar"
    with zipfile.ZipFile(development, "w", zipfile.ZIP_DEFLATED) as archive:
        archive.writestr("META-INF/MANIFEST.MF", "Manifest-Version: 1.0\r\nMixinConfigs: rtaddon.probe.mixins.json\r\n\r\n")
        archive.writestr("rtaddon.probe.mixins.json", json.dumps({
            "required": True, "minVersion": "0.8.5", "compatibilityLevel": "JAVA_17",
            "package": "cn.zzydd.ricktechnology.probe.mixin", "mixins": ["ParallelEndProbeReadMixin"]}))
        for path in sorted(classes.rglob("*.class")):
            archive.write(path, path.relative_to(classes).as_posix())
        archive.writestr("META-INF/mods.toml", 'modLoader="javafml"\nloaderVersion="[47,)"\nlicense="All Rights Reserved"\n'
                        '[[mods]]\nmodId="parallel_world_probe"\nversion="1"\ndisplayName="Disposable parallel probe"\n'
                        '[[dependencies.parallel_world_probe]]\nmodId="rick_technology_addon"\nmandatory=true\n'
                        f'versionRange="[{version}]"\nordering="AFTER"\nside="BOTH"\n')
        archive.writestr("pack.mcmeta", '{"pack":{"pack_format":15,"description":"Disposable parallel universe probe"}}')
        archive.writestr("data/minecraft/tags/items/music_discs.json", json.dumps({"replace":False,"values":["parallel_world_probe:ruin_disc"]}))
        archive.writestr("data/parallel_world_probe/loot_tables/chests/lazy.json", json.dumps({
            "type":"minecraft:chest", "pools":[{"rolls":1,"entries":[{"type":"minecraft:item","name":"minecraft:diamond",
            "functions":[{"function":"minecraft:set_count","count":64}]}]}]}))
        archive.writestr("data/parallel_world_probe/loot_tables/chests/provenance.json", json.dumps({
            "type":"minecraft:chest", "pools":[{"rolls":1,"entries":[{"type":"minecraft:item","name":"minecraft:diamond",
            "functions":[{"function":"minecraft:set_count","count":20}]}]}]}))

    remap_args = read_args(build / f"remap-rick_technology_addon-{version}.args")
    production = scratch / "probe-srg.jar"
    remap_args[remap_args.index("--input") + 1] = str(development)
    remap_args[remap_args.index("--output") + 1] = str(production)
    # Probe calls can name an addon subclass while the inherited method is a mapped MC member
    # (for example NetherRuinLedger.setDirty). Include its hierarchy when remapping the probe.
    remap_args.extend(["--lib", str(build / "addon-dev.jar")])
    run_args("java", scratch / "remap.args", remap_args)
    mods = args.server.resolve() / "mods"
    mods.mkdir(parents=True, exist_ok=True)
    shutil.copy2(project / f"dist/rick_technology_addon-{version}.jar", mods / f"rick_technology_addon-{version}.jar")
    shutil.copy2(production, mods / "parallel-integration-probe.jar")
    print("Prepared separate probe JAR; production JAR copied unchanged.")
    print("Use -Dparallel.probe=citadel|citadel-voice|citadel-recovery|citadel-manual-resume|citadel-map-upgrade|citadel-retry-lock|beta10-loot|portal-weapon|multiverse-core|border-fix-suite|crash-suite|pipeline|machine|machine-tick|markers|lazy-loot|fault-tick|compatibility|recovery|login|travel|lifecycle|border|theme|ruin-loot|beta4-rules|beta5-resources|structure-locate|disk|provenance|capture|world before the Forge launch arguments.")


def read_args(path):
    return [json.loads(line) for line in path.read_text(encoding="utf-8").splitlines()]


def run_args(command, path, arguments):
    path.write_text("\n".join(json.dumps(value) for value in arguments), encoding="utf-8")
    prefix = "-J" if command == "javac" else ""
    subprocess.run([command, prefix + "-Dfile.encoding=UTF-8", prefix + "-Duser.language=en", "@" + str(path)], check=True)


if __name__ == "__main__":
    main()

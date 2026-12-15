"""Build only the disposable Citadel trade export probe against the packaged 1.5.1 addon."""

import argparse
import os
import re
from pathlib import Path
import shutil
import tempfile
import zipfile

from prepare_parallel_probe import read_args, run_args


METADATA = '''modLoader="javafml"
loaderVersion="[47,)"
license="All Rights Reserved"
[[mods]]
modId="citadel_trade_probe"
version="1"
displayName="Disposable Citadel trade export probe"
[[dependencies.citadel_trade_probe]]
modId="rick_technology_addon"
mandatory=true
versionRange="[{version}]"
ordering="AFTER"
side="SERVER"
'''


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--output-jar", type=Path, required=True, help="New probe JAR path; put it only on a disposable Forge server")
    options = parser.parse_args()
    output = options.output_jar.resolve()
    if output.suffix.lower() != ".jar" or output.exists() or not output.parent.is_dir():
        parser.error("--output-jar must be a new .jar path inside an existing directory")
    project = Path(__file__).resolve().parents[1]
    version = re.search(r'^VERSION = "([^"]+)"', (project / "build.py").read_text(encoding="utf-8"), re.MULTILINE).group(1)
    build = project / "build"
    addon_dev = build / "addon-dev.jar"
    addon_release = project / "dist" / f"rick_technology_addon-{version}.jar"
    compile_args = build / "compile.args"
    remap_args = build / f"remap-rick_technology_addon-{version}.args"
    for path in (addon_release, addon_dev, compile_args, remap_args):
        if not path.is_file():
            parser.error(f"First build the final {version} addon via the project build entrypoint; missing {path}")

    source = project / "src/test/java/cn/zzydd/ricktechnology/addon/citadel/trade/CitadelTradeRuntimeProbe.java"
    javac = read_args(compile_args)
    classpath = str(addon_dev) + os.pathsep + javac[javac.index("-classpath") + 1]
    with tempfile.TemporaryDirectory(prefix="citadel-trade-probe-") as temporary:
        scratch = Path(temporary)
        classes = scratch / "classes"
        named = scratch / "named.jar"
        mapped = scratch / "mapped.jar"
        run_args("javac", scratch / "compile.args", ["--release", "17", "-encoding", "UTF-8", "-proc:none",
                 "-cp", classpath, "-d", str(classes), str(source)])
        with zipfile.ZipFile(named, "w", zipfile.ZIP_DEFLATED) as archive:
            archive.writestr("META-INF/mods.toml", METADATA.format(version=version))
            archive.writestr("pack.mcmeta", '{"pack":{"pack_format":15,"description":"Disposable Citadel trade probe"}}')
            for path in sorted(classes.rglob("*.class")):
                archive.write(path, path.relative_to(classes).as_posix())
        remap = read_args(remap_args)
        remap[remap.index("--input") + 1] = str(named)
        remap[remap.index("--output") + 1] = str(mapped)
        remap.extend(["--lib", str(addon_dev)])
        run_args("java", scratch / "remap.args", remap)
        with output.open("xb") as destination, mapped.open("rb") as artifact:
            shutil.copyfileobj(artifact, destination)

    print(f"Prepared separate probe: {output}")
    print(f"Use the unchanged final addon: {addon_release}")
    print('Start the disposable server with "-Dcitadel.trade.probe.output=<absolute output directory>" before Forge args.')


if __name__ == "__main__":
    main()

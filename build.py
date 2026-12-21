#!/usr/bin/env python3
"""Build and verify the addon against real, hash-pinned dependencies (Python 3.10+, JDK 17).

Usage: python build.py --base /path/to/rick_technology-1.20.1-1.0.4beta11.jar
The base JAR is read only. Minecraft/base binaries and mappings are never packaged.
"""
import argparse
import concurrent.futures
import hashlib
import json
import re
import os
from pathlib import Path
import shutil
import subprocess
import urllib.request
import zipfile

from build_tools.mappings import compose
from build_tools.upgrade_resources import verify as verify_upgrade_resources
from build_tools.weapon_resources import verify as verify_weapon_resources
from build_tools.energy_core_resources import verify as verify_energy_core_resources

ROOT = Path(__file__).resolve().parent
VERSION = "1.5.4beta15"
TEST_PACKAGE = "cn.zzydd.ricktechnology.addon"


def sha256(path):
    return hashlib.sha256(path.read_bytes()).hexdigest()


def zip_entry(archive, name, data):
    entry = zipfile.ZipInfo(name, (2026, 1, 1, 0, 0, 0))
    entry.compress_type = zipfile.ZIP_DEFLATED
    entry.external_attr = 0o644 << 16
    archive.writestr(entry, data)


def pass_lines(path):
    # Native log lines can use the Windows console code page. The PASS protocol is ASCII.
    return [match.group(1) for line in path.read_text(encoding="utf-8", errors="replace").splitlines()
            if (match:=re.search(r"(?:^|\[STDOUT\]: )(PASS .*)$",line))]


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--base", required=True, type=Path)
    parser.add_argument("--btc", type=Path, help="Optional BTC 0.0.1 or 0.0.2 release JAR for with/without-BTC hook verification")
    parser.add_argument("--ping", type=Path, help="Optional original Ping-Wheel 1.12.1 JAR for read-only event/codec verification")
    parser.add_argument("--cache", type=Path, default=ROOT / ".build-cache")
    parser.add_argument("--java", default="java")
    parser.add_argument("--forge-runtime", type=Path, default=ROOT / "../../forge-server/libraries/net/minecraftforge/forge/1.20.1-47.4.27/forge-1.20.1-47.4.27-server.jar",
                        help="Actual Forge-patched 1.20.1 SRG server JAR for Forge-only hook and ABI verification")
    parser.add_argument("--offline", action="store_true")
    parser.add_argument("--prepared", action="store_true", help="Reuse this workspace's prepared dependencies without hashes or downloads; compile and test current sources/artifact")
    parser.add_argument("--benchmark-y", action="store_true", help="Also run the optional native in-memory Y search microbenchmark (no timing pass/fail threshold)")
    parser.add_argument("--test-workers", type=int, choices=range(1, 5), default=1,
                        help="Concurrent isolated feature JVMs (1-4); source and release phases remain separate")
    args = parser.parse_args()
    base, cache = args.base.resolve(), args.cache.resolve()
    # Keep the artifact name, Forge metadata and BOOT diagnostic in the same release.
    metadata=(ROOT / "src/main/resources/META-INF/mods.toml").read_text(encoding="utf-8")
    bootstrap=(ROOT / "src/main/java/cn/zzydd/ricktechnology/addon/RickTechnologyAddon.java").read_text(encoding="utf-8")
    assert re.search(r'^version="'+re.escape(VERSION)+r'"$',metadata,re.MULTILINE), "Forge version differs from release"
    assert re.search(r'public static final String VERSION = "'+re.escape(VERSION)+r'";',bootstrap), "BOOT version differs from release"
    lock = json.loads((ROOT / "dependencies.lock.json").read_text())
    # 构建和验证报告共用 Forge 的本体配套版本。旧本体即使改名也缺少公共日志接口。
    dependency = re.search(r'^modId\s*=\s*"rick_technology"\s+mandatory\s*=\s*true\s+'
                           r'versionRange\s*=\s*"\[([0-9A-Za-z.+-]+)\]"', metadata, re.MULTILINE)
    if not dependency:
        raise SystemExit("Expected a single required Rick Technology version in mods.toml.")
    base_version = dependency.group(1)
    with zipfile.ZipFile(base) as jar:
        base_metadata = jar.read("META-INF/mods.toml").decode()
        required = ("api/PortalLifecycle", "api/GunModels", "client/api/GunClientModels",
                    "api/WaypointNoteAccess", "network/NoteSession", "api/PortalSeverancePolicy", "api/RickDiagnostics")
        if (not re.search(r'^modId\s*=\s*"rick_technology"', base_metadata, re.MULTILINE)
                or not re.search(r'^version\s*=\s*"'+re.escape(base_version)+r'"', base_metadata, re.MULTILINE)
                or any("cn/zzydd/mcmod/rick_technology/"+entry+".class" not in jar.namelist() for entry in required)):
            raise SystemExit(f"The matching Rick Technology {base_version} release JAR with the public diagnostics API is required.")
    btc=args.btc.resolve() if args.btc else None
    if btc:
        with zipfile.ZipFile(btc) as jar:
            metadata = jar.read("META-INF/mods.toml").decode()
            # 0.0.2 的 beta 序号不决定兼容性。继续校验选装包的实际接口和 Mixin。
            version = re.search(r'^version\s*=\s*"(0\.0\.(?:1|2(?:beta[1-9]\d*)?))"', metadata, re.MULTILINE)
            if 'modId="rick_technology_btc"' not in metadata or version is None:
                raise SystemExit("Expected Rick Technology BTC 0.0.1 or 0.0.2 for optional hook verification")
            hud = "cn/zzydd/mcmod/rick_technology_btc/client/BoundaryHud.class"
            assert (hud in jar.namelist()) == (version.group(1) == "0.0.1"), "BTC boundary HUD differs from this release's contract"
    ping=args.ping.resolve() if args.ping else None
    ping_hash="71692ad5d2b410ebcfbe3bb6bdf151c40ea75d012c75aff3c6c1a37abf9e8057"
    if ping and not args.prepared and sha256(ping)!=ping_hash:
        raise SystemExit("Ping-Wheel JAR differs from the verified 1.12.1 build. Inspect the event channel/codec first.")
    resource_result=("Prepared dependency cache reused; resource hashes not executed." if args.prepared else
        verify_upgrade_resources(ROOT,base)+"\n"+verify_weapon_resources(ROOT)+"\n"+verify_energy_core_resources(ROOT,base))
    print(resource_result,flush=True)
    cache.mkdir(parents=True, exist_ok=True)
    work, dist = ROOT / "build", ROOT / "dist"
    work.mkdir(exist_ok=True)
    dist.mkdir(exist_ok=True)

    def fetch(item):
        destination = cache / item["filename"]
        if destination.is_file() and (args.prepared or sha256(destination) == item["sha256"]):
            return item["id"], destination
        if args.offline or args.prepared:
            raise RuntimeError("Missing or mismatched cached artifact: " + item["filename"])
        errors = []
        for url in item["urls"]:
            temporary = destination.with_suffix(destination.suffix + ".part")
            try:
                request = urllib.request.Request(url, headers={"User-Agent": "RickTechnologyAddonBuild/"+VERSION})
                with urllib.request.urlopen(request, timeout=45) as source, temporary.open("wb") as target:
                    shutil.copyfileobj(source, target)
                if sha256(temporary) != item["sha256"]:
                    raise ValueError("SHA256 mismatch")
                temporary.replace(destination)
                print("Downloaded", item["filename"], flush=True)
                return item["id"], destination
            except Exception as error:
                errors.append(f"{url}: {error}")
                temporary.unlink(missing_ok=True)
        raise RuntimeError("Cannot download " + item["filename"] + "\n" + "\n".join(errors))

    with concurrent.futures.ThreadPoolExecutor(max_workers=6) as pool:
        artifacts = dict(pool.map(fetch, lock["artifacts"]))
    dependencies = [artifacts[item["id"]] for item in lock["artifacts"] if item["scope"] == "dependency"]

    def java(label, arguments):
        # Java argument files support paths with spaces and avoid OS command-length limits.
        argument_file, log = work / (label + ".args"), work / (label + ".log")
        def quote(value):
            return '"' + str(value).replace("\\", "\\\\").replace('"', '\\"') + '"'
        argument_file.write_text("\n".join(quote(value) for value in arguments) + "\n", encoding="utf-8")
        with log.open("w", encoding="utf-8") as stream:
            result = subprocess.run([args.java, "-Dfile.encoding=UTF-8", "-Duser.language=en", "-Duser.country=US", "@" + str(argument_file)], cwd=ROOT,
                                    stdout=stream, stderr=subprocess.STDOUT)
        if result.returncode:
            print(log.read_text(errors="replace")[-12000:])
            raise SystemExit(f"{label} failed; full log: {log}")
        print("PASS", label, flush=True)
        return log

    def remap(source, destination, mapping, libraries, reverse=False, fixes=False):
        if args.prepared and destination.name in {"minecraft-mojmap.jar","minecraft-srg.jar","forge-mojmap.jar"}:
            if not destination.is_file():raise SystemExit("Prepared dependency is missing: "+str(destination))
            return
        signature = None if args.prepared else hashlib.sha256((sha256(source) + sha256(mapping) + str(reverse) + str(fixes)+repr(list(map(str,libraries)))
            + sha256(ROOT / "dependencies.lock.json")).encode()).hexdigest()
        stamp = destination.with_suffix(".fingerprint")
        if signature is not None and destination.exists() and stamp.exists() and stamp.read_text() == signature:
            with zipfile.ZipFile(destination) as archive:
                if archive.testzip() is None:
                    return
        options = ["-Xmx1g", "-jar", artifacts["renamer"], "--input", source, "--output", destination,
                   "--map", mapping, "--threads", "2"]
        if reverse:
            options.append("--reverse")
        if fixes:
            options.extend(["--ann-fix", "--record-fix", "--ids-fix", "--src-fix"])
        for library in libraries:
            options.extend(["--lib", library])
        java("remap-" + destination.stem, options)
        with zipfile.ZipFile(destination) as archive:
            assert archive.testzip() is None
        if signature is not None:stamp.write_text(signature)

    stripped = work / "minecraft-classes.jar"
    test_assets=work / "minecraft-test-assets.jar"
    with zipfile.ZipFile(artifacts["minecraft"]) as source, zipfile.ZipFile(stripped, "w") as target, zipfile.ZipFile(test_assets,"w") as resources:
        for entry in sorted(source.namelist()):
            if entry.endswith(".class"):
                zip_entry(target, entry, source.read(entry))
            elif entry in ("version.json","assets/minecraft/lang/en_us.json","data/.mcassetsroot","assets/.mcassetsroot") or entry.startswith("data/minecraft/structures/end_city/"):
                zip_entry(resources,entry,source.read(entry))
    mapping = work / "srg-to-mojmap.tsrg"
    with zipfile.ZipFile(artifacts["mcp"]) as archive:
        compose(artifacts["official_mappings"], archive.read("config/joined.tsrg").decode(), mapping)
    mc_named, forge_named, base_named = [work / name for name in
        ("minecraft-mojmap.jar", "forge-mojmap.jar", "rick-base-mojmap.jar")]
    remap(stripped, mc_named, artifacts["official_mappings"], dependencies, reverse=True, fixes=True)
    mc_srg = work / "minecraft-srg.jar"
    remap(mc_named, mc_srg, mapping, dependencies, reverse=True)
    # Forge's inherited SRG bridge methods must resolve against SRG input libraries.
    remap(artifacts["forge"], forge_named, mapping, [mc_srg, *dependencies])
    remap(base, base_named, mapping, [mc_srg, artifacts["forge"], *dependencies])
    mixinextras_common = work / "mixinextras-common.jar"
    with zipfile.ZipFile(artifacts["mixinextras"]) as archive:
        mixinextras_common.write_bytes(archive.read("META-INF/jars/MixinExtras-0.4.1.jar"))
    access_tools=work / "access-tools"
    access_tools.mkdir(exist_ok=True)
    dependency_cp=os.pathsep.join(map(str,dependencies))
    compile_mc=work / "minecraft-forge-compile.jar"
    access_source=ROOT / "build_tools/ForgeCompileAccess.java"
    # The IDE may hold the prepared compile library open on Windows. Rebuild it when its inputs change.
    if not args.prepared or not compile_mc.is_file() or not (access_tools / "ForgeCompileAccess.class").is_file() or compile_mc.stat().st_mtime_ns < max(
            mc_named.stat().st_mtime_ns,access_source.stat().st_mtime_ns):
        java("compile-forge-access",["com.sun.tools.javac.Main","--release","17","-classpath",dependency_cp,
            "-d",access_tools,access_source])
        compile_mc_tmp=work / "minecraft-forge-compile.tmp.jar"
        java("apply-forge-access",["-cp",str(access_tools)+os.pathsep+dependency_cp,"ForgeCompileAccess",mc_named,compile_mc_tmp])
        with zipfile.ZipFile(compile_mc_tmp) as patched:
            assert patched.testzip() is None, "Incomplete Forge compile dependency"
        compile_mc_tmp.replace(compile_mc)
    named_libraries = [compile_mc, forge_named, base_named, mixinextras_common, *dependencies]
    named_cp = os.pathsep.join(map(str, named_libraries))
    # The SRG->named Forge classes no longer match the original JAR signature. The original
    # SHA-pinned universal JAR stays untouched; use an explicitly unsigned TEST remap copy.
    forge_test=work / "forge-mojmap-test.jar"
    with zipfile.ZipFile(forge_named) as source,zipfile.ZipFile(forge_test,"w") as target:
        for name in sorted(source.namelist()):
            upper=name.upper()
            if upper=="META-INF/MANIFEST.MF" or (upper.startswith("META-INF/") and
                    (upper.endswith((".SF",".RSA",".DSA",".EC")) or upper.rsplit("/",1)[-1].startswith("SIG-"))):continue
            zip_entry(target,name,source.read(name))
    named_test_libraries=[forge_test if path==forge_named else path for path in named_libraries]
    mc_srg = work / "minecraft-srg.jar"
    remap(mc_named, mc_srg, mapping, dependencies, reverse=True)
    ping_named=work / "pingwheel-mojmap.jar"
    if ping:remap(ping,ping_named,mapping,[mc_srg,artifacts["forge"],*dependencies])
    classes, test_classes = work / "classes", work / "test-classes"
    for directory in (classes, test_classes):
        if directory.exists():
            shutil.rmtree(directory)
        directory.mkdir()
    java("compile", ["com.sun.tools.javac.Main", "--release", "17", "-encoding", "UTF-8", "-proc:none",
        "-classpath", named_cp, "-d", classes, *sorted((ROOT / "src/main/java").rglob("*.java"))])

    development = work / "addon-dev.jar"
    with zipfile.ZipFile(development, "w") as archive:
        zip_entry(archive, "META-INF/MANIFEST.MF", b"Manifest-Version: 1.0\r\nMixinConfigs: rick_technology_addon.mixins.json\r\n\r\n")
        for directory in (classes, ROOT / "src/main/resources"):
            for path in sorted(directory.rglob("*")):
                if path.is_file():
                    zip_entry(archive, path.relative_to(directory).as_posix(), path.read_bytes())
        zip_entry(archive, "META-INF/jarjar/mixinextras-forge-0.4.1.jar", artifacts["mixinextras"].read_bytes())
        zip_entry(archive, "META-INF/THIRD_PARTY_NOTICES.txt", (ROOT / "THIRD_PARTY_NOTICES.txt").read_bytes())
    production = dist / f"rick_technology_addon-{VERSION}.jar"
    remap(development, production, mapping, named_libraries, reverse=True)

    java("compile-tests", ["com.sun.tools.javac.Main", "--release", "17", "-encoding", "UTF-8", "-proc:none",
        "-classpath", str(classes) + os.pathsep + named_cp, "-d", test_classes,
        *sorted((ROOT / "src/test/java").rglob("*.java"))])
    shutil.copytree(ROOT / "src/test/resources", test_classes, dirs_exist_ok=True)
    java("test-selections", ["-ea", "-cp", os.pathsep.join(map(str, [test_classes, classes])), TEST_PACKAGE + ".SelectionBookTest"])
    java("test-portal-mechanics", ["-ea", "-cp", os.pathsep.join(map(str, [test_classes, classes])), TEST_PACKAGE + ".PortalMechanicsTest"])
    log_result = work / "test-addon-logs.result.txt"
    log_result.unlink(missing_ok=True)
    java("test-addon-logs", ["-ea", "-cp", os.pathsep.join(map(str, [test_classes, classes, *named_test_libraries])),
         TEST_PACKAGE + ".AddonFileLogTest"])
    if not log_result.exists() or "PASS addon logs:" not in log_result.read_text():
        raise SystemExit("Addon logging test did not complete: " + str(log_result))
    java("test-config", ["-ea", "-cp", os.pathsep.join(map(str, [test_classes, classes, *named_test_libraries])),
         TEST_PACKAGE + ".ConfigFallbackTest"])
    java("test-performance", ["-ea", "-cp", os.pathsep.join(map(str, [test_classes, classes, *named_test_libraries])),
         TEST_PACKAGE + ".logging.PerformanceTrackerTest"])
    ping_results=[java("test-ping-memory",["-ea","-cp",os.pathsep.join(map(str,[test_classes,classes])),TEST_PACKAGE+".PingMemoryTest"])]
    # Feature checks use native Minecraft effect/NBT/item classes, plus explicitly isolated fixtures.
    feature_cp=os.pathsep.join(map(str,[test_classes,classes,ROOT / "src/main/resources",test_assets,*named_test_libraries]))
    feature_tests=[("customs","network.CustomsPacketTest"),("research","network.ResearchTest"),
                   ("dice-billing","upgrade.DiceBillingTest"),
                   ("citadel-config","config.CitadelOptionsTest"),
                   ("citadel-blueprint","citadel.map.CitadelBlueprintTest"),
                   ("citadel-recovery-cycle","citadel.recovery.RecoveryCycleTest"),
                   ("citadel-return-sites","citadel.map.ReturnSitesTest"),
                   ("citadel-return-stock","citadel.recovery.ReturnStockTest"),
                   ("citadel-trade-policy","citadel.trade.CitadelTradePolicyTest"),
                   ("citadel-trade-offers","citadel.trade.CitadelTradeOffersTest"),
                   ("citadel-resident-voice-assets","citadel.resident.ResidentVoiceAssetsTest"),
                   ("weapon-config-fuel","WeaponConfigFuelTest"),
                   ("weapon-pressure","weapon.WeaponPressureTest"),
                   ("weapon-projectile","weapon.WeaponProjectileTest"),
                   ("projectile-tickets","weapon.ProjectileTicketsTest"),
                   ("weapon-portal-runtime","weapon.WeaponPortalRuntimeTest"),
                   ("laser-path-runtime","weapon.LaserPathRuntimeTest"),
                   ("weapon-impact-feedback","weapon.WeaponImpactFeedbackTest"),
                   ("shot-trail-cache","client.ShotTrailCacheTest"),
                   ("single-shot-motion","client.SingleShotMotionTest"),
                   ("halloween-visits","holiday.halloween.VisitTest"),
                   ("christmas-post","holiday.christmas.ChristmasPostTest"),
                   ("weapon-trace-packet","network.WeaponTracePacketTest"),
                   ("weapon-beam-packet","network.WeaponBeamPacketTest"),
                   ("weapon-beam-audience","network.WeaponBeamAudienceTest"),
                   ("beam-visual-cache","client.BeamVisualCacheTest"),
                   ("mining-laser-geometry","client.MiningLaserGeometryTest"),
                   ("weapon-movement","weapon.WeaponMovementTest"),
                   ("phase-speed","phase.PhaseSpeedTest"),
                   ("gear-admin","config.AdministratorOptionsTest"),
                   ("weapon-feedback-packet","network.WeaponFeedbackPacketTest"),
                   ("weapon-sound-profile","sound.WeaponSoundProfileTest"),
                   ("weapon-presentation","client.WeaponPresentationTest"),
                   ("failure-smoke","client.FailureSmokeTest"),
                   ("failure-smoke-packet","network.FailureSmokePacketTest"),
                   ("energy-core-mesh","client.EnergyCoreMeshTest"),
                   ("muzzle-aim","weapon.MuzzleAimRuntimeTest"),
                   ("projectile-mesh","client.ProjectileMeshTest"),
                   ("grenade-explosion-pattern","client.GrenadeExplosionPatternTest"),
                   ("grenade-flight-trail","client.GrenadeFlightTrailTest"),
                   ("aftermath-config","EmergencyAftermathConfigTest"),
                   ("emergency-heat","emergency.EmergencyHeatTest"),
                   ("aftermath-effects","emergency.EffectBundleTest"),
                   ("gun-heat-display","client.GunHeatDisplayTest"),
                   ("fire-outcome","FireOutcomeTest"),
                   ("failure-feedback","server.FailureFeedbackTest"),
                   ("universe-catalog","parallel.UniverseCatalogTest"),
                   ("universe-borders","parallel.UniverseBordersTest"),
                   ("universe-quota","parallel.UniverseQuotaTest"),
                   ("multiverse-storage","parallel.MultiverseStorageTest"),
                   ("addon-errors","AddonErrorLogTest"),
                   ('multiverse-options', 'parallel.MultiverseOptionsTest'),
                   ('multiverse-traits', 'parallel.UniverseTraitsTest'),
                   ('universe-environment', 'parallel.UniverseEnvironmentRulesTest'),
                   ('universe-gravity', 'parallel.UniverseGravityTest'),
                   ('universe-portals', 'parallel.UniversePortalPolicyTest'),
                   ('portal-diagnostic-gate', 'parallel.PortalPreparationTraceTest'),
                   ('universe-respawns', 'parallel.UniverseRespawnsTest'),
                   ('universe-presentation', 'client.UniversePresentationTest'),
                   ('universe-visuals', 'client.UniverseVisualMathTest'),
                   ('universe-packets', 'network.UniversePacketsTest'),
                   ('universe-selection', 'network.UniverseSelectionTest'),
                   ('nether-loot', 'parallel.NetherRuinLootTest'),
                   ('nether-books', 'parallel.NetherRuinBooksTest'),
                   ('nether-geometry', 'parallel.NetherRuinGeometryTest'),
                   ('end-plan', 'parallel.end.ParallelEndPlanTest'),
                   ('end-city', 'parallel.end.ParallelEndCityTest'),
                   ('macro-planner', 'parallel.terrain.MacroPlannerTest'),
                   ('macro-terrain', 'parallel.terrain.MacroTerrainTest'),
                   ('ocean-density', 'parallel.terrain.OceanDensityTest'),
                   ('parallel-refusal', 'parallel.ParallelChunkFailureTest'),
                   ("disk-reservations","parallel.DiskReservationsTest"),
                   ("universe-notices","parallel.UniverseNoticeQueueTest"),
                   ("universe-references","parallel.UniverseReferencesTest"),
                   ("universe-options","parallel.UniverseOptionsTest"),
                   ("mirror-capture-queue","parallel.MirrorCaptureQueueTest"),
                   ("parallel-loot","parallel.ParallelLootTest"),
                   ("ruin-loot","parallel.ParallelRuinLootTest"),
                   ("parallel-ores","parallel.OrePolicyTest"),
                   ("parallel-chunks","parallel.ParallelChunkRulesTest"),
                   ("parallel-themes","parallel.ParallelThemeTerrainTest"),
                   ("parallel-derelict","parallel.ParallelDerelictTerrainTest"),
                   ("expedition-inventory","parallel.ExpeditionInventoryTest"),
                   ("expedition-record","parallel.ExpeditionRecordTest"),
                   ("native-return","parallel.NativeReturnPointsTest"),
                   ("natural-container-loot","parallel.NaturalContainerLootTest"),
                   ("container-provenance","parallel.ContainerProvenanceTest"),
                   ("portable-inventory","parallel.PortableInventoryTest"),
                   ("mirror-manifest","parallel.MirrorManifestTest"),
                   ("mirror-inventory-safety","parallel.MirrorInventorySafetyTest")]
    def run_features(prefix, classpath):
        def run_one(test):
            label, entry = test
            log = java(prefix + label, ["-ea", "-XX:ActiveProcessorCount=3", "-cp", classpath, TEST_PACKAGE + "." + entry])
            if not pass_lines(log):
                raise SystemExit("Feature test did not reach PASS checkpoint: " + label)
            return log
        with concurrent.futures.ThreadPoolExecutor(max_workers=args.test_workers) as pool:
            return list(pool.map(run_one, feature_tests))
    ping_results.extend(run_features("test-", feature_cp))
    geometry_result=work / "test-ping-placement.result.txt"
    geometry_result.unlink(missing_ok=True)
    java("test-ping-placement",["-ea","-cp",os.pathsep.join(map(str,[test_classes,classes,test_assets,*named_test_libraries])),TEST_PACKAGE+".portal.PingPlacementTest"])
    if not geometry_result.exists() or not geometry_result.read_text().startswith("PASS ping placement:"):
        raise SystemExit("Ping geometry test did not complete")
    ping_results.append(geometry_result)
    fall_result=work / "test-emergency-fall.result.txt"
    fall_result.unlink(missing_ok=True)
    java("test-emergency-fall",["-ea","-cp",os.pathsep.join(map(str,[test_classes,classes,test_assets,*named_test_libraries])),TEST_PACKAGE+".portal.EmergencyFallTest"])
    if not fall_result.exists():
        raise SystemExit("Emergency fall geometry test did not complete")
    ping_results.append(fall_result)
    gun_result=work / "test-ping-gun.result.txt"
    gun_result.unlink(missing_ok=True)
    java("test-ping-gun",["-ea","-cp",os.pathsep.join(map(str,[test_classes,classes,test_assets,*named_test_libraries])),TEST_PACKAGE+".server.PingGunPresenceTest"])
    if not gun_result.exists() or not gun_result.read_text().startswith("PASS ping gun gate:"):
        raise SystemExit("Ping gun presence test did not complete")
    ping_results.append(gun_result)
    upgrade_result=work / "test-upgrades.result.txt"
    upgrade_result.unlink(missing_ok=True)
    enchantment_result=work / "test-overload-enchantment.result.txt"
    enchantment_result.unlink(missing_ok=True)
    java("test-upgrades",["-ea","-cp",os.pathsep.join(map(str,[test_classes,classes,test_assets,*named_test_libraries])),TEST_PACKAGE+".upgrade.UpgradeMechanicsTest"])
    if not upgrade_result.exists() or not upgrade_result.read_text().startswith("PASS upgrade mechanics:"):
        raise SystemExit("Upgrade mechanics test did not complete")
    ping_results.append(upgrade_result)
    refill_result=work / "test-refill-schedule.result.txt"
    refill_result.unlink(missing_ok=True)
    java("test-refill-schedule",["-ea","-cp",os.pathsep.join(map(str,[test_classes,classes,test_assets,*named_test_libraries])),TEST_PACKAGE+".upgrade.RefillScheduleTest"])
    if not refill_result.exists() or not refill_result.read_text().startswith("PASS refill schedule:"):
        raise SystemExit("Dynamic refill schedule test did not complete")
    ping_results.append(refill_result)
    if not enchantment_result.exists():raise SystemExit("Overload enchantment/anvil checks did not complete")
    ping_results.append(enchantment_result)
    lifecycle_result=work / "test-ping-lifecycle.result.txt"
    lifecycle_result.unlink(missing_ok=True)
    persistence = work / "forge-player-persistence-test.jar"
    java("prepare-player-persistence", ["-cp",str(access_tools)+os.pathsep+dependency_cp,"ForgeCompileAccess",
            mc_named,persistence,args.forge_runtime.resolve()])
    java("test-ping-lifecycle",["-ea","-cp",os.pathsep.join(map(str,[persistence,test_classes,classes,test_assets,*named_test_libraries])),TEST_PACKAGE+".server.PingLifecycleTest"])
    if not lifecycle_result.exists() or not lifecycle_result.read_text().startswith("PASS ping lifecycle:"):
        raise SystemExit("Ping lifecycle test did not complete")
    ping_results.append(lifecycle_result)
    height_result=work / "test-height-column.result.txt"
    height_result.unlink(missing_ok=True)
    height_cp=os.pathsep.join(map(str,[test_classes,classes,test_assets,*named_test_libraries]))
    java("test-height-column",["-ea","-cp",height_cp,TEST_PACKAGE+".portal.HeightColumnTest"])
    if not height_result.exists() or not height_result.read_text().startswith("PASS Y native terrain:"):
        raise SystemExit("Native height terrain test did not complete")
    ping_results.append(height_result)
    if args.benchmark_y:
        benchmark_result=work / "benchmark-height-column.result.txt"
        benchmark_result.unlink(missing_ok=True)
        java("benchmark-height-column",["-ea","-cp",height_cp,TEST_PACKAGE+".portal.HeightColumnBenchmark"])
        if not benchmark_result.exists():raise SystemExit("Height microbenchmark did not complete")
        shutil.copyfile(benchmark_result,dist / "y-benchmark.txt")
    for present in ([False,True] if ping else [False]):
        ping_results.append(java("test-ping-packet"+("-present" if present else "-absent"),
            ["-ea","-Drtaddon.test.ping="+str(present).lower(),"-cp",
             os.pathsep.join(map(str,[test_classes,classes,*named_test_libraries]+([ping_named] if present else []))),TEST_PACKAGE+".PingPacketTest"]))
    ticket_result=work / "test-tickets.result.txt"
    ticket_result.unlink(missing_ok=True)
    java("test-tickets", ["-ea", "-cp", os.pathsep.join(map(str, [test_classes, classes, test_assets,*named_test_libraries])),
         TEST_PACKAGE + ".server.NativeTicketsTest"])
    if not ticket_result.exists() or not ticket_result.read_text().startswith("PASS native tickets:"):
        raise SystemExit("Native ticket test did not complete: "+str(ticket_result))
    binding_result = work / "test-bindings.result.txt"
    binding_result.unlink(missing_ok=True)
    java("test-bindings", ["-ea", "-cp", os.pathsep.join(map(str, [test_classes, classes, *named_test_libraries])),
         TEST_PACKAGE + ".server.BindingPersistenceTest"])
    if not binding_result.exists() or not binding_result.read_text().startswith("PASS bindings:"):
        raise SystemExit("Binding persistence test did not complete: " + str(binding_result))
    ping_results.append(work / "test-void.result.txt")
    ping_results.append(work / "test-void-geometry.result.txt")
    mc_srg = work / "minecraft-srg.jar"
    remap(mc_named, mc_srg, mapping, dependencies, reverse=True)
    forge_runtime=args.forge_runtime.resolve()
    if not forge_runtime.is_file():raise SystemExit("Actual Forge runtime required for multiverse Mixin verification: "+str(forge_runtime))
    runtime_cp = os.pathsep.join(map(str, [test_classes, production, test_assets,mc_srg, artifacts["forge"], base,
                                           mixinextras_common, *dependencies]))
    # Keep executable legacy fixtures on their intentionally vanilla-derived inputs. New
    # Forge-only hooks use real patched bytes below without bootstrapping untransformed Forge.
    config=json.loads((ROOT / "src/main/resources/rick_technology_addon.mixins.json").read_text(encoding="utf-8"))
    multiverse_mixins=set("""ParallelDayTimeMixin ParallelEnvironmentMixin ParallelSleepMixin ParallelTimeAccessMixin
        ParallelNetherPortalMixin ParallelPortalIgnitionMixin ParallelPortalEntityAccess ParallelRespawnAccess ParallelRespawnListMixin
        ParallelRespawnPacketMixin ParallelRespawnPlayerMixin ParallelEndEntityManagerMixin ParallelEndEntityStorageMixin
        ParallelEndFightMixin ParallelEndArenaReadMixin ParallelEndLevelMixin ParallelEndShulkerMixin ParallelClientTimeMixin
        UniverseSkyMixin BtcUniverseBoundaryMixin ParallelMacroChunkMixin ParallelMacroLightMixin
        ParallelOceanPlacementMixin ServerErrorLogMixin""".split())
    for group in ("mixins","client"):config[group]=[name for name in config[group] if name not in multiverse_mixins]
    (test_classes / "rtaddon.test.baseline.mixins.json").write_text(json.dumps(config),encoding="utf-8")
    results = []
    for forge_inventory in (False,True):
        for with_btc in ([False,True] if btc else [False]):
            suffix=("-btc" if with_btc else "")+("-forge-inventory" if forge_inventory else "")
            for side in ("SERVER", "CLIENT"):
                label="test-mixin-"+side.lower()+suffix
                completion = work / (label + ".result.txt")
                completion.unlink(missing_ok=True)
                java(label, ["-ea","-Drtaddon.test.side=" + side,"-Drtaddon.test.btc="+str(with_btc).lower(),
                     "-Drtaddon.test.mixinConfig=rtaddon.test.baseline.mixins.json",
                     "-Drtaddon.test.forgeInventory="+str(forge_inventory).lower(),
                     "-cp",runtime_cp+(os.pathsep+str(btc) if with_btc else ""), TEST_PACKAGE + ".testing.MixinTransformTest"])
                if not completion.exists() or "on " + side not in completion.read_text():
                    raise SystemExit("Mixin test did not reach its completion checkpoint: " + label)
                results.append(completion)
    actual_cp=os.pathsep.join(map(str,[test_classes,production,test_assets,forge_runtime,mc_srg,artifacts["forge"],base,
                                        mixinextras_common,*dependencies]))
    for with_btc in ([False,True] if btc else [False]):
        for side in ("SERVER","CLIENT"):
            results.append(java("test-multiverse-mixin-"+side.lower()+("-btc" if with_btc else ""),
                ["-ea","-Drtaddon.test.side="+side,"-Drtaddon.test.btc="+str(with_btc).lower(),
                 "-cp",actual_cp+(os.pathsep+str(btc) if with_btc else ""),
                 TEST_PACKAGE+".testing.MultiverseMixinTransformTest"]))
    legacy_result=work / "test-legacy-inventory.result.txt"
    legacy_result.unlink(missing_ok=True)
    java("test-legacy-inventory",["-ea","-Drtaddon.test.side=SERVER","-Drtaddon.test.forgeInventory=true",
        "-Drtaddon.test.legacyInventory=true","-cp",runtime_cp,TEST_PACKAGE+".testing.MixinTransformTest"])
    if not legacy_result.exists():raise SystemExit("Legacy Forge inventory failure was not reproduced")
    results.append(legacy_result)
    # Execute the actual transformed stack/transfer hooks through Forge's real default methods.
    # Overlay is a TEST FIXTURE ONLY, not a complete Forge-patched Minecraft binary or a deliverable.
    inventory_overlay=work / "test-forge-inventory-srg.jar"
    with zipfile.ZipFile(inventory_overlay,"w") as archive:
        for name in ("net/minecraft/world/entity/player/Inventory","net/minecraft/world/item/ItemStack","net/minecraft/world/item/Item"):
            zip_entry(archive,name+".class",(work / "transformed-forge" / (name+".class")).read_bytes())
    inventory_named=work / "test-forge-inventory-named.jar"
    remap(inventory_overlay,inventory_named,mapping,[mc_srg,artifacts["forge"],base,production,*dependencies])
    inventory_result=work / "test-module-inventory.result.txt"
    inventory_result.unlink(missing_ok=True)
    dynamic_result=work / "test-dynamic-module.result.txt"
    dynamic_result.unlink(missing_ok=True)
    java("test-module-inventory",["-ea","-cp",os.pathsep.join(map(str,[test_classes,classes,test_assets,inventory_named,*named_test_libraries])),
        TEST_PACKAGE+".upgrade.ModuleInventoryRuntimeTest"])
    if not inventory_result.exists():raise SystemExit("Transformed Forge inventory callback test did not complete")
    results.append(inventory_result)
    if not dynamic_result.exists():raise SystemExit("Dynamic native module integration did not complete")
    results.append(dynamic_result)
    carried_result=work / "test-carried-containers.result.txt"
    if not carried_result.exists():raise SystemExit("Carried-container module integration did not complete")
    results.append(carried_result)
    # Test the real transformed damage methods separately, keeping the established inventory fixture isolated.
    damage_overlay=work / "test-weapon-damage-srg.jar"
    with zipfile.ZipFile(damage_overlay,"w") as archive:
        for name in ("net/minecraft/world/entity/LivingEntity","net/minecraft/world/entity/player/Player"):
            zip_entry(archive,name+".class",(work / "transformed-forge" / (name+".class")).read_bytes())
    damage_named=work / "test-weapon-damage-named.jar"
    remap(damage_overlay,damage_named,mapping,[mc_srg,artifacts["forge"],base,production,*dependencies])
    results.append(java("test-weapon-damage",["-ea","-cp",os.pathsep.join(map(str,[test_classes,classes,test_assets,damage_named,*named_test_libraries])),
        TEST_PACKAGE+".weapon.WeaponDamageRuntimeTest"]))
    results.append(java("test-runtime-abi", ["-cp", actual_cp, TEST_PACKAGE + ".testing.LinkageCheck", production]))
    # Independently load the final SRG release after an inverse name remap, never build/classes.
    packaged_named=work / "packaged-verify.jar"
    remap(production,packaged_named,mapping,[mc_srg,artifacts["forge"],base,*dependencies])
    packaged_cp=os.pathsep.join(map(str,[test_classes,packaged_named,test_assets,*named_test_libraries]))
    results.append(java("test-packaged-origin",["-ea","-cp",packaged_cp,TEST_PACKAGE+".testing.PackagedOriginTest"]))
    results.append(java("test-packaged-module-inventory",["-ea","-cp",os.pathsep.join(map(str,[test_classes,packaged_named,test_assets,inventory_named,*named_test_libraries])),
        TEST_PACKAGE+".upgrade.ModuleInventoryRuntimeTest"]))
    results.append(java("test-packaged-upgrades",["-ea","-cp",packaged_cp,TEST_PACKAGE+".upgrade.UpgradeMechanicsTest"]))
    results.append(java("test-packaged-weapon-damage",["-ea","-cp",os.pathsep.join(map(str,[test_classes,packaged_named,test_assets,damage_named,*named_test_libraries])),
        TEST_PACKAGE+".weapon.WeaponDamageRuntimeTest"]))
    results.extend(run_features("test-packaged-", packaged_cp))
    if not args.prepared:
        if ping:assert sha256(ping)==ping_hash,"Ping-Wheel JAR was unexpectedly modified"
    java("export-default-config",["-cp",feature_cp,TEST_PACKAGE+".ConfigDefaultsExport",dist / "common.toml"])
    report = dist / "verification.txt"
    report.write_text(f"Java 17 build of Rick Technology Addon {VERSION} against Rick Technology {base_version}. The mapped API is regenerated for each build.\n"
        "Standalone transformation/ABI checks, not a Minecraft gameplay/modpack test.\n"
        + resource_result + "\n"
        + "\n".join(line for log in [work / "test-selections.log", work / "test-portal-mechanics.log", log_result,
                                     work / "test-config.log", work / "test-performance.log",*ping_results,ticket_result,binding_result, *results]
                    for line in pass_lines(log))
        + ("\nNo hashes executed (prepared workspace mode).\n" if args.prepared else f"\nSHA256 {production.name}: {sha256(production)}\n"), encoding="utf-8")
    print(report.read_text(), flush=True)
    print("Built:", production)


if __name__ == "__main__":
    main()

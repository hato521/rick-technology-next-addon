"""Validate shipped upgrade data against the supplied base resources, using only stdlib."""
import json
import re
import struct
import zipfile


def verify(root, base):
    resources = root / "src/main/resources"
    namespace = "rick_technology_addon"
    metadata = (resources / "META-INF/mods.toml").read_text()
    logo_path = re.search(r'^logoFile="([^"]+)"$', metadata, re.MULTILINE)
    assert logo_path, "Forge mod-list logo metadata is missing"
    logo = (resources / logo_path.group(1)).read_bytes()
    assert logo[:8] == b"\x89PNG\r\n\x1a\n"
    width, height = struct.unpack(">II", logo[16:24])
    assert width == height and 64 <= width <= 2048
    assert 'logoBlur=false' in metadata
    items = ("infinite_green_reagent_module", "infinite_yellow_reagent_module", "anti_crush_module", "into_the_void_upgrade", "interdimensional_anchor_upgrade")
    with zipfile.ZipFile(base) as archive:
        anchor=json.loads((resources/f"data/{namespace}/recipes/interdimensional_anchor_upgrade.json").read_text())
        assert anchor["type"]=="minecraft:crafting_shaped" and anchor["pattern"]==["QSQ","UPU","ENE"]
        assert anchor["key"]=={letter:{"item":item} for letter,item in {
            "Q":"rick_technology:quantum_locator_chip","S":"rick_technology:space_stabilizer",
            "U":"rick_technology:super_aether","P":"rick_technology:portal_core",
            "E":"minecraft:echo_shard","N":"minecraft:nether_star"}.items()}
        assert anchor["result"]=={"item":f"{namespace}:interdimensional_anchor_upgrade","count":1}
        for item in ("quantum_locator_chip","space_stabilizer","super_aether","portal_core"):
            assert f"assets/rick_technology/models/item/{item}.json" in archive.namelist()
        for color in ("green", "yellow"):
            recipe = json.loads((resources / f"data/{namespace}/recipes/infinite_{color}_reagent_module.json").read_text())
            assert recipe["pattern"] == ["RRR", "RRR", "RRR"]
            assert recipe["key"]["R"]["item"] == f"rick_technology:{color}_portal_reagent"
            assert recipe["result"] == {"item": f"{namespace}:infinite_{color}_reagent_module", "count": 1}
            assert f"assets/rick_technology/models/item/{color}_portal_reagent.json" in archive.namelist()
    lethal = json.loads((resources/f"data/{namespace}/recipes/lethal_reagent_module.json").read_text())
    assert lethal["pattern"] == ["ECE","ANV","OIO"]
    assert lethal["key"] == {letter:{"item":item} for letter,item in {
        "E":"minecraft:echo_shard","C":"minecraft:end_crystal","A":"rick_technology:aether_crystal",
        "N":"minecraft:nether_star","V":"rick_technology:energy_converter","O":"minecraft:crying_obsidian",
        "I":"minecraft:netherite_ingot"}.items()}
    assert lethal["result"] == {"item":f"{namespace}:lethal_reagent_module","count":1}
    for lang in ("zh_cn","en_us"):
        labels=json.loads((resources/f"assets/{namespace}/lang/{lang}.json").read_text())
        assert labels[f"item.{namespace}.lethal_reagent_module"] and labels[f"tooltip.{namespace}.module_lethal"]
        for mode in ("single","laser","blast","portal"):
            assert labels[f"gui.{namespace}.weapon_{mode}"]
    void=json.loads((resources/f"data/{namespace}/recipes/into_the_void_upgrade.json").read_text())
    assert void["pattern"]==["NSN","ATA","PEG"]
    assert void["key"]["P"]==[{"type":"forge:partial_nbt","item":"minecraft:potion","nbt":{"Potion":"minecraft:"+p}} for p in ("invisibility","long_invisibility")]
    assert void["key"]["A"]["item"]=="rick_technology:aether"
    assert void["key"]["G"]["item"]=="minecraft:recovery_compass"
    assert void["result"]=={"item":f"{namespace}:into_the_void_upgrade","count":1}
    assert not (resources / f"data/{namespace}/recipes/anti_crush_module.json").exists()
    for item in items:
        model = json.loads((resources / f"assets/{namespace}/models/item/{item}.json").read_text())
        texture=item
        assert model["parent"] == "minecraft:item/generated" and model["textures"]["layer0"] == f"{namespace}:item/{texture}"
        png = (resources / f"assets/{namespace}/textures/item/{texture}.png").read_bytes()
        assert png[:8] == b"\x89PNG\r\n\x1a\n"
        width, height = struct.unpack(">II", png[16:24])
        assert width == height and width in (32, 64)
        assert png[25] in (4, 6) or b"tRNS" in png
        for lang in ("zh_cn", "en_us"):
            labels = json.loads((resources / f"assets/{namespace}/lang/{lang}.json").read_text())
            assert labels[f"item.{namespace}.{item}"] and labels[f"message.{namespace}.module_refilled"]
    global_loot = json.loads((resources / "data/forge/loot_modifiers/global_loot_modifiers.json").read_text())
    book_tables={"buried_treasure":.2,"stronghold_library":.3,"end_city_treasure":.1,"ancient_city":.02}
    assert global_loot == {"replace": False, "entries": [f"{namespace}:ancient_city_module"]+
        [f"{namespace}:overload_book_{table}" for table in book_tables]}
    for table,chance in book_tables.items():
        book=json.loads((resources/f"data/{namespace}/loot_modifiers/overload_book_{table}.json").read_text())
        assert book=={"type":f"{namespace}:overload_book","conditions":[
            {"condition":"forge:loot_table_id","loot_table_id":"minecraft:chests/"+table}],"chance":chance}
    for lang in ("zh_cn","en_us"):
        labels=json.loads((resources/f"assets/{namespace}/lang/{lang}.json").read_text())
        assert labels[f"enchantment.{namespace}.reagent_overload"]
        assert labels[f"item.{namespace}.interdimensional_anchor_upgrade"]==("跨维锚定模块" if lang=="zh_cn" else "Interdimensional Anchor Upgrade")
        assert labels[f"tooltip.{namespace}.module_anchor"] and labels[f"message.{namespace}.universe.module_required"]
        if lang=="zh_cn":
            assert labels[f"tooltip.{namespace}.module_anchor"]=="将传送枪的目标锁定到其他平行现实。允许发现、定位与再次访问平行宇宙。"
    modifier = json.loads((resources / f"data/{namespace}/loot_modifiers/ancient_city_module.json").read_text())
    assert modifier == {"type": f"{namespace}:ancient_city_module", "conditions": [
        {"condition": "forge:loot_table_id", "loot_table_id": "minecraft:chests/ancient_city"}]}
    return "PASS upgrade resources: logo/recipes/transparent textures/bilingual labels; exact interdimensional anchor recipe, private-core ingredient resources and official bilingual names/Chinese description; universal lethal and phase recipes; additive ancient-city module; four exact overload book chest tables at 20/30/10/2 percent, buried treasure distinct from shipwreck map chest, no fishing loot modifier"

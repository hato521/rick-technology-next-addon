"""Compose official names with MCP member IDs. No mappings are redistributed."""
import re
from pathlib import Path


def compose(official: Path, mcp_text: str, output: Path) -> None:
    lines = official.read_text(encoding="utf-8").splitlines()
    named_to_obf = {}
    for line in lines:
        if line and not line[0].isspace() and " -> " in line and line.endswith(":"):
            named, obf = line[:-1].split(" -> ")
            named_to_obf[named.replace(".", "/")] = obf.replace(".", "/")
    obf_to_named = {value: key for key, value in named_to_obf.items()}
    primitive = dict(zip(["void", "boolean", "byte", "char", "short", "int", "long", "float", "double"], "VZBCSIJFD"))

    def descriptor(type_name):
        dimensions = 0
        while type_name.endswith("[]"):
            dimensions += 1
            type_name = type_name[:-2]
        internal = type_name.replace(".", "/")
        base = primitive.get(type_name) or "L" + named_to_obf.get(internal, internal) + ";"
        return "[" * dimensions + base

    fields, methods = {}, {}
    owner = None
    for line in lines:
        if not line or line.startswith("#"):
            continue
        if not line[0].isspace():
            owner = line[:-1].split(" -> ")[1].replace(".", "/")
            continue
        if " -> " not in line:
            continue
        source, obf_name = line.strip().split(" -> ")
        source = re.sub(r"^\d+:\d+:", "", source)
        match = re.fullmatch(r"(\S+) (\S+)\(([^)]*)\)(?::\d+(?::\d+)?)?", source)
        if match:
            result_type, name, arguments = match.groups()
            desc = "(" + "".join(descriptor(arg) for arg in arguments.split(",") if arg) + ")" + descriptor(result_type)
            methods[owner, obf_name, desc] = name
        elif "(" not in source:
            _, name = source.split(" ", 1)
            fields[owner, obf_name] = name

    result = []
    owner = None
    for line in mcp_text.splitlines():
        if not line or line.startswith("tsrg2") or line.startswith("\t\t"):
            continue
        parts = line.split()
        if not line.startswith("\t"):
            owner = parts[0]
            named = obf_to_named.get(owner)
            if named:
                result.append(f"{named} {named}")
            else:
                owner = None
        elif owner and len(parts) >= 3:
            if parts[1].startswith("("):
                name = methods.get((owner, parts[0], parts[1]))
                if name:
                    desc = re.sub(r"L([^;]+);", lambda m: "L" + obf_to_named.get(m[1], m[1]) + ";", parts[1])
                    result.append(f"\t{parts[2]} {desc} {name}")
            else:
                name = fields.get((owner, parts[0]))
                if name:
                    result.append(f"\t{parts[1]} {name}")
    content = "\n".join(result) + "\n"
    # Some classes retain their package in the obfuscated JAR. Never drop those.
    assert "net/minecraft/server/MinecraftServer net/minecraft/server/MinecraftServer\n" in content
    assert "\tm_6846_ ()Lnet/minecraft/server/players/PlayerList; getPlayerList\n" in content
    output.write_text(content, encoding="utf-8")

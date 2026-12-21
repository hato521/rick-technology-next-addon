# Rick Technology Next Addon

[简体中文](README.zh-CN.md) · [Downloads](../../releases) · [Required base mod](https://github.com/hato521/rick-technology-next)

## 1.5.4beta15 · What’s new

Requires [Next 1.0.4beta11](https://github.com/hato521/rick-technology-next/releases/tag/v1.0.4beta11). Match client and server versions. BTC 0.0.2beta8 is optional. No Citadel resident or Rick Prime recordings. The heat alarm is synthesized.

- **Protect a sample on the way home.** Buy a Customs Sample Seal in the Citadel. Hold a newly collected stackable sample in your main hand and the seal in your offhand. Sneak and right-click the air to open the Manifest. Choose Declare sample, then pack both items once confirmed. A seal is spent only when it saves one extra item from decay, once per expedition.
- **Preview the cost of a new universe.** The first portal costs the equivalent of 8 openings for a matching seed or 16 for a different seed, including a nonrefundable exploration fee. Once the portal opens, share the universe. All later visitors pay the normal fare.
- **Set a course home.** Choose Return on the control panel to target your departure point. Visit the Overworld, Nether and End of one universe on a single expedition and return for a research point.
- **Burst into Void Phase.** Start up to 20% faster in open space at low load. The boost fades with use. Server owners can set slowdown and wall resistance to zero to keep just the boost.
- **Listen for cooldowns and heat.** Distinct cues mark phase readiness and Reflex Phase activation. Three beeps warn you when crossing your emergency portal brings heat to the limit.
- **Inspect a different model.** Green guns now use model-specific grips and animations. Try the two-handed inspection and spin with the early prototype.

**Open a portal to a friend, escape in free fall, or take your upgraded Portal Gun to the Citadel of Ricks.**

This is the companion add-on maintained for [Rick Technology Next](https://github.com/hato521/rick-technology-next), an independent fork of [Rick Technology by zzydd](https://github.com/zzydd/Rick-Technology-Mod). It requires the Next base build.

## Features

- **Portal to bound mobs and players.** Sneak-right-click to bind a target. Select it in Portal Gun Control so your next shot uses its current location.
- **Recover the cost of unused portals.** Eligible energy or Portal Fluid charges are refunded when a charged portal closes without anything passing through.
- **Adjust exits obstructed by terrain.** Coordinate-based shots can check higher positions to reduce exits opening in solid terrain.
- **Keep an emergency escape ready.** Pin a waypoint and open a portal with a hotkey. In a qualifying free fall, aim straight down to place the entrance in your path.
- **Use a ping as a portal destination.** With [Ping Wheel 1.12.1 for Forge 1.20.1](https://modrinth.com/mod/ping-wheel/version/OIvI752z) installed, ping a block or entity and fire a normal portal within the configured time. The default is three seconds.
- **Customize your Portal Gun.** Equip modules for automatic refills, Void Phase, parallel-universe travel and dice-based Portal Fluid refunds and bonuses.
- **Visit the Citadel of Ricks.** Use Rick's green gun or Evil Morty's yellow gun to visit its dedicated dimension and trade with resident Ricks.

## Installation

Minecraft Java 1.20.1, Forge 47.4.x and Java 17. Install [Rick Technology Next 1.0.4beta11](https://github.com/hato521/rick-technology-next/releases) and add-on 1.5.4beta15 on both the client and any dedicated server. For optional ping targeting, install **Ping-Wheel-1.12.1-forge-1.20.1.jar** on both sides.

The GitHub build omits Citadel resident and Rick Prime voice recordings. Dialogue timing is preserved. The heat alarm uses a new synthesized tone.

[License 1.1](LICENSE) · [Third-party credits](THIRD_PARTY_NOTICES.txt)

## Building from source

This [source tree](src/main) targets the public no-voice 1.5.4beta15 build. It requires [Rick Technology Next 1.0.4beta11](https://github.com/hato521/rick-technology-next/releases/tag/v1.0.4beta11). The 86 resident events and 11 Rick Prime events keep their timing with a silent clip.

Use JDK 17, Python 3.10 or later, the matching base JAR and an installed Forge 47.4.27 server. From this repository, run the following command with the actual paths to the two JARs.

```sh
python -X utf8 build.py --base /path/to/next-1.0.4beta11.jar --forge-runtime /path/to/forge-1.20.1-47.4.27-server.jar
```

The script prepares dependencies from `dependencies.lock.json` and writes the output to `dist/`. Use the patched Forge server JAR under the server's `libraries/net/minecraftforge/forge/` directory. BTC and Ping Wheel are optional.

## Bug reports

Report bugs by [email at yufeif765@gmail.com](mailto:yufeif765@gmail.com) or by [direct message on Bilibili (mainland China)](https://bili2233.cn/B6XkjNz).

Please include either of the following:

1. **A reproduction video, a detailed written description, and your mod list with versions.** If you use a modpack, include its name and version if available.
2. **A complete startup log and a written description.** Attach the full log from the same run (usually `logs/latest.log`), from startup through the issue. Include the crash report if one was generated. For multiplayer issues, client and server logs can both help.

Describe the steps, the expected and actual results, and how often it happens. Include the Minecraft, Forge or NeoForge, base mod, and add-on versions. Say whether you were in single-player, on a LAN world, or on a dedicated server. You can redact tokens and private server addresses while keeping error messages and stack traces intact.

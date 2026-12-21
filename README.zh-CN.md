# Rick Technology Next 主附属

[English](README.md) · [下载](../../releases) · [所需本体](https://github.com/hato521/rick-technology-next)

## 1.5.4beta15 · 玩家更新

需要[本体 1.0.4beta11](https://github.com/hato521/rick-technology-next/releases/tag/v1.0.4beta11)。客户端与服务端请同步更新，BTC 0.0.2beta8 可选。 公开版不含瑞城居民和 Rick Prime 录音，满热警报使用合成音。

- **把最想带回家的样本封好。** 向瑞城居民购买海关封签。远征时主手拿本次新获得的可堆叠样本，副手拿封签，潜行右击空气打开远征清单，点「申报主手样本」。看到「已申报」就能把两件东西都收进背包。每次远征最多额外保住一个样本，真正保住时才消耗一张封签。
- **出发前看清开拓费。** 平行宇宙目录会预估首门费用。首次开拓同源宇宙共按 8 次普通开门计，异源共按 16 次计，开拓费不退。建门成功后即可分享，以后谁来都只付普通门票。
- **一键填回出发点。** 打开主控面板，点「返程」选中远征出发地。一次远征走遍同一宇宙的主世界、下界和末地，成功返程还能获得研究点。
- **虚空相位起步更快。** 低负荷入相时，空地起步最高提速 20%，适合短距离突进。加速随负荷衰减。服主把后段减速和墙阻都设为零，就能只保留加速效果。
- **听声音判断时机。** 相位冷却结束和反射相位触发各有提示音。穿过自己的紧急门后，如果热量刚好达到上限，会听到三声警报。
- **换壳后再检视。** 绿枪会按当前型号展示握姿和动作，试试初代拼装款的双手检视和转枪。

[历次更新](瑞克科技附属—更新日志.txt)

这是为 [Rick Technology Next](https://github.com/hato521/rick-technology-next) 维护的主附属。Next 是 zzydd 原作 Rick Technology 的非官方分叉。

- 绑定生物或玩家，选中后用下一次开门前往其当前位置。
- 已实际收费的传送门在两端均未发生穿越时关闭，可退回符合条件的电量或传送液。
- 普通坐标开门时，出口遇到地形可尝试更高位置，减少卡墙。
- 置顶路径点，按快捷键打开紧急门。满足条件的自由落体中可朝正下方开门自救。
- 安装 [Ping Wheel 1.12.1 Forge 1.20.1](https://modrinth.com/mod/ping-wheel/version/OIvI752z) 后，标点能用作下一次正常开门的目的地，默认有效 3 秒。
- 用补液、虚空相位、跨维锚定、骰子等升级模块拓展玩法。
- 用绿枪或黄枪访问维度瑞城，探索穹顶并和居民交易。

Minecraft Java 1.20.1、Forge 47.4.x、Java 17。客户端与专用服均安装本体 Next 1.0.4beta11 和主附属 1.5.4beta15。标点联动可选，联机双方使用 **Ping-Wheel-1.12.1-forge-1.20.1.jar**。

GitHub 版移除瑞城居民与 Rick Prime 的录音，保留对话时序，满热警报采用新合成音。

[许可证 1.1](LICENSE) · [第三方署名](THIRD_PARTY_NOTICES.txt)

## 从源码构建

[源码目录](src/main) 对应公开无语音版 1.5.4beta15，依赖[分叉本体 1.0.4beta11](https://github.com/hato521/rick-technology-next/releases/tag/v1.0.4beta11)。86 个瑞城居民语音事件和 11 个 Rick Prime 语音事件保留原有时序，共用静音音轨。

准备 JDK 17、Python 3.10 以上版本、配套本体 JAR 及 Forge 47.4.27 专服。在本仓库运行以下命令，将两个 JAR 路径换成实际路径。

```sh
python -X utf8 build.py --base /path/to/next-1.0.4beta11.jar --forge-runtime /path/to/forge-1.20.1-47.4.27-server.jar
```

脚本按 `dependencies.lock.json` 准备依赖，输出到 `dist/`。专服 JAR 请选用安装目录 `libraries/net/minecraftforge/forge/` 下的 Forge 补丁版本。BTC 和 Ping Wheel 为可选联动。

## Bug 反馈

请通过[邮件联系 yufeif765@gmail.com](mailto:yufeif765@gmail.com)，或在国内版[哔哩哔哩发送私信](https://bili2233.cn/B6XkjNz)。

请附以下任一组材料：

1. **复现视频、详细文字说明和模组列表**。模组列表请带上版本，整合包也可附名称和版本。
2. **完整启动日志和文字说明**。请附同一次运行的完整日志（通常是 `logs/latest.log`），覆盖启动到问题发生。若生成了崩溃报告，也请一并附上。联机问题可同时附客户端和服务端日志。

文字说明请写上复现步骤、预期与实际结果、出现频率，以及 Minecraft、Forge 或 NeoForge、本体和附属的版本。请注明问题发生在单人、局域网联机还是独立专服。发送前可遮盖日志中的令牌和私人服务器地址，并保留报错与堆栈。

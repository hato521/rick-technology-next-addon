# Rick Technology Next 主附属

[查看主附属更新日志（原文）](瑞克科技附属—更新日志.txt)

**2026 年 12 月 14 日 · 1.5.3 同版更新**　新增跨维研究和快捷选址轮盘，修复穿戴旅行者背包或携带大堆叠物品时的返程衰变问题。

安装时请以当前版本为准。日志开头的 1.0.2 是旧版要求，本版必须搭配 12 月 14 日更新的 Next 本体 1.0.3。客户端和服务端请同步更新，BTC 0.0.2beta7 为可选联动。

[English](README.md) · [下载](../../releases) · [所需本体](https://github.com/hato521/rick-technology-next)

这是为 [Rick Technology Next](https://github.com/hato521/rick-technology-next) 维护的主附属。Next 是 zzydd 原作 Rick Technology 的非官方分叉。

- 绑定生物或玩家，选中后用下一次开门前往其当前位置。
- 已实际收费的传送门在两端均未发生穿越时关闭，可退回符合条件的电量或传送液。
- 普通坐标开门时，出口遇到地形可尝试更高位置，减少卡墙。
- 置顶路径点，按快捷键打开紧急门。满足条件的自由落体中可朝正下方开门自救。
- 安装 [Ping Wheel 1.12.1 Forge 1.20.1](https://modrinth.com/mod/ping-wheel/version/OIvI752z) 后，标点能用作下一次正常开门的目的地，默认有效 3 秒。
- 用补液、虚空相位、跨维锚定、骰子等升级模块拓展玩法。
- 用绿枪或黄枪访问维度瑞城，探索穹顶并和居民交易。

Minecraft Java 1.20.1、Forge 47.4.x、Java 17。客户端与专用服均安装本体 Next 1.0.3 和主附属 1.5.3。标点联动可选，联机双方使用 **Ping-Wheel-1.12.1-forge-1.20.1.jar**。

GitHub 版移除瑞城居民与 Rick Prime 的录音，保留其他游戏音效和对话时序。

[许可证](LICENSE) · [第三方署名](THIRD_PARTY_NOTICES.txt)

## 从源码构建

[源码目录](src/main) 对应公开无语音版 1.5.3，依赖[分叉本体 1.0.3](https://github.com/hato521/rick-technology-next/releases/tag/v1.0.3)。86 个瑞城居民语音事件和 11 个 Rick Prime 语音事件保留原有时序，共用静音音轨。

准备 JDK 17、Python 3.10 以上版本、配套本体 JAR 及 Forge 47.4.27 专服。在本仓库运行以下命令，将两个 JAR 路径换成实际路径。

```sh
python -X utf8 build.py --base /path/to/next-1.0.3.jar --forge-runtime /path/to/forge-1.20.1-47.4.27-server.jar
```

脚本按 `dependencies.lock.json` 准备依赖，输出到 `dist/`。专服 JAR 请选用安装目录 `libraries/net/minecraftforge/forge/` 下的 Forge 补丁版本。BTC 和 Ping Wheel 为可选联动。

## Bug 反馈

请通过[邮件联系 yufeif765@gmail.com](mailto:yufeif765@gmail.com)，或在国内版[哔哩哔哩发送私信](https://bili2233.cn/B6XkjNz)。

请附以下任一组材料：

1. **复现视频、详细文字说明和模组列表**。模组列表请带上版本，整合包也可附名称和版本。
2. **完整启动日志和文字说明**。请附同一次运行的完整日志（通常是 `logs/latest.log`），覆盖启动到问题发生。若生成了崩溃报告，也请一并附上。联机问题可同时附客户端和服务端日志。

文字说明请写上复现步骤、预期与实际结果、出现频率，以及 Minecraft、Forge 或 NeoForge、本体和附属的版本。请注明问题发生在单人、局域网联机还是独立专服。发送前可遮盖日志中的令牌和私人服务器地址，并保留报错与堆栈。

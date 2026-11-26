# Org Player Controller

适配 Minecraft 1.21.8 的 Fabric 模组，提供图形界面来管理 Carpet Org Addition 的假玩家。

## 功能

- 搜索和筛选已保存或在线的假玩家。
- 查看假玩家资料，编辑注释和分组，管理保存记录。
- 让整个分组上线或下线，设置定时计划，控制在线假玩家的动作。
- 按名称前缀和编号范围批量创建假玩家，或让它们批量丢出随身物品。

## 安装与使用

依赖 Fabric Loader 0.16.14 或更高版本、适配 Minecraft 1.21.8 的 Fabric API、Carpet 和 Carpet Org Addition 1.41.0–1.41.7。开发构建使用 Carpet Org Addition 1.41.6。

联机时，在服务端和需要使用界面的客户端安装 Org Player Controller。单人游戏只需装到本地游戏实例。

按 `P` 打开假玩家列表。准星对准在线假玩家后按 `O`，可直接打开它的资料页。两个快捷键都可以在 Minecraft 的「控制」设置中修改。

联机时，界面操作受服务端的 `/playerManager` 和 `/player` 命令权限限制。周期重登需要服务端开启 `fakePlayerSpawnMemoryLeakFix` 规则。

## 从源码构建

使用 JDK 21。在项目目录下，Windows 运行 `.\gradlew.bat build`，Linux 或 macOS 运行 `./gradlew build`。Gradle 会在构建时下载模组依赖，生成的可安装 JAR 位于 `build/libs`。

## 发布构建

- 每次发布前，在 `gradle.properties` 中递增 `mod_version`。采用 `v<模组版本>+<Minecraft 版本>` 格式，后缀取目标 `minecraft_version`。
- 确认 `build/libs` 中生成了新版安装包，例如 `org-player-controller-v0.2.0+1.21.8.jar`。
- 保留旧版 JAR。如果旧版保存在 `build/libs`，构建时避免执行 `clean`，并在构建后确认旧版文件仍在。

## 许可证

本项目采用 MIT 许可证。详见 [LICENSE](LICENSE)。

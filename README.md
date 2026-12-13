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

## v0.2.1 操作说明

- 客户端和服务端都更新后，名单使用轻量数据，选中玩家的实时信息单独请求。旧版通信通道仍保留。要保护同名真人信息，务必更新服务端。
- 单人定时页只显示该假玩家的计划。Org 的取消命令按玩家生效，点击「取消全部」会取消该玩家的所有计划。
- 整组操作由服务器排队，每个游戏刻最多检查 5 名目标。最后一批提交 100 刻后复核在线状态。「未确认或跳过」包括已变更分组、无法执行以及复核时尚未完成的操作。操作者离线后停止继续派发。
- 批量创建进度按已观察到的在线假玩家计数，包含提交前已在线的同名假玩家。客户端最长等待 1300 刻，超时不会撤回服务器已接收的命令。

## 回归测试

使用 JDK 21 执行 `./gradlew test`，Windows 下使用 `.\gradlew.bat test`。报告位于 `build/reports/tests/test/index.html`。
默认使用 Org Addition 1.41.6。可用 `./gradlew test --rerun-tasks -Porg_version_id=DgmGwDZl` 切换到 1.41.7，1.41.0 的版本 ID 为 `561UW9sY`。

联机或单人集成测试请使用独立测试存档，建议覆盖以下场景。

1. 为 A 和 B 各建一项定时计划，在 B 的资料页执行取消，确认全服列表仍保留 A 的计划。
2. 在测试数据中加入与当前真人同名的记录，确认详情不显示实时坐标、血量和控制项。
3. 主列表精准筛选某组后改名，确认成员与展开状态保留。让假玩家下线，确认动作页自动禁用。
4. 验证整组下线和上线的提交数与复核结果，另用无管理权限的客户端检查禁用提示和服务端拒绝。

## 发布构建

- 每次发布前，在 `gradle.properties` 中递增 `mod_version`。采用 `v<模组版本>+<Minecraft 版本>` 格式，后缀取目标 `minecraft_version`。
- 确认 `build/libs` 中生成了新版安装包，例如 `org-player-controller-v0.2.1+1.21.8.jar`。
- 保留旧版 JAR。如果旧版保存在 `build/libs`，构建时避免执行 `clean`，并在构建后确认旧版文件仍在。

## 许可证

本项目采用 MIT 许可证。详见 [LICENSE](LICENSE)。

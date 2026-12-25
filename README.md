# Org Player Controller · Minecraft 26.x

v0.3.5 使用一份源码构建四个 Fabric 安装包。1.21.8 在独立项目中维护。

| Minecraft | Fabric API 编译版本 | Carpet | Org 最低版本 | Loader 最低版本 |
| --- | --- | --- | --- | --- |
| 26.1.2 | 0.155.3 | 26.1+v260402 | 1.46.0 | 0.18.4 |
| 26.2 | 0.161.0 | 26.2+v260616 | 1.46.0 | 0.19.3 |
| 26.3 | 0.167.0 | 26.3+v260915 | 1.46.0 | 0.19.5 |
| 26.4.1 | 0.169.3 | 26.4.1+v261219 | 1.47.0 | 0.20.1 |

构建时从各目标选用的 Org JAR 读取 fabric.mod.json 的 depends.fabricloader，同时用作默认编译版本和发布包的 Loader 下限。安装时还要满足实际安装的 Fabric API、Carpet 和 Org 的要求。

## v0.3.3

- 控制页的单次操作由服务端核实目标身份，并检查对应的 Carpet 权限。请同步更新客户端和服务端，旧服上缺少安全校验的操作会禁用。
- 返回详情时重新读取目标状态。确认弹窗可以接收名单响应，网络异常和目标不存在分别显示。
- 批量创建按提交批次分别统计，每批最多 256 名，独立等待 1300 刻。进度按观察到的在线假玩家计算，包含原先已在线的同名假玩家。编号和分隔符计入名称长度，未开放局域网的单人世界上限为 40，联机上限为 16。
- 分组任务等待复核时不占用其他分组的派发机会。名单未变化时省略重复数据传输，名单索引和分组统计按需更新。

## 安装

将 build/libs 中对应游戏版本的安装包（例如 org-player-controller-v0.3.5+26.4.1.jar）放入实例的 mods 目录，并安装同一 Minecraft 版本的 Fabric API、Fabric Carpet 和 Carpet Org Addition。每个模组只保留一份。带 sources 的 JAR 用于查阅源码。deps 是开发依赖缓存，里面有多个游戏版本的依赖，不能整体放进 mods。

联机需要客户端和服务端都安装相同版本的本模组。按 P 打开名单，按 O 查看准星指向的假玩家。再次点击高亮的持续动作可单独取消，点击跳跃只执行一次。按钮可用性取决于服务器授予的命令权限。周期重登还要求启用 fakePlayerSpawnMemoryLeakFix。

## 构建

参考 [Seamless Gradient Glass 的 26.x 分支](https://github.com/iXce903/seamless-gradient-glass/tree/26.x)，使用 Stonecutter 管理各版本。构建使用 JDK 25 和项目自带的 Gradle Wrapper。在项目根目录运行以下命令。首次下载或更换依赖后运行 fetch-deps.py，脚本会校验 dependencies.json 中的 SHA-512。

~~~powershell
python fetch-deps.py
.\gradlew.bat build
~~~

build 和 buildAndCollect 都会构建并测试全部目标，安装包和源码包统一放在 build/libs，历史包保留。只构建一个版本可运行以下命令，产物在 versions/26.4.1/build/libs。

~~~powershell
.\gradlew.bat :26.4.1:build
~~~

## 维护

- 共享源码、资源、单元测试在 src。Stonecutter 的默认开发版本为 26.3。用条件注释隔离版本差异，勿直接编辑 versions 下的 build/generated。
- 根 gradle.properties 的 mod_version 统一控制发布版本。游戏后缀自动添加，内部版本号去掉 v 前缀。
- settings.gradle 注册游戏版本。每个 versions/<游戏版本>/gradle.properties 分别指定 Fabric API、Carpet、Org 和 Org 下限。替换 JAR 时也要更新 dependencies.json。无需手填 Loader 下限。
- 可用 -Ploader_version=0.20.1 临时调整编译环境，发布包仍跟随 Org 的 Loader 声明。不要用全局 -Porg_jar 给所有目标套用同一个游戏版本的依赖。

## 复测

[v0.3.5 测试记录](verification/summary-v0.3.5.md) · [v0.3.4 历史测试记录](verification/summary-v0.3.4.md)

verification/Probe.java 是独立测试模组。脚本用发布 JAR 在 build/checks 下新建隔离世界，使用离线测试身份。需要 Windows、JDK 25、本机缓存的游戏依赖和资源。MC_ROOT 指向 .minecraft 目录，MC_API_DIR 可指定额外的 Fabric API 缓存。资源索引缺失时脚本会尝试 build/assets。

~~~powershell
python verification/run.py --all
~~~

单独测试可设置 OPC_GAME 为一个目标版本，再运行 python verification/run.py。默认选择 26.3。原 26.3 的六组合检查使用 python verification/matrix.py --resume，需另备对应版本的 Fabric API。[v0.3.3 历史测试记录](verification/summary-v0.3.3.md)

## 许可证

本项目采用 MIT 许可证。第三方依赖遵循各自的许可。

# Org Player Controller v0.3.5 测试记录

使用 JDK 25 和 Gradle Wrapper 构建 26.1.2、26.2、26.3 和 26.4.1。各版本通过 19 项单元测试，合计 76 项。前三个版本的 class 文件与 v0.3.4 逐字节一致，本次仅对 26.4.1 启动客户端复测。

## Minecraft 26.4.1

Fabric Loader 0.20.1，Fabric API 0.169.3+26.4.1，Carpet 26.4.1+v261219。

| Org | 客户端检查数 | 结果 |
| --- | --- | --- |
| 1.47.0 | 33 | 通过 |
| 1.47.1 | 33 | 通过 |

安装包 `org-player-controller-v0.3.5+26.4.1.jar` 的 SHA-256 为 `4850e7b2f92472b5e4ebe5420e345ca6f55ddd28fc3fed45dab2163db661b3cb`。

测试使用隔离客户端与内置服务器，未覆盖独立多人服务器或大规模压力测试。

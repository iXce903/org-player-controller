# Minecraft 26.3 兼容性测试

安装包 `org-player-controller-v0.3.2+26.3.jar`

SHA-256 `4683281bd1be60a0597594c57dad90d9ae1b54987caa0c84fe735e6d9b5cda6f`

本机 Windows、JDK 25、Fabric Carpet 26.3+v260915。每次启动独立 Fabric 客户端，使用新的超平坦创造模式单人世界及内置服务端。各组合都加载相同的发布 JAR 和单独的测试模组。

| Org | Fabric Loader | Fabric API | 客户端与内置服务端 |
|---|---|---|---|
| 1.46.0 | 0.19.5 | 0.161.0+26.3 | 通过，26 项检查 |
| 1.46.0 | 0.20.0 | 0.164.0+26.3 | 通过，26 项检查 |
| 1.46.0 | 0.20.1 | 0.167.0+26.3 | 通过，26 项检查 |
| 1.47.0 | 0.19.5 | 0.161.0+26.3 | 通过，26 项检查 |
| 1.47.0 | 0.20.0 | 0.164.0+26.3 | 通过，26 项检查 |
| 1.47.0 | 0.20.1 | 0.167.0+26.3 | 通过，26 项检查 |

## 检查内容

- 编译基线使用 Org 1.46.0 和 Loader 0.19.5。另用 Org 1.47.0 和 Loader 0.20.1 编译，两次均通过 14 项单元测试。
- 客户端自动检查包括读取已保存的假玩家、备注回读、分组、移动与蹲下独立取消、跳跃按钮、周期动作高亮、定时下线与取消、登录后操作、批量创建按钮启用、分组改名以及整组下线后的状态。
- 单独检查发布包字节码、依赖范围和双语资源。中英文各 181 个键，键集合和占位符数量一致。
- 未测试独立多人服务器、Realms、其他模组共存或所有版本的任意交叉组合。离线测试日志中的在线账号与 Realms 验证失败不参与本地功能判定。测试仅检查跳跃命令可提交和批量输入可用，没有测量跳跃高度或执行大规模批量创建。
- 首轮测试的离线玩家标识配置错误，已纠正后重测。并行启动期间有客户端在模组测试开始前退出，最终逐个启动复核。

![控制页实机截图](control.png)

## 单元测试

- scheduleListLargerThanPacketRemainsComplete
- renamePreservesOtherFilters
- truncatedResponseIsRejected
- toggleHighlightsAreIndependent
- shortResponseUsesOnePacket
- statusAndExactGroupFiltersCompose
- globalSchedulesSearchAndSort
- individualSchedulesNeverIncludeAnotherPlayer
- groupJobsSkipHumansAndAlreadySatisfiedTargets
- delayConversionsAreSafeForTicks
- sortIsStableAndDoesNotChangeSource
- humanOccupantCannotExposeTelemetry
- emptyAndOversizedFragmentsAreRejected
- splitDoesNotBreakEmojiAndRoundTrips

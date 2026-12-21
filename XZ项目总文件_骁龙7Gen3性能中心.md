# XZ 项目总文件｜骁龙 7 Gen 3 专属性能中心

> 本文件是本项目唯一的总交接文件：总目标、芯片规格、原有功能、核心算法、隔离规则、测试状态和后续工作统一维护在这里。新功能完成后只更新这里的“功能报告与版本记录”，不另建零散总结文件。

## 1. 项目总目标

将 XZ 模式升级为完整的横屏游戏启动器，并在保留原有功能和核心算法的前提下，增加 Snapdragon 7 Gen 3 专属性能中心。所有游戏优化必须按游戏包名进行白名单控制；普通应用、视频播放器和桌面应用不得继承游戏优化。性能提升以真实可复现数据为依据，不允许用虚构 FPS、伪造频率或关闭设备安全保护来表现提升。

## 2. 芯片识别与规格基准

- 目标芯片：**Qualcomm Snapdragon 7 Gen 3**。
- 芯片平台识别：SM7550 / SM7550-AB；未知或不匹配时禁止套用芯片专属策略。
- 官方 CPU 规格：1 个 Prime 核心最高 2.63 GHz、3 个性能核心最高 2.4 GHz、4 个能效核心最高 1.8 GHz。
- GPU：Qualcomm Adreno；实际 GPU 频率和可用调度能力由设备固件及 OEM 实现决定，当前不写入 GPU 频率节点。
- 官方资料：[Qualcomm Snapdragon 7 Gen 3 Product Brief](https://docs.qualcomm.com/doc/87-64372-1/87-64372-1_REV_A_Snapdragon_7_gen_3_Mobile_Platform_Product_Brief.pdf)。
- Android 性能框架：[ADPF](https://developer.android.com/games/optimize/adpf)；[Thermal API](https://developer.android.com/games/optimize/adpf/thermal)。
- 截图中 2.40 / 3.30 / 3.73 GHz 的数值不作为 SM7550 的官方规格或锁频目标。它们最多是某个设备/工具界面读数，必须与本机 SoC 标识分开核验。
- Snapdragon 7+ Gen 3 是另一款芯片，不能把它的规格混入 SM7550 配置；以后如需支持，必须单独识别平台 ID 并建立独立配置。

## 3. 原有功能与算法保护清单

以下原有模块不得在 UI 重构时随意删除：

1. `PerformanceEngine`：命令执行、Shell 安全校验、设置/属性快照、读回验证、恢复原值。
2. `ChipsetProfileDetector`：只读芯片识别；未知芯片不得猜测。
3. `TelemetryHub` 与 `FrameParsers`：帧率、帧时间、1% Low、Jank、CPU 负载、CPU 频率、温度和电量采样/解析。
4. 游戏安装识别、游戏档案、Android Game Mode、游戏包级编译优化、游戏启动入口。
5. XZ 全局模式及其恢复逻辑；它仍是单独的系统级功能，不得伪装成单游戏功能。
6. 触控、动画、Wi-Fi、固定性能、电源管理、刷新率、DNS、稳定性保护、工具/HUD、自动化和高级设置。
7. 快捷设置入口与恢复默认逻辑。

改动原则：先审计、再增量增强；保留原始数据路径与回滚能力；任何新算法必须有单元测试和报告。

## 4. 新增芯片专属页面

页面名称：**骁龙 7 Gen 3 专属性能中心**。

页面功能：
- 芯片识别状态和 SM7550 平台信息。
- 官方 CPU 拓扑/频率上限说明（仅作为规格，不作为强制锁频命令）。
- 游戏白名单管理；新识别游戏默认不加入白名单。
- 实时帧率、平均帧时间、1% Low、Jank、CPU 频率读取结果、CPU/GPU/电池温度。
- Android 热状态与当前游戏性能模式建议。
- 只对已加入白名单的游戏请求 Android Game Mode。
- 不支持芯片时，显示识别结果且禁用专属策略。

## 5. 白名单与应用隔离规则

**白名单是唯一的游戏自动加速准入条件。** `isOptimized` 表示该游戏已被用户明确加入白名单；新游戏默认 `false`。

- 游戏识别只是候选发现，不代表自动授权优化。
- `applySnapdragon7Gen3Profile()` 只开启芯片策略标记，不得调用全局 `applyXzModeBundle()`。
- `activateOneTapBoost()` 必须确认当前前台包名存在于白名单；否则不执行任何性能设置。
- `onForegroundChanged()` 只为白名单游戏应用档案；切换游戏前先结束上一个会话；返回 XZ 应用或进入未授权应用时清理会话。
- 游戏档案允许使用按包名应用的 Android Game Mode / Doze package allowlisting。不同 Android 版本和 OEM 对 Game Mode 的支持不同，必须检查执行结果。
- 游戏会话期间，不触发系统全局刷新率降档；游戏档案不得锁定全局刷新率。
- 普通应用不会获得游戏包的 Game Mode。全局 XZ 模式仍独立存在，用户手动开启时其功能仍可能影响系统其他应用；界面需明确标注“系统全局”。

## 6. 新增核心策略

### 6.1 `Snapdragon7Gen3Policy`

纯 Kotlin、可单元测试的策略模块：
- Android thermal status 0–2：推荐 `performance`。
- thermal status 3（SEVERE）：该游戏包回落到 `standard`。
- thermal status 4–6（CRITICAL / EMERGENCY / SHUTDOWN）：该游戏包切换 `battery`。
- 热状态不可用：遵从用户显式选择的 `performance`，但页面必须显示“温控数据不可用”。
- 策略只返回游戏模式决策；实际执行时必须传入白名单游戏包名。
- 帧稳定性分析只报告真实数据：帧率或帧时间缺失时显示不可用，不补造数据。

### 6.2 温控与安全边界

- 使用 Android PowerManager thermal status 只读监控温控状态。
- 保留 OEM/固件 thermal daemon；禁止关闭、绕过或伪造温控状态。
- 不向 `/sys/devices/system/cpu` 或 GPU devfreq 写入未经设备验证的频率值。
- 不强制全局 Vulkan、SurfaceFlinger 或全局刷新率。
- 不使用忙循环、CPU 占用拉满或反复调频作为“加速算法”。

## 7. 性能测量与验收标准

每次测试尽可能保持相同设备、游戏版本、画质、场景、屏幕刷新率、网络和环境温度。记录：
- 平均 FPS、1% Low、平均帧时间、Jank 百分比。
- CPU/GPU/电池温度、CPU 频率读取结果、功耗（如果设备可读）。
- 测试持续时间及热状态变化。
- 游戏启动/切换/退出后，普通视频播放与其他应用图形显示是否正常。

只有获取到设备实测数据后，才能宣称提升百分比。CI 测试通过不等于设备实测通过。

## 8. 页面/模块路线

1. 芯片识别与规格核验。
2. 独立芯片中心 UI。
3. 游戏白名单默认关闭、显式授权。
4. 游戏包级 Game Mode 与热状态自适应。
5. 生命周期切换与恢复保护。
6. 帧时间、温度、功耗数据采集和性能对照。
7. 再评估是否有该 OEM 真正支持且可按包名隔离的额外接口；未经验证不启用。
8. 与新游戏启动器 16:9 页面整合；原功能入口均保留。

## 9. 功能报告与版本记录

### 基线版本

- 上一轮 XZ 视频隔离基线 commit：`c4da7b84bf791345592a31f7e221f4d8e77b22ab`。
- 上一轮 CI run：`50456611844`，结果 success。
- 上一轮 APK artifact：`XZ-Mode-debug-APK`（artifact id `17297282312`）。
- 上述为本轮改动前基线，不代表本轮 Snapdragon 页面已构建。

### 本轮 Snapdragon 7 Gen 3 页面改造

- 新增：独立骁龙 7 Gen 3 页面、芯片规格基准、帧率/帧时间/CPU 频率/温度显示。
- 新增：`Snapdragon7Gen3Policy`，按 Android thermal status 对白名单游戏包选择 Game Mode。
- 改造：游戏白名单新条目默认关闭；只有用户显式开启的游戏触发自动档案。
- 改造：骁龙专属档案不再执行全局 XZ 一键包。
- 改造：游戏一键加速只接受前台白名单包；不在白名单时不应用设置。
- 改造：返回应用、切换游戏、移出白名单时结束当前会话；游戏会话期间不由稳定性保护改写全局刷新率。
- 保留：独立 XZ 全局模式、原有性能模块、备份恢复、Telemetry、游戏库、工具和高级页面。
- 新增单元测试：thermal status 到 Game Mode 映射。
- 编译状态：以本轮最新 GitHub Actions run 为准。若尚未成功，必须标记“待 CI”；不能声称 APK 已生成。
- 设备实测状态：待用户在目标设备上测试；不能由 CI 代替。

### 每个后续功能的报告模板

- 功能名 / 版本 / commit：
- 修改文件：
- 保留的原核心算法：
- 新增算法与输入输出：
- 是否严格按白名单生效：
- 全局设置变更：
- 单元测试 / 构建结果：
- 设备实测数据：
- 已知限制 / 回滚方式：
- 下一步：

## 10. 跨对话交接规则

任何新对话接手本项目，先完整读取本文件，再查看仓库最新 commit、工作流结果和未提交改动。不得只根据聊天摘要猜代码状态。新功能完成后先更新本文件的报告和版本记录，确保它始终是唯一的项目总文件。



## 11. 最新实现审计（2026-12-21）

### 本轮已写入构建流水线的代码改动

- 独立新增“骁龙 7 Gen 3”导航页；原 Boost、Monitor、Tools、Games 等页面保留。
- 芯片识别以 SM7550 / SM7550-AB 为准，其他芯片不套用该策略。
- 游戏白名单改为显式加入：新识别游戏默认关闭。
- 骁龙芯片策略与全局 XZ 一键模式解耦；启用芯片策略不会再调用 `applyXzModeBundle()`。
- 前台切换时只为白名单包执行对应档案；离开游戏或切换到其他包会结束上一个会话。
- 游戏模式采用按包名的 Android Game Mode 请求，并根据 Android thermal status 做热状态回退。
- 原有 `cmd package compile -m speed-profile -f <package>` 应用代码 AOT 编译已整合到芯片页；现在必须先加入白名单，编译动作不会自动把游戏加入白名单。
- 游戏会话不再自动触发全局勿扰、强制横屏、保持唤醒或清理其他后台进程；这些旧自动化入口仍保留为独立功能，不从单游戏优化链路自动调用。
- Stability Guard 在游戏会话期间不再为了低 RAM 自动结束其他应用进程；也不会在游戏会话期间改写全局刷新率。
- 不添加未经验证的 CPU/GPU 频率写入，不关闭或绕过固件温控，不重新启用全局 Vulkan / SurfaceFlinger。

### 性能收益边界

- Android Game Mode 与按包 AOT 编译是实际存在的包级能力。AOT 可能改善该游戏的代码启动/运行时编译开销，但不保证提高 GPU 瓶颈场景的平均 FPS。
- 游戏帧率、帧时间、1% Low、Jank 和温度只展示系统实际能读取的数据；不可读时显示不可用。
- 系统 OEM 对 Game Mode、thermal status、频率 telemetry 的支持存在差异；命令被接受也不等同于硬件实测性能提高。
- 若将来要增加更深的 CPU/GPU 调度能力，必须先验证目标手机的 OEM 接口、权限范围、原值快照和恢复逻辑，并确保接口确实按目标游戏包生效。不得猜测节点或写入频率。

### 本轮提交与构建状态

- 核心页面补丁：`scripts/patch_snapdragon_page.py`（由分段 Base64 payload 加载，避免传输截断）。
- 会话隔离补丁：`scripts/patch_game_session_isolation.py`。
- AOT 白名单补丁：`scripts/patch_snapdragon_compile_button.py`。
- 构建工作流已串接以上补丁。
- 最新代码工作流提交：`ae1c6bdd0efa0a67fc2a0adea393d3dbd93f1a24`。
- 最新 GitHub Actions run：`50771306449`；截至本记录，补丁应用步骤全通过，单元测试与 assembleDebug 正在运行。
- 更早的尝试 run 因主补丁 Base64 传输截断而失败，已由分段 payload 修复；那些失败运行不是最终版本。
- 本地对干净源码副本执行三个补丁后，白名单默认关闭、芯片页不触发全局 XZ、游戏自动化不清理其他 App 等源码断言通过。
- APK 构建状态仍须以最新 Actions run 最终结论为准；尚无本轮设备实测数据。

### 本轮功能报告

- 功能名：骁龙 7 Gen 3 专属性能中心 + 白名单游戏隔离。
- 修改范围：芯片检测展示、Dashboard 导航、MainViewModel 游戏生命周期、热状态策略、ART AOT 入口、会话自动化调用路径、测试和 CI 补丁脚本。
- 原有核心算法：保留 PerformanceEngine 安全执行/快照/恢复，ChipsetProfileDetector，TelemetryHub / FrameParsers，原游戏库、游戏模式、编译、HUD、工具和全局 XZ 功能。
- 新增算法：基于 Android thermal status 的游戏 Game Mode 策略；帧时间/1% Low/Jank 评估提示。
- 白名单：新游戏默认关闭；只有明确加入名单的包才进入自动游戏档案。
- 全局设置：芯片专属路径不修改全局图形 renderer、SurfaceFlinger、刷新率或 CPU/GPU 锁频。
- 单元测试/构建：当前 CI 正在运行，最终结果待确认。
- 设备实测：待在目标手机、目标游戏、相同画质和场景下采样验证。
- 已知限制：Android API 与 OEM 能力不同；无权控制的 CPU/GPU 节点不会假装可调。
- 回滚：通过 GitHub commit 回退相应 patch 脚本和 workflow 变更；恢复前须检查当前 main 分支，不得直接覆盖后来提交。

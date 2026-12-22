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


## 12. 第二轮逻辑、性能与中文界面审计（2026-12-21）

### 12.1 已修正的逻辑问题

- 修复 MainViewModel 漏掉 `Snapdragon7Gen3Policy` 导入导致的 Kotlin 编译错误。
- 温控策略只对当前前台且处于白名单的游戏包提交 Game Mode 请求。
- 温度正常/轻度/中度时，保留用户为该游戏保存的模式；严重热状态回落到标准，临界及以上回落到省电。设备固件温控始终保留。
- Game Mode 命令只有返回成功后才记为已应用；失败时记录警告并显示中文反馈，同一包/同一模式最多每 30 秒重试一次。
- 用户将当前已在前台的游戏加入白名单时，立即应用该游戏档案，不再等待下一次前台事件。
- 用户在游戏运行中修改该游戏模式时，立即对该游戏包重新提交模式请求。
- 移出白名单时，重置该包的 OEM Game Mode 默认值；游戏正在运行时额外结束该会话。重置失败会显示反馈，不伪称已恢复。
- 游戏会话自动流程不再清理其他应用后台进程，也不自动触发全局勿扰、横屏或保持唤醒。
- 自动游戏档案不再添加 Doze 白名单。Doze 白名单影响待机/后台耗电策略，不是前台 FPS 优化；原独立底层方法仍保留供原有工具/恢复功能使用。
- AOT 入口需要先加入白名单；游戏正处于前台时拒绝预编译，避免打断当前游戏。
- 芯片页面帧率、帧时间、1% 低帧率和卡顿率只取自当前采样包名确实位于游戏白名单的情况。系统 CPU/GPU/电池温度明确作为整机数据，不能误称为单游戏温度。

### 12.2 性能指令有效性审计

**Android Game Mode**
- 命令按游戏包名工作，不修改系统全局 renderer 或全局刷新率。
- Android 官方文档说明，`cmd game mode [standard|performance|battery] <PACKAGE_NAME>` 可切换指定游戏模式；但目标包必须支持相应模式，且 OEM 的游戏模式干预决定是否产生实际效果。
- 命令被系统接受只证明请求成功，不等于平均 FPS 已提升。必须以目标手机的游戏实测验证。
- 参考：[Android Game Mode API](https://developer.android.com/games/optimize/adpf/gamemode/gamemode-api)。

**ART speed-profile**
- 这是目标游戏包的应用代码预编译，不是 GPU 着色器编译。
- 原实现只检查 shell 退出码，可能把 ART 回退到 `verify` 的情况也误报为预编译成功。
- 新实现执行 verbose 的 package-scoped speed-profile 编译，并检查 `actualCompilerFilter=speed-profile`。只有明确核验成功才将 `isCompiled` 标为完成；返回 `verify` 或无法核验时报告失败/未确认。
- 即使成功，也可能只减少热点代码的即时编译开销，不保证提高 GPU 瓶颈场景的平均 FPS。
- 参考：[AOSP ART force compilation](https://source.android.com/docs/core/runtime/jit-compiler)，[ART Service configuration](https://source.android.com/docs/core/runtime/configure/art-service)。

**温控**
- 使用系统 Thermal Status 判断设备热状态，不关闭固件温控，不修改 CPU/GPU 频率节点。
- Thermal Status 和 CPU/GPU/电池温度是设备级观测，不是每个游戏进程独享的数据。
- 严重热状态时降低该游戏请求的模式，目标是维持持续稳定并保护设备，不是越热越强制拉频。
- 参考：[PowerManager Thermal Status](https://developer.android.com/reference/android/os/PowerManager)。

**明确不计为游戏专属性能提升的原功能**
- 窗口动画缩放、触控设置、Wi-Fi 省电、固定性能模式、电池策略、系统刷新率等仍有系统级影响范围。
- 这些功能保留在原有 XZ/系统工具页面，不由骁龙白名单引擎自动调用；页面必须标注“系统级”。
- 全局 Vulkan、SurfaceFlinger 覆写及自动全局刷新率锁仍维持此前的视频兼容隔离。

### 12.3 中文界面审计

- 已新增简体中文 UI 补丁，覆盖主页导航、性能模块、游戏档案和模式标签、Shizuku 指引、常用更新弹窗、部分高级调节和工具页。
- 骁龙页面芯片规格、模式状态、帧率字段和操作提示使用中文；品牌名/协议名/平台 API（如 Shizuku、Vulkan、Adreno、ART）保留专有名称。
- 后续仍需以完整 patched-source ZIP 对所有可见页面做字符串扫描；不能在未检查全部页面之前声称 100% 全中文。
- 不改变原有页面结构与核心功能入口，只替换用户可见文字和芯片页的呈现。

### 12.4 本轮功能报告

- 功能：中文界面、白名单游戏数据归属、温控命令状态核验、ART 编译真实性核验、移出白名单恢复默认 Game Mode。
- 重要新增脚本：
  - `scripts/patch_chinese_interface.py`
  - `scripts/patch_snapdragon_thermal_retry.py`
  - `scripts/patch_art_compile_verify.py`
  - `scripts/patch_snapdragon_telemetry_scope.py`
  - `scripts/patch_game_mode_reset.py`
- 变更均在 Android CI 补丁步骤中按顺序应用，不直接改动原始 source ZIP。
- 最新集成提交：`1bea998c00f3e9ad801f89d5d0d9b50bad514c45`。
- 最新 CI run：`50783516280`；截至本次记录仍在排队/未开始，最终编译结果待核验。
- 前一轮 run `50783228031` 已通过所有源码补丁步骤，单元测试和 APK 编译进行中；尚未得到最终结论。
- 之前 run `50771306449` 的失败根因为缺少策略类 import；该 import 已加入补丁并通过之后的补丁应用步骤。
- 设备实测：尚未完成。当前没有可信的目标手机游戏前后 FPS / 1% Low / 温度对照数据，不得宣称已获得具体提升百分比。

### 12.5 后续验收门槛

1. 最新 CI 的 unit tests 与 assembleDebug 必须全部成功。
2. ART 验证代码必须编译通过；没有可验证的 `speed-profile` 时必须显示未确认。
3. 检查导出的完整 patched-source ZIP，扫描主页、芯片页、高级页、工具页、更新弹窗的剩余英文可见文本。
4. 检查白名单切换、游戏退出、取消白名单、Game Mode reset、Shizuku 失效/重启后的恢复行为。
5. 在目标设备对同一款白名单游戏、同一场景做优化前后对照；记录平均 FPS、1% Low、帧时间、温度及测试持续时长。


### 12.6 2026-12-21 后续复核与修正（持续进行）

**本轮发现并处理的问题**
1. cmd game list-modes <包名> 的输出匹配正则曾多转义一层，无法可靠读取原 Game Mode。已修正为匹配 current mode: ... 的空白字符；无法读取原值时仍拒绝覆写，以保护用户原设置。
2. 第 52 次构建中 Kotlin 编译成功，assembleDebug 也成功；但 75 项测试中有 2 项 ChipsetProfileDetectorTest 失败。测试报告确认根因是把内部检测标识 Qualcomm Snapdragon 7 Gen 3 / SoC 未知 改成中文，破坏既有接口契约。修正方式是保留检测器内部标识，只在骁龙页面显示层转换成“高通骁龙 7 Gen 3”/“芯片型号未知”；不修改芯片识别判断逻辑。
3. 为避免游戏退出后延迟温控任务重新打开 Game Mode，已增加温控任务执行前的前台包名、策略开关和白名单三重检查；普通游戏档案和手动模式任务也增加活动包名/白名单复核。
4. 新增引擎级 Game Mode 互斥锁补丁，计划将应用、温控切换、退出恢复和“恢复全部”串行化，防止设置请求与恢复命令交错。此项须以新 CI 编译通过为验收标准。
5. 先前中文补丁没有覆盖 Android 实际生效的 app/src/main/res/values/strings.xml，所以启动器、快捷设置磁贴、无障碍服务、Shizuku 和悬浮窗资源仍可能显示英文。新增 scripts/patch_chinese_interface_complete.py，明确处理真实资源路径和常用反馈字符串；不改包名、命令、键名、芯片检测内部标识。

**新增/更新的集成脚本**
- scripts/patch_chinese_interface_complete.py：补齐真实 Android strings 资源、更新弹窗与主要操作反馈中文。
- scripts/patch_game_mode_mutex.py：对按包名的 Game Mode 设置、恢复与 Restore All 做串行化。
- 更新 scripts/patch_snapdragon_telemetry_scope.py：使用当前白名单游戏保存的模式偏好；没有正在采样的白名单游戏时，不再显示误导性的“当前游戏建议模式”。
- 更新 scripts/patch_snapdragon_thermal_retry.py：发出温控模式请求前再次核对游戏会话是否仍有效。
- 更新 scripts/patch_snapdragon_logic_audit.py：保留检测器内部稳定值；只对用户可见的芯片名称做中文映射，并修正白名单默认值和 Doze 说明注释。

**CI 状态**
- Run #52：50787020113。Kotlin 编译成功，APK 的 assembleDebug 成功；单元测试 75 项中 2 项因检测器字符串被翻译而失败，因此 CI 未进入 APK 验证/上传步骤，不能将本轮当作可安装发布件。
- Run #53–56：因持续更新而被并发策略取消，不作为验收结果。
- Run #57：50788538318；在后续修正提交前已启动，可能被更新批次取消。
- Run #58：50788722707，提交 c265196e92caace8775383c3a8868b684bd9dfa2，已包含检测器标识回退和界面层中文映射；等待最终 CI 结果。
- 后续提交 50e8e72ef2fc2e6878503809cc279805b57563aa 已把完整中文资源与 Game Mode 串行化步骤加入工作流；后续提交 13dec855ba5163324852d07e0c648cdbaa6f648d、6fb026560402c01a9a37bd6f70dbed5d48862cc5 和 c265196e92caace8775383c3a8868b684bd9dfa2 继续收紧白名单会话检查与芯片检测器兼容性。以最新一次非取消的 CI 为准。
- 只有单元测试、APK 编译、APK 校验和 artifact 上传全部成功，才可标记为“构建完成”。

**性能结论**
- 当前确认的是功能逻辑与命令的适用范围/可核验条件，不是目标设备的实际增益。Game Mode 是否产生效果取决于 Android 与 OEM 支持；ART speed-profile 主要作用于应用代码编译，不应包装为 GPU 着色器加速。
- 目前没有目标设备的优化前后同场景数据，因此仍不得声称平均 FPS、1% Low 或温度已经提升。最终报告必须以同设备、同游戏版本、同画质、同场景、同测试时长的实测结果为依据。


### 12.7 2026-12-21：7.3 重大版本与严格游戏隔离（持续验收）

**版本目标**
- versionName 固定为 7.3；versionCode 最低提升到 100073，应用 applicationId 保持不变，避免改变原安装身份。
- 应用标题和发布构建产物统一使用 XZ 模式 7.3 / XZ-Mode-7.3。
- 版本号已经在 CI 脚本中设置；必须等单元测试、Kotlin 编译、APK 校验、SHA-256 和 artifact 上传全部成功，才可标记为 7.3 构建完成。

**游戏范围的强制规则**
1. XZ 一键加速只允许作用于当前前台且明确加入白名单的游戏包。非白名单应用、视频播放器、桌面、系统界面一律不执行 Game Mode 或 ART 写入。
2. 游戏模式调用必须传入 shouldApply；恢复调用必须传入 shouldReset。两者在引擎互斥锁内检查，并在真正发出 shell 写入命令前再次检查，降低切换应用时的迟到命令风险。
3. Android Game Mode 会先用 cmd game list-modes <package> 读取该游戏支持的模式；只允许请求系统列出的模式；发出命令后再次读回确认。模式不支持或输出不可解析时失败关闭，不退回全局设置。
4. 每个游戏首次变更前保存其原始 Game Mode；退出、移出白名单、手动关闭时恢复快照并读回核验。缺少可信快照时不猜测恢复值。
5. ART speed-profile 只允许对白名单且非前台的游戏包执行；必须核验 actualCompilerFilter=speed-profile 才报告已完成。该功能是应用 DEX 代码预编译，不是 GPU 着色器编译，也不保证平均 FPS 提升。
6. 前台离开或切换游戏时，自动点击、性能悬浮窗和准星会被停止；这些工具只能在当前前台白名单游戏内启动。
7. 温控策略只读系统热状态并根据严重程度调整该游戏的 Game Mode 请求；不修改 CPU/GPU 频率节点、不绕过固件热保护、不强制关闭系统温控。

**全局/跨应用写入控制**
- 游戏一键加速不再调用全局窗口动画、触控、Wi-Fi、电池、固定性能模式、刷新率、Vulkan、SurfaceFlinger、温控覆写、后台进程清理或全局存储维护。
- 引擎层将全局刷新率锁、Vulkan/SurfaceFlinger 启用、触控增强、Wi-Fi 低延迟、Fixed Performance、全局电池策略、勿扰、phantom 进程修改、缓存清理、后台冻结/限制等新启用动作设为失败关闭；保留恢复旧状态的路径。
- 旧版本如果留下系统级 XZ/刷新率/图形覆写，首次 Shizuku 授权时迁移恢复；只有所有恢复步骤成功才写入迁移完成标记，失败则保留旧标记以便下次继续恢复。
- 独立系统视觉偏好仍需逐项核查；没有白名单游戏会话时不得由自动游戏链路触发。

**新增安全修复**
- 陀螺仪检测改为只读采样，不再为了测量而关闭系统省电模式。
- 自动点击、HUD、准星加上当前前台白名单校验，离开游戏时停止。
- 全系统存储维护、系统缓存整理、后台结束操作不再由游戏性能流程调用。
- 快捷性能区域改为严格游戏隔离说明卡，避免将全局系统开关混入游戏加速面板。
- Dashboard 恢复基线取自本仓库上一份完整导出，并在补丁中校验 GamingTuningSection、AdvancedTuningSection、ActionTile、EasyToggleCard、ShizukuStatusBanner、监控区、HUD、游戏启动器和模式弹窗等共用组件仍在，防止页面局部替换破坏整个 UI。
- 骁龙性能页采用深蓝渐变头卡与分区卡片层级，使用简体中文说明游戏白名单边界。

**性能提升证据标准**
- 当前可以确认代码请求的是包级 Android Game Mode，及在系统存在可用 profile 时执行 ART speed-profile。不能把 cmd game mode 接受请求或 ART 编译成功直接等同于帧率提升。
- 尚无用户设备上同一游戏、相同版本/画质/场景/时长的前后对照结果；暂不能报告平均 FPS、1% Low、帧时间、卡顿率或温度的数值改善。
- 后续性能验收必须分别记录：平均 FPS、1% Low、P95/P99 帧时间、Jank、整机温度/热状态、功耗、游戏版本、画质、测试时长与模式。没有可归属到前台白名单游戏的帧数据时，UI 显示“暂无”，不能用其他应用或视频帧率冒充。
- 若目标游戏不支持 Android Game Mode，或设备厂商没有提供有效性能干预，该游戏只能显示“不支持/系统未接受”，不得改用系统级方式强制加速。

**CI 记录（截至本节更新时）**
- Run #78 50795649342：版本 7.3 写入、全局锁定补丁执行成功；Kotlin 编译阶段发现 Dashboard 共用组件缺失，未生成 APK。
- Run #79 50796575058：最终安全补丁因 Python helper 名称误用失败，未进入编译。
- Run #80 50796736162、#81 50796784695、#82 50796963059：因持续修正触发并发构建策略取消，均不能作为验收结果。
- Run #83 50797408831：后续代码更新前被取消。
- Run #84 50797431225：加入完整 Dashboard 恢复基线和 UI 组件校验，等待实际执行。
- 之后以最新一次未取消的 CI 为准；通过脚本阶段不等于 Kotlin 编译通过，更不等于 APK 可安装。

**交接约束**
- 本文件继续作为唯一总交接文件。新会话开始先读本节及最新 CI 记录。
- 禁止恢复全局渲染器/SurfaceFlinger/刷新率/温控覆写作为“性能增强”。
- 不可在没有设备实测前宣称性能提升百分比。

## 13. 7.3 重大版本升级与严格游戏隔离复核（2026-12-21）

### 13.1 版本标识

- 应用显示版本：**7.3**。
- Gradle versionName：7.3。
- Gradle versionCode：设置最低值 100073，并保留更高的 CI 环境变量值。
- 应用 applicationId 保持原值，避免因包名变化造成旧安装无法覆盖更新。
- APK / 源码构建产物命名统一为 XZ-Mode-7.3。
- 7.3 是重大版本标识，不代表已经取得设备端性能提升；仍需以 CI、目标设备实测分别验收。

### 13.2 本轮严格隔离调整

- XZ 一键加速改为**当前前台白名单游戏包级 Game Mode 请求**，不再把全局触控、动画、Wi-Fi、电池或图形设置捆绑成“一键加速”。
- 普通应用、桌面、视频播放器不满足前台白名单准入条件时，不执行游戏加速请求。
- Game Mode 写入在互斥锁内重新检查当前前台包、白名单状态和请求代次；游戏切换后旧请求失效。
- 关闭游戏加速、关闭骁龙策略、移除白名单、执行恢复全部时，递增请求代次，使队列中的旧写入无法在恢复后重新应用。
- Game Mode 先检查目标包支持的模式；恢复时要求存在可信的原始模式快照，不再猜测默认 standard。
- 游戏模式写入成功后读回确认；只凭 shell 退出码不能标记成功。
- ART speed-profile 编译必须是白名单游戏包；当前前台正在运行的游戏拒绝编译。编译过滤器读回不匹配时不能报告成功。
- Stability Guard 对温度、电量、内存进行只读监测，不自动结束其他应用，不创建全局刷新率限制。
- 全局刷新率锁定入口改为停用/恢复提示；旧版遗留全局设置在取得 Shizuku 授权后执行一次性恢复迁移，恢复失败时保留迁移标记以便下次重试。
- 触控、Wi-Fi 等原独立工具若仍保留，必须明确标注“系统级·手动”，不能被游戏加速链路自动调用。

### 13.3 性能功能有效性与边界

- 真实可用的游戏级能力：Android Game Mode（系统/OEM 支持时）以及 ART speed-profile（系统支持并成功读回时）。
- 这两项不是 GPU 超频；它们不能保证提高平均 FPS。Game Mode 的效果取决于 OEM 的配置，ART 编译更可能改善代码编译/启动路径，不保证改善 GPU 瓶颈。
- CPU/GPU 频率、热状态和帧率数据只读采样；没有设备接口或权限时显示不可用。
- 不写入未经验证的 CPU/GPU sysfs 节点，不关闭 OEM 温控，不用忙循环或拉满 CPU 的方式伪造“性能提升”。
- 性能验收必须记录相同场景下的 FPS、1% Low、帧时间、Jank、温度和功耗。没有设备实测前，不公布提升百分比。

### 13.4 中文界面与页面验收

- 主标题和应用显示名设置为“XZ 模式 7.3”。
- 骁龙页面名称使用“骁龙 7 Gen 3 专属性能中心”。
- 游戏隔离提示使用中文，强调“仅当前前台白名单游戏”。
- 技术缩写如 Android Game Mode、ART、FPS、GPU、CPU、Jank、SM7550 可保留，因为它们是协议/硬件术语；面向用户的按钮、状态、说明和错误反馈应使用中文。
- 最终 UI 验收需检查所有 Compose 页面、弹窗、菜单、空状态、错误提示、设置项和通知，不只检查首页标题。

### 13.5 7.3 构建记录

- 版本补丁：scripts/patch_version_7_3.py。
- 严格游戏隔离补丁：scripts/patch_game_only_xz_ui.py、scripts/patch_game_mode_engine_verified.py 及相关生命周期/锁内校验补丁。
- 7.3 构建工作流：.github/workflows/hyperboost-build.yml。
- 当前最新工作流 run：50797991048（run 86，commit 9a972e54d01465a75f9b4fd01e4dfa82025b0ca1）。
- 本次检查时补丁应用、源码导出和版本 7.3 步骤均成功；单元测试与 APK 构建仍在运行，尚未确认成功。
- 尚未有 7.3 APK 成功产物，也尚未有目标手机设备端性能数据。后续必须用该 run 的最终结论更新本节。

### 13.6 重大版本后续验收门槛

1. testDebugUnitTest 全部通过。
2. assembleDebug 成功，APK 通过包名/版本名/签名基本核验。
3. 检查生成 APK 内的中文资源和页面文案，避免仅源码中文、产物仍旧英文。
4. 用静态审计确认游戏外包名无法触发 Game Mode / ART / 芯片热策略。
5. 检查切换游戏、退出游戏、移除白名单、关闭 XZ、恢复全部时没有迟到写入。
6. 在目标设备上验证视频播放、普通应用和桌面无绿屏/闪屏/花屏，再测试白名单游戏。
7. 同场景对照记录性能数据；没有数据不宣称“明显提升”。


## 14. 2026-12-21：7.3 第 86–91 次构建失败跟进（持续验收）

### 14.1 第 86 次构建（50797991048）失败结论
- Run #86，commit `9a972e54d01465a75f9b4fd01e4dfa82025b0ca1`，最终结论：failure。
- 失败阶段是 `testDebugUnitTest`，不是 Kotlin 源码编译错误；78 项测试中 14 项失败，导致 `assembleDebug`、APK 校验和 APK 上传步骤被跳过。
- 2 项 `ChipsetProfileDetectorTest` 失败：测试要求内部标识 `Qualcomm Snapdragon 7 Gen 3` 与 `SoC 未知`，实际返回值被本地化成“高通骁龙 7 Gen 3”与“芯片型号未知”。正确做法是保持检测层稳定标识，只在 UI 显示层转换中文。
- 其余 12 项 `PerformanceEngineRestoreTest` 仍按旧版全局启用行为验证动画、刷新率、触控/后台参数和 XZ pending 状态，与 7.3 禁止新增全局启用写入的设计冲突。不能通过删除测试步骤或跳过测试掩盖失败。

### 14.2 后续修复
- 已加入 `scripts/patch_7_3_isolation_tests.py`，在构建前将过时的全局启用测试替换为 7.3 当前规格的回归测试：所有系统级 enable API 必须失败关闭且不发出 shell 写命令；旧快照仍能按原值恢复；原本未设置的键恢复时删除；刷新率接口只允许恢复旧快照、不允许新增全局锁。
- 已修正芯片检测内部标识保持稳定，中文仅由骁龙性能页显示层映射。
- 第 90 次构建（50799350088）在“导出源码供复核”步骤失败，单元测试与 APK 构建被跳过；它不构成新代码的测试结果。

### 14.3 当前最新构建
- Run #91：`50799533346`，commit `6c9edbb87237bce2c97ebeee2dd2e7b48dbc8c59`；补丁与源码导出通过，但在测试/编译步骤开始前被后续提交触发的并发策略取消，不能作为验收结果。
- Run #92：`50799860866`，commit `963d722b453d9f55cee9a18a35cc76315aceed97`；同样因并发策略取消，不作为验收结果。
- Run #93：`50799897784`，commit `7a60851b237d7bfabf7a600103eb0b935efaae88`，为当前最新运行。所有源码补丁、扩展的系统级锁定回归测试替换、源码导出均通过；当前正在执行 `testDebugUnitTest assembleDebug`，APK 校验/上传仍待执行。
- 第 93 次测试还覆盖全局 Vulkan、SurfaceFlinger、温控覆写和 Doze 白名单写入必须失败关闭且不发出系统写命令。
- 下一步读取 Run #93 的最终测试结果和 APK artifact；如果失败，先依据 XML 报告修复测试/源码，不得关闭测试门禁。

### 14.4 验收提醒
- 通过单元测试和 assembleDebug 仍不等于已在 Android 17 目标手机安装验证。
- APK 需核对 versionName=7.3、versionCode、applicationId、签名与 SHA-256。
- 仍须实测视频播放兼容性及白名单游戏行为；没有同场景对照数据，不宣称 FPS 或温度提升。


### 12.8 2026-12-21：全局设置收口、恢复迁移与回归测试更新

**本轮进一步收口**
- PerformanceEngine 对剩余系统级启用入口增加失败关闭：屏幕常亮、屏幕休眠时间、横屏锁定、蓝牙/移动网络后台策略、系统触控坐标、夜间护眼、灰度、额外调暗、字体比例、深色主题、自动亮度和系统刷新率浮层。
- 普通应用 Doze 待机白名单写入也已禁用；游戏档案不再申请 Doze allowlist。
- 上述旧功能的恢复路径仍然保留；启用新的系统级覆写时不再执行 shell 写入。
- “高级设置”中的相关项目已标注为“已锁定”，稳定性保护文案改为只读监测；游戏自动化的勿扰、横屏、常亮和清后台入口改为停用说明。
- 陀螺仪测试只读执行，不会为测量关闭省电模式；自动点击、HUD、准星必须在前台白名单游戏内启动，离开游戏后停止。
- 首次获得 Shizuku 授权时，迁移逻辑改为调用 restoreAllDefaults() 恢复旧版本保存的全部快照，并额外恢复旧版 renderer / SurfaceFlinger / 刷新率覆写；只有全部恢复成功才写入迁移完成标记，失败时下次授权继续重试。
- 芯片检测器内部结果保持原有稳定字符串 Qualcomm Snapdragon 7 Gen 3 / SoC 未知；界面层才映射成中文，避免再次破坏既有识别测试。
- 更新 PerformanceEngineRestoreTest：不再要求全局性能功能可以启用；改为断言系统级启用入口失败且不发出 shell 命令，并验证原有 settings/device_config 快照仍能恢复、原先未设置的值仍能删除。
- Dashboard 完整组件恢复基线保留，快捷性能区只显示游戏白名单隔离说明；版本标题与构建产物名统一到 7.3。

**性能实现与边界**
- 当前唯一主动性能写入是按包名的 Android Game Mode；执行前核验当前前台包、用户白名单、系统支持模式、原模式快照，并在锁内和命令发出前二次检查，写入后读回验证。
- ART speed-profile 只对白名单且非前台的游戏包请求，并核验实际编译过滤器；它不是 GPU 着色器编译。
- 全局 CPU/GPU 频率、刷新率、渲染器、SurfaceFlinger、温控、电池策略、触控、动画、Wi-Fi、DNS、后台进程和显示偏好均不作为游戏加速的后备手段。
- 目前仍未获得真实手机上的同一游戏对照数据，不能声称平均 FPS、1% Low 或温度已经提高。用户设备上还需完成安装后实测，才能得出量化结论。

**最新 CI**
- Run #86 50797991048：Kotlin 编译与 assembleDebug 成功，但 78 项单测中 14 项失败。两项芯片检测器测试是内部字符串被翻译导致；其余旧测试仍期待全局性能设置可启用，与新隔离要求冲突。测试报告 artifact 17436521954 已下载并分析。
- Run #87–92：因持续修复和推送竞争而取消，或在导出阶段失败；不作为验收。
- Run #93 50799897784：因后续提交而取消。
- Run #94 50800215813：已包含稳定芯片检测器标识、完整全局设置锁定、全量旧配置恢复迁移、新回归测试和中文诊断标签；补丁、源码打包、源码导出已通过，正在执行 testDebugUnitTest 与 assembleDebug。等待最终结论。
- 只有单测全通过、Kotlin 编译成功、APK 校验及 SHA-256 生成成功、7.3 APK artifact 成功上传，才可以宣布 7.3 构建完成。

**唯一项目总文件仍为本文件；后续 CI 和设备实测均续写本节，不另建分散报告。**


## 15. 2026-12-21：XZ 模式 7.3 构建成功（Run #94）

### 15.1 构建结果
- GitHub Actions Run #94：`50800215813`，commit `ffa080e5598e37c3c9d1e01dc3b32b28ab8e65a4`，最终状态 `success`。
- 单元测试 `testDebugUnitTest` 与 APK 编译 `assembleDebug` 均成功；Gradle 输出 `BUILD SUCCESSFUL`，共 47 个 actionable tasks（46 executed、1 from cache）。
- APK 校验和生成、artifact 上传均成功；artifact ID `17438066883`，名称 `XZ-Mode-7.3-debug-APK`，约 34.48 MB ZIP，保留至 2027-01-04。
- 构建日志中的 APK SHA-256：`7b430eaaa7aee3b38536d3f487911d6ec974148d37781eb9421c1d4a3ef9afff`。已下载 artifact 并解压核对，`sha256sum -c SHA256SUMS.txt` 返回 OK。

### 15.2 版本与包信息
- 本次构建源码的 `app/build.gradle.kts` 明确设置 `versionName = "7.3"`。
- `versionCode` 下限为 `100073`，保留 CI 环境中更高的 VERSION_CODE。
- 原 `applicationId = "com.aistudio.hyperboost.mkvxyz"` 保持不变，以维持包名连续性。
- APK 文件大小：32,097,094 bytes；artifact 内同时包含 patched source ZIP 与 SHA256SUMS.txt。
- 注意：CI 的“Verify APK”步骤当前实际执行的是定位 APK、复制产物并计算 SHA-256；并未在该步骤显式运行 `apksigner verify` 或从二进制 Manifest 读取 versionCode。故本节不将签名证书和 APK 内部元数据校验描述为已独立完成。

### 15.3 当前交付状态与未完成验收
- 7.3 的单元测试和 Debug APK 构建已通过，构建产物已生成，可以提供下载。
- 尚未在用户的 Android 17 手机上安装、启动或长时间运行实测；也未验证该设备的视频播放无花屏、白名单切换恢复、游戏帧率/帧时间或温度变化。
- 尚无实机性能对照数据，不得宣称 FPS、温度或功耗已有量化提升。
- 后续实机验证需重点检查：首次启动/权限流程、关闭 XZ、切出游戏、移除白名单后 Game Mode 恢复、视频播放/桌面/普通应用无全局图形副作用。


### 12.9 2026-12-21：XZ 模式 7.3 构建验收通过

**最终 CI 结果**
- Run #94：50800215813
- 运行地址：https://github.com/afengxian520-rgb/-PULSE-Chinese/actions/runs/50800215813
- 提交：ffa080e5598e37c3c9d1e01dc3b32b28ab8e65a4
- 结论：success。所有代码补丁、中文资源、白名单隔离、全局设置锁定、测试、Kotlin 编译、assembleDebug、APK 校验和 artifact 上传步骤均成功。
- Gradle 日志：BUILD SUCCESSFUL in 3m 26s。
- APK artifact：XZ-Mode-7.3-debug-APK，ID 17438066883。
- Artifact ZIP 的 GitHub 摘要：sha256:34bf025b06c87c2364af7c155febc9f855dd0fc2b14edd79cc2519f1792ca17a。
- 独立 APK SHA-256：7b430eaaa7aee3b38536d3f487911d6ec974148d37781eb9421c1d4a3ef9afff。该摘要已与构建产物内的 SHA256SUMS.txt 完全一致。
- 应用构建元数据：versionName = "7.3"；versionCode 至少为 100073（允许 CI 环境变量提供更高值）；applicationId 保持原值以维持安装身份。
- 中文标题资源：app_name = XZ 模式、app_full_title = XZ 模式 7.3；主页标题为“XZ 模式 7.3”。

**最终验收边界**
- 构建与测试通过，代表源码和 APK 的构建质量门槛通过；不代表已在目标 Android 手机完成安装、视频播放和游戏场景实测。
- 目前没有目标设备上相同游戏、相同版本/画质/场景/时长的前后对照数据，因此仍不能量化声称 FPS、1% Low、帧时间、温度或功耗已有改善。
- 严格游戏隔离策略已纳入 7.3 源码：仅当前前台白名单游戏可发出按包名 Game Mode 请求；非白名单应用、视频播放器、桌面和系统 UI 不会成为游戏优化目标；游戏外全局性能写入被锁定，旧设置可恢复。
- ART speed-profile 仍只是游戏应用的 DEX 代码预编译，并不等价于 GPU 着色器编译，也不保证帧率增长。

**下一阶段**
- 在目标手机安装本次 7.3 APK 后，先验证桌面和视频应用场景没有系统级干预，再对白名单游戏做相同场景的前后性能记录。
- 记录平均 FPS、1% Low、P95/P99 帧时间、卡顿率、系统热状态、CPU/GPU/电池温度、功耗与游戏模式；任何无法明确归属到白名单游戏的帧数据都标为“暂无”，不得混用视频播放器数据。
- 后续只续写本文件，不另建分散项目报告。

## 16. 2026-12-21：横屏游戏空间与用户启动视频改造——当前交接总记录

> 本节为横屏改造项目当前唯一有效状态。若本节与更早章节中的旧状态冲突，以本节为准。**当前尚未生成包含横屏界面和用户启动视频的新 APK。**

### 16.1 用户最终要求（不得偏离）

1. 应用整体以横屏为主，界面参考用户提供的三张横屏截图，不是简单旋转原竖屏页面。
2. 横屏主页参考游戏启动器：顶部游戏图标横列、搜索框和头像；中间半透明磨砂玻璃风格功能卡片；下方当前游戏展示区与醒目的“启动游戏”按钮。
3. 功能页参考第一张截图：左侧固定纵向导航，右侧宽屏功能内容。原性能、监控、工具、游戏管理、骁龙 7 Gen 3 功能仍须可进入。
4. 启动动画必须使用用户上传的原视频 1000024630.mp4，不能换成其他动画或旧 Logo 脉冲动画。播放完毕或播放异常时进入横屏主页。
5. 游戏按钮必须连接真实游戏启动逻辑；不可只做静态样板。原 7.3 游戏白名单隔离、Game Mode 与 ART 逻辑不得为了外观改造而重写。
6. 界面文案尽可能简体中文，技术协议名、系统 API 名称可保留。

### 16.2 当前仓库与分支的真实状态（已重新查询）

- 仓库：afengxian520-rgb/-PULSE-Chinese
- 地址：https://github.com/afengxian520-rgb/-PULSE-Chinese
- 默认分支：main
- 已核验 main HEAD：978275aeb8cc1df92415653a7c52341cd7b2b08f
- 主构建工作流：.github/workflows/hyperboost-build.yml
- 主构建流程不是直接编辑仓库内导出的 Kotlin 文件，而是先提取根目录的 HyperBoost-Engine-Pro-1.8.4-XZ-Global120Hz-Source (1).zip，再按顺序运行 scripts/patch_*.py，最后执行 Gradle 测试与 APK 构建。
- 已创建工作分支：xz-landscape-startup-7-3。截至最后一次核验，该分支仍指向 main 原提交 978275aeb8cc1df92415653a7c52341cd7b2b08f，没有新的横屏代码提交。
- 该分支 Actions 查询结果为 0 次新运行。分支存在不代表代码已提交，更不代表 CI 已启动。
- main 上 Run #94（50800215813）是原版 7.3 竖屏基线构建成功记录；它没有包含本节横屏界面和启动视频，不能作为横屏版构建成功证据。
- 不要把之前尝试创建、但未纳入 tree/commit/ref 的 Git blob SHA 当成已提交文件。

### 16.3 本地已存在的横屏工程与交付文件

以下路径是在当前执行环境实际检查过的文件，不等于已上传到 GitHub：

| 文件 | 路径 | SHA-256 / 说明 |
|---|---|---|
| 横屏工程源码包 | /mnt/data/XZ-Mode-7.3-Landscape-Source.zip | e16187dfce771ab3437fefe200c2d18e489de72f0ce2280ecfe0329423dbd61e |
| 独立横屏补丁脚本 | /mnt/data/patch_landscape_game_launcher.py | f8973b9bcec6d31234255ab2d76cf79d19b7ba8f8734b832d9f9d06df310bc03 |
| 横屏工程目录 | /mnt/data/xz73-landscape/ | 完整 Android 工程工作副本 |
| 用户原视频 | /mnt/data/1000024630.mp4 | 49b5f08215adf3809ec18f5e4d69c01b4a39c7ce8cd1e08418da49e9a8682826 |
| 压缩派生视频 | /mnt/data/xz-startup-verified.mp4 | 76dd6890de68461af76c693672b64ec791153ecfefe4467e7b257191e7594981 |
| APK 内资源目标 | app/src/main/res/raw/xz_startup.mp4 | 工程副本中已存在；SHA-256 为 76dd6890de68461af76c693672b64ec791153ecfefe4467e7b257191e7594981 |

注意：XZ-Mode-7.3-Landscape-Source.zip 是横屏 Android 源工程副本，不是 APK。独立补丁脚本另存于 /mnt/data/patch_landscape_game_launcher.py。交接打包时须把该脚本另行放入交付包，不要假设它已包含在源码 ZIP 中。

### 16.4 用户视频核验结果

- 原始文件：1000024630.mp4
- 原始 SHA-256：49b5f08215adf3809ec18f5e4d69c01b4a39c7ce8cd1e08418da49e9a8682826
- 原始媒体参数：H.264，878×1920，60 fps；AAC 44.1 kHz 双声道；时长 3.343673 秒；638,152 bytes。
- 当前选用派生版：xz-startup-verified.mp4
- 派生视频 SHA-256：76dd6890de68461af76c693672b64ec791153ecfefe4467e7b257191e7594981
- 派生媒体参数：H.264，878×1920，60 fps；AAC 44.1 kHz 双声道；时长 3.342993 秒；92,382 bytes。
- 原片与派生片逐帧 SSIM：All = 0.998279。派生版没有降低分辨率、帧率或音轨声道数；体积约减少 85.5%。
- 应用资源 SHA 必须匹配派生版哈希 76dd6890de68461af76c693672b64ec791153ecfefe4467e7b257191e7594981。不可用 438×960、30fps、单声道的低规格文件替代。
- 最终资源必须以 res/raw/xz_startup.mp4 进入 APK，并在构建后从 APK ZIP 内抽取再次核验；只检查工程目录不够。

### 16.5 已修改到本地工程副本的内容

**启动视频（MainActivity.kt）**
- 使用 Android VideoView 和 Compose AndroidView 播放本地 R.raw.xz_startup。
- 播放完成或播放错误后，通过回调进入 Dashboard。
- Lifecycle 监听：ON_STOP 时暂停正在播放的视频；回到 ON_START 时恢复播放；启动页释放时调用 stopPlayback() 并清理播放器状态。
- 视频按 878:1920 比例完整显示，不强制拉伸为横屏。
- 上述代码已在本地工程副本，尚未经过 Kotlin 编译器验证。必须重点实测后台恢复、音频、完成/错误回调只触发一次。

**横屏界面（DashboardScreen.kt）**
- 新增左侧 LandscapeDashNavigationRail。
- 新增 LandscapeGameLauncherScreen：顶部游戏图标横列、搜索、头像；功能卡片；选中游戏展示卡与启动按钮。
- 搜索结果变化时重新确认当前可见的启动目标，避免搜索隐藏的游戏仍被启动。
- 无匹配游戏时，主操作区回退为“管理游戏”，仍可进入游戏管理。
- 五个原有功能页仍连接原有 DashTab / ViewModel：性能、监控、工具、游戏、骁龙 7 Gen 3。
- 游戏启动回调仍调用 viewModel.launchGame(game)，不是伪启动。
- 左侧导航进入所选功能页，游戏空间主页入口保留。

**Manifest 与版本**
- MainActivity 配置 android:screenOrientation="landscape"。
- versionName 仍为 7.3；最低 versionCode 从 100073 提高到 100074。
- 原 applicationId "com.aistudio.hyperboost.mkvxyz" 应保持不变。
- 方向锁定会使整个 Activity（包括原功能页）横屏显示；仍须在目标手机检查状态栏/导航栏占位、横屏高度、输入法和弹窗。

### 16.6 最近修正与静态检查结果

- 已修正搜索状态与选中游戏不同步的问题：启动按钮只能使用当前可见搜索结果。
- 已修正搜索无匹配时的交互：主操作区可进入游戏管理。
- 已加入视频前后台暂停/恢复，以及启动页退出后的播放器释放。
- 补丁脚本通过 Python py_compile 语法检查。
- 本地静态核对项目包括：横屏配置、视频资源引用、生命周期回调、播放器释放、主页标记、五个 Tab 入口、游戏搜索过滤与原 ViewModel 启动回调。
- 媒体参数、SHA-256、工程 ZIP 资源目录核对完成。
- **尚未完成 Kotlin 编译、Gradle 单元测试、APK 组装、APK 内资源抽取核验、设备实测。** 静态字符串检查不能替代这些验证。

### 16.7 本地构建失败原因（已复现）

在 /mnt/data/xz73-landscape 执行：

~~~bash
./gradlew testDebugUnitTest assembleDebug --no-daemon --stacktrace
~~~

Gradle Wrapper 配置使用 gradle-9.3.1-bin.zip。当前环境没有该 Gradle 分发包，尝试下载时返回：

~~~text
java.net.UnknownHostException: services.gradle.org
~~~

因此本地构建没有进入 Kotlin 编译任务。这不是 Kotlin 编译失败，也不是编译成功；准确状态是构建工具下载被网络阻断。应改用 GitHub Actions Runner，或在可联网且 Android SDK/JDK 完整的环境构建。

### 16.8 下一位接手者必须执行的 GitHub 集成步骤

#### 第一步：正确基线与分支

- 从 main 的 978275aeb8cc1df92415653a7c52341cd7b2b08f 开始。
- 可以复用 xz-landscape-startup-7-3，但先检查它是否仍与 main 相同；如已有他人提交，先比较，不可覆盖。
- 不要将横屏工程 ZIP 直接覆盖原始 Source ZIP。当前 CI 采用“原始 Source ZIP + 有顺序的 patch scripts”，应把本轮改造纳入同一流水线，保留游戏隔离补丁。

#### 第二步：把必要文件提交到工作分支

需进入仓库：
1. scripts/patch_landscape_game_launcher.py（使用记录 SHA 对应的本地文件）。
2. assets/xz_startup.mp4（从 /mnt/data/xz-startup-verified.mp4 复制；SHA 必须匹配 76dd6890de68461af76c693672b64ec791153ecfefe4467e7b257191e7594981）。
3. 更新后的本总文件 XZ项目总文件_骁龙7Gen3性能中心.md。
4. 更新后的 .github/workflows/hyperboost-build.yml。

上传视频是二进制文件。使用 GitHub Git Data API 时，应通过 create_blob 的 encoding="base64" 提交完整文件 Base64 字符串；不能把二进制作为 UTF-8 文本。随后用 create_tree（mode=100644、type=blob）加入工作树，create_commit，并 update_ref 到工作分支。提交后必须重新 fetch tree/文件，确认资产路径和哈希实际存在。若 API 单次内容大小受限，可将 Base64 切成多个文本片段文件，在 CI 拼接后解码；拼接后先验证哈希，再运行补丁脚本。

#### 第三步：扩展构建工作流

在现有 .github/workflows/hyperboost-build.yml 的 push paths 中增加：
- scripts/patch_landscape_game_launcher.py
- assets/xz_startup.mp4

在原有 7.3 逻辑、安全补丁和隔离测试补丁执行完成后、源码 ZIP 打包之前，加入以下步骤：

~~~yaml
      - name: Apply landscape game launcher and uploaded startup video
        shell: bash
        env:
          PROJECT_DIR: ${{ steps.extract.outputs.project_dir }}
        run: |
          set -euo pipefail
          python3 -m py_compile scripts/patch_landscape_game_launcher.py
          python3 scripts/patch_landscape_game_launcher.py "$PROJECT_DIR" "$GITHUB_WORKSPACE/assets/xz_startup.mp4"
          test -s "$PROJECT_DIR/app/src/main/res/raw/xz_startup.mp4"
          echo "Landscape launcher and startup video installed."
~~~

执行补丁之后再打包 patched source ZIP、导出 _inspection/source、运行单元测试和 APK 编译。现有源码导出步骤复制整个 app/src/main/res 资源目录，须确认最终导出包含 res/raw/xz_startup.mp4。

#### 第四步：构建后强制校验 APK 内视频

在 APK 校验步骤中增加：

~~~bash
set -euo pipefail
unzip -p "$apk" res/raw/xz_startup.mp4 > "$RUNNER_TEMP/embedded-xz-startup.mp4"
printf '%s  %s\n' '76dd6890de68461af76c693672b64ec791153ecfefe4467e7b257191e7594981' "$RUNNER_TEMP/embedded-xz-startup.mp4" | sha256sum --check -
~~~

如果 APK ZIP 内路径不同，先检查 APK 实际 entry，再修正校验路径；不能取消哈希校验。建议 artifact 命名 XZ-Mode-7.3-Landscape-debug-APK，以免与之前竖屏基线混淆。

#### 第五步：CI 验收门槛

以下必须全部成功，才可宣布新版 APK 构建完成：
1. 所有 Python patch 阶段成功。
2. 视频资产哈希验证成功。
3. testDebugUnitTest 全部通过。
4. compileDebugKotlin 成功。
5. assembleDebug 成功。
6. APK 内 res/raw/xz_startup.mp4 抽取后 SHA 与预期相同。
7. APK SHA-256 成功生成并复核。
8. installable APK artifact 上传成功。
9. 检查 applicationId 不变、versionName=7.3、versionCode 至少 100074。若只检查 CI 源码，必须明确标注；最好从 APK 二进制读取。

Run 为 cancelled、failure、仅 patch scripts 成功或仅源码导出成功，均不可当作 APK 完成。

### 16.9 新 APK 设备验收清单（目标设备 Android 17）

**启动视频**
- 首次启动确实播放用户视频，不再播放旧脉冲 Logo 动画。
- 视频完整显示，无横向拉伸、裁切、黑屏或解码错误。
- 检查声音；若用户希望静音，应另行按明确要求处理，不擅自删除音轨。
- 视频播放期间切到后台，声音应暂停；返回后继续播放。
- 视频播完只进入一次首页；若解码失败也能进入首页，不会卡在启动页。
- 当前代码在 Activity 新建且 savedInstanceState 为空时播放；第二次冷启动是否都播放，需要实机确认。

**横屏主页与导航**
- 应用进入横屏，无竖屏内容残留。
- 顶部图标横列、搜索、头像、磨砂卡片和当前游戏展示区无溢出。
- 检查无游戏、无搜索结果、一款游戏、多款游戏、长应用名等状态。
- 点击图标后主展示区切换；搜索变化后不能启动隐藏游戏。
- 游戏设置、游戏加速、监控工具、骁龙性能中心和左侧导航均进入真实功能页。
- 返回游戏空间后选择状态合理。
- 检查键盘弹出、系统栏、横屏安全区、弹窗和广告 Banner，不得挡住启动按钮或导航。

**原有功能与隔离**
- 游戏启动仍调用原 viewModel.launchGame(game)。
- 新游戏默认不会自动加入白名单；普通启动不会意外授予游戏加速。
- 只有当前前台白名单游戏可触发原 Game Mode / ART 逻辑。
- 离开游戏、切换游戏、移除白名单后验证恢复。
- 打开视频播放器、切回桌面、切普通应用，检查无花屏、绿屏、闪屏或跨应用设置变化。
- 只有能归属到前台白名单游戏的帧数据才显示游戏 FPS，不得用视频播放器帧率冒充。

### 16.10 当前交接者必须遵守的规则

- 不能把“本地源码补丁完成”说成“APK 已完成”。
- 不能把“Gradle 下载被网络阻断”说成 Kotlin 编译错误。
- 不得删除或降低单元测试门槛追求快速出 APK。
- 不得覆盖或删除原始 Source ZIP、游戏隔离补丁、恢复路径和 7.3 安全测试。
- 不得用 438×960 / 30fps / 单声道的低规格视频替代当前已核验的 878×1920 / 60fps / AAC 双声道派生文件。
- 本轮只改 UI、Activity 显示方向、启动媒体播放和构建资源；不能新增系统级性能写入。
- 用户要求单一总交接文件；后续 CI 状态、失败日志、修复记录和实机数据均追加到本文件。

### 16.11 当前完成度结论

- 本地工程副本：**已集成横屏界面、启动视频、前后台播放器生命周期和搜索选择修复。**
- 静态核验：**已完成部分；Python 补丁语法通过，视频媒体与文件哈希通过。**
- GitHub 源码提交：**未完成；工作分支目前未包含横屏代码。**
- GitHub Actions：**横屏分支尚无新 run。**
- Kotlin 编译 / 单元测试 / APK：**未完成。**
- Android 17 实机验收：**未完成。**
- 之前 Run #94 的竖屏 7.3 APK 不是本次横屏成品。

**下一项明确任务：将独立补丁脚本与正确的视频派生资源提交到 xz-landscape-startup-7-3，接入现有 build workflow，然后等待真实 CI 的测试、编译、APK 内视频哈希与 artifact 上传全部通过。**


## 12.10 横屏改造复核更新（2026-12-21）

- 已重新核对用户上传的 `VID_20261221_170536.mp4`，与交接原片 SHA-256 完全相同：`49b5f08215adf3809ec18f5e4d69c01b4a39c7ce8cd1e08418da49e9a8682826`。
- 派生启动资源仍为 878×1920 / 60fps / H.264 + AAC 双声道，SSIM All=`0.998279`；资源 SHA-256：`76dd6890de68461af76c693672b64ec791153ecfefe4467e7b257191e7594981`。
- 本地源码副本的横屏主页继续调整：顶部两枚快捷入口、游戏图标横列、搜索与头像，主展示区改为游戏图标背景裁切+暗色渐变，并显示真实白名单状态；启动仍调用原 `viewModel.launchGame(game)`。
- 本地横屏补丁脚本 SHA-256：`9d22930dd931e2ec2b033c819665f7326aa945bbe564711575600b3a3c46cdfe`。在已含旧横屏代码的源码副本上连续运行两次通过；`core/PerformanceEngine.kt` 与 `ui/MainViewModel.kt` 未被本轮横屏更新改动。
- 本地更新源码包 SHA-256：`36cc2d32577508d88dfb48b1b2ed63a3b1f4bdbe8acba4eec897526dc45a9658`。
- 本地 Gradle 构建再次尝试，仍在下载 Gradle 9.3.1 时因 `UnknownHostException: services.gradle.org` 失败；未进入 Kotlin 编译，单元测试和 APK 组装均未完成。
- **重要：横屏脚本和视频资源本轮仍未正式提交到 GitHub 工作分支；当前没有新的横屏 Actions run，也没有横屏 APK。** 本节只记录复核，不代表 CI 已通过。
- 用户已获得本地更新交接包，包含源码 ZIP、补丁脚本、原视频、派生视频、校验清单和 CI 接入步骤。


## 12.11 横屏 CI 接入尝试及真实失败记录（2026-12-21）

- 已从历史 Run #94 artifact 下载并提取 `XZ-Mode-7.3-patched-source.zip`，以该成功构建产物作为测试基线。
- 在该 7.3 源码基线上执行 `patch_landscape_game_launcher.py` 两次均成功；两次都校验了嵌入源码资源 `app/src/main/res/raw/xz_startup.mp4` 的 SHA-256 为 `76dd6890de68461af76c693672b64ec791153ecfefe4467e7b257191e7594981`。
- 为接入横屏构建，工作分支 workflow 新增了启动视频解码、补丁应用、APK 身份核验、APK 内视频 SHA 核验等步骤；当前这些步骤需要仓库资产文件：`assets/xz-landscape-patch.py.gz.b64` 和 `assets/xz-startup-video.gz.b64.part00` 至 `part13`。
- 新增 workflow 的 Run #95：ID `50817955075`，结果 `failure`。日志确认原 7.3 的所有补丁阶段（包括 isolation tests）均成功；在第 31 步横屏资产恢复阶段失败，直接原因是仓库没有 `assets/xz-landscape-patch.py.gz.b64`，因此随后的视频重建、横屏 patch、源码打包、Kotlin 编译、单元测试和 APK 打包全部跳过。
- 该 Run #95 **不是 Kotlin 编译错误，也不是横屏代码编译失败**；它没有进入 Kotlin 编译阶段。
- 横屏 patch 脚本和视频派生资源仍在本地交付包中；本轮未成功把全部视频分片纳入 Git 树。不要把当前工作分支视为横屏 CI 已通过。
- 真实待办：把 script gzip/base64 资产和完整、顺序正确的 video gzip/base64 分片写入横屏工作分支；提交后验证视频解码后的 SHA-256 必须为 `76dd6890de68461af76c693672b64ec791153ecfefe4467e7b257191e7594981`，再以 CI 编译、测试、APK 内视频 SHA、APK 身份和 artifact 上传全部通过作为交付条件。
- 当前仍无横屏新版 APK、无手机实测结果；历史 Run #94 APK 仍是横屏改造前基线，不可交付为本轮成品。


## 12.12 横屏版 7.3 已通过 CI 构建并交付（2026-12-21）

### 最终构建

- 最终修复提交：`b3bc3f331db66eaf943cc9bffff67c2f45554637`。
- GitHub Actions Run #97：ID `50825338901`，结果 **success**。
- 构建记录：https://github.com/afengxian520-rgb/-PULSE-Chinese/actions/runs/50825338901
- Run #97 的横屏资源处理通过：脚本解码、视频分片拼接、gzip/base64 解码、视频哈希验证、横屏补丁应用全部成功；日志输出 `Landscape launcher installed and verified`。
- Kotlin 编译、单元测试、APK 组装通过：`BUILD SUCCESSFUL in 4m 8s`；`compileDebugKotlin`、`testDebugUnitTest`、`assembleDebug` 均通过。
- APK 身份及资源核验通过：applicationId=`com.aistudio.hyperboost.mkvxyz`（保持原值）；versionCode=`100074`；versionName=`7.3`；APK 内存在 `res/raw/xz_startup.mp4`，并且其 SHA-256 与构建输入一致。
- 修复 Run #96（ID `50824539672`）失败原因：shell 的 checksum `printf` 格式把换行写成字面反斜线+n，导致 sha256sum 误把路径末尾的 `\n` 当成文件名；三处 checksum 格式均已修复。Run #96 的横屏资源/补丁阶段已通过，未进入编译。

### 横屏界面核验

- 已从最终构建产物导出的补丁后源码复查 `AndroidManifest.xml`，确认主 Activity 使用 `android:screenOrientation="landscape"`。
- 横屏首页源码包含：左侧页面导航；顶部游戏管理/游戏设置快捷入口、游戏图标横列、搜索框与头像；游戏设置/游戏加速/实时监控工具三张横向功能卡；当前选中游戏的大型背景展示与启动按钮；右侧骁龙性能中心和游戏工具卡片。
- 启动视频通过独立 `HyperBoostStartupScreen` 播放，后台停止/恢复时管理播放生命周期，播放结束或播放异常都会结束启动页。
- 该布局是按用户提供的三张横屏参考图实现的结构化近似，不声称像素级复刻。当前只完成源码/CI 核验，没有实际手机截屏验收。

### 启动视频核验

- 用户原视频备份 SHA-256：`49b5f08215adf3809ec18f5e4d69c01b4a39c7ce8cd1e08418da49e9a8682826`；规格为 878×1920、60fps、约 3.344 秒。
- APK 内启动视频 SHA-256：`76dd6890de68461af76c693672b64ec791153ecfefe4467e7b257191e7594981`；同为 878×1920、60fps、约 3.343 秒。它是用户原视频的派生压缩版本，不是与原备份逐字节相同的 MP4 文件；抽帧视觉相似度检查得到 SSIM All=`0.998279`。因此应描述为使用了该视频内容的压缩派生版，不能说成二进制原文件原封不动嵌入。

### 安装包与校验

- Actions artifact：`XZ-Mode-7.3-Landscape-debug-APK`；ID `17447597848`；大小 34,693,832 bytes；有效期至 2027-01-04 14:48 UTC。
- APK 文件：`XZ-Mode-7.3-Landscape-debug.apk`；大小 32,238,850 bytes；SHA-256：`b278450f28493171bca8cb9726d18beebfcc18deafcc8566aedde0c814fcfc87`。
- Artifact ZIP SHA-256：`9a1d699a7073b05f7c127a2a09b410d1e5b778c2b5e503211842dc82abae259c`。
- 本地重新下载 artifact 后，再次校验 APK SHA-256；从 APK 解出的 `res/raw/xz_startup.mp4` SHA-256 与上述视频哈希一致。
- 修补后完整源码 ZIP SHA-256：`02e077c1d076dc0fd8aeaf7cb0f82b4d8fe1a99eb6899b17d28bfe0996643093`。

### 尚未完成的验收边界

- 目前已完成真实 CI、Kotlin 编译、单元测试、APK 组装、包名/版本核验、APK 内启动视频校验与 artifact 上传。
- **尚未在用户的 Android 17 实机上安装运行**，也未实测横屏 UI 比例、启动视频播放表现、游戏启动、视频应用无花屏或帧率/温度 A/B 数据。不得声称这些实机项目已经通过。
- 当前交付物是可安装的 debug APK；不是签名 release APK。


## 12.13 顶部导航、横屏启动视频和 AI 实验室重构（2026-12-22）

### 用户明确的新要求

- 横屏导航不再放左侧竖栏；把“游戏空间、性能、监控、工具、骁龙 7 Gen 3、AI 实验室”放在顶部横向导航条。
- 主页游戏图标列、搜索和游戏启动区域继续保留，但要根据横屏可用高度缩放，不能让下方卡片/标题被系统栏挤掉或裁切。
- 启动视频必须是用户提供的那段视频，横屏展示，不再使用竖版比例。
- 新增 AI 实验室；三角洲行动的 AI 方案先作为未来研究规划接入界面，明确标记未实现。
- 新增 AI 模拟帧率方案说明，但不能伪称能强制增加真实 FPS。

### 当前实现改动

- 横屏页从左侧 LandscapeDashNavigationRail 改为顶部 LandscapeTopNavigationBar；主页和其他页面共用该顶部导航条。
- 新增 DashTab.AiLab 与独立 AI 实验室页面。
- 主页使用屏幕可用高度断点 screenHeightDp < 430 选择 compact 布局，缩短顶部行、图标、功能卡和间距；功能卡标题保持单行并省略，主游戏卡保持可用高度。
- 视频播放器从错误的竖版 aspectRatio(878f / 1920f) 改为填充横屏播放器区域，系统状态栏和导航栏仅在启动视频展示期间隐藏，启动页结束后恢复。
- APK versionName 保持 7.3，versionCode 更新为 100075；applicationId 仍为 com.aistudio.hyperboost.mkvxyz。

### 用户启动视频的真实处理链

- 原始用户视频：878×1920，60fps，H.264 + AAC，时长约 3.344 秒，SHA-256：49b5f08215adf3809ec18f5e4d69c01b4a39c7ce8cd1e08418da49e9a8682826。
- 仓库上一版资源 76dd6890... 是该视频的压缩竖版派生文件；问题是当时只把竖版文件嵌入 APK，播放器还使用竖版比例。此前哈希通过不等于方向显示正确。
- 新转码规则：先裁掉原视频底部录屏导航区域，再顺时针旋转，缩放到 1920×878，保留 60fps，H.264 CRF 23 / AAC 96kbps。输出画面为横版，尺寸 1920×878；本地转码结果 SHA-256：9175916f7f9692137b0670fd046d53452e9928d92c134e108a57cd6c429127c8。
- 新版旧补丁脚本改成读取当前构建步骤导出的 XZ_STARTUP_VIDEO_SHA256，不再错误地把转码后文件强制比对为旧竖版哈希；工作流会对转码输入、输出、资源副本和 APK 内资源分别校验。
- 视频横版预览：见交付包 video/video-landscape-frame-v2.jpg。转码文件仍是用户视频内容的派生文件，不是原始 MP4 字节级原样拷贝。

### AI 实验室：当前只接入方案卡片

1. 三角洲行动：AI 实时听脚步、预测对方动向。未来研究方向是合规音频输入、声音事件识别与概率化方向提示；当前未实现，不采集游戏音频。
2. 三角洲行动：AI 实时接管。未来只考虑游戏明确开放接口并且规则允许的情况；当前没有自动输入/接管代码，不会控制游戏。
3. 三角洲行动：判断对方装备 / 武器。未来可研究对明确提供或允许分析的可见画面做视觉识别；不能推断被遮挡或未显示的信息；当前未接入模型。
4. AI 模拟帧率。当前只加入规划说明卡片，明确“未启用”。计划流程是：监测滚动平均 FPS、帧时间和 1% Low → 判断温控、CPU/GPU 负载、游戏限帧等瓶颈 → 仅为当前白名单前台游戏请求 Android 性能提示或系统支持的 Game Mode。

### AI 模拟帧率的技术边界

- 外部应用不能仅凭检测到 FPS 下降就给另一个游戏凭空补出渲染帧。
- Android 的性能提示 / Game Mode 只能请求系统在支持范围内调整调度或游戏配置，不等于设置任意 FPS，也不保证帧率超过游戏自己的限帧。
- 真正的帧生成/插帧需要游戏引擎、游戏官方 SDK、系统图形栈或 GPU 厂商驱动提供支持。没有相应接口时，XZ 只能监测、诊断和请求系统策略，不能保证强制拉高真实 FPS。
- 不会为了这个功能写 CPU/GPU 固定频率、关闭温控、全局 SurfaceFlinger/Vulkan 修改或全系统过度干预。

### 性能提升的真实结论

- 现有 7.3 中已实施的游戏专属措施包括：只针对白名单前台游戏申请 package Game Mode、受控 ART speed-profile 预编译、只对前台白名单游戏显示遥测；不再用全局强制频率或关闭温控来换取表面性能。
- 这些改变主要是提供受控的游戏级调度入口、减少全局改动副作用；ART 预编译主要影响应用启动/代码准备阶段，不等于游戏渲染 FPS 增加。
- 目前没有 Android 17 实机的同场景 A/B 结果，因此不能声称平均 FPS、1% Low、温度或耗电已经提升。需要安装后固定游戏版本、场景、分辨率、画质和时长，对比平均 FPS、1% Low、P95/P99 帧时间、卡顿率、温度与功耗。

### 本轮代码与构建状态（Run 完成前记录；最终结果见 12.14）

- 横屏基础补丁脚本经 gzip/base64 分片入库，AI 实验室 / 顶部导航补丁也已分片入库；主分支提交包含：a37239cb7eb1b77875a84019d7642409dd1b449b。
- 本地在 Run #94 成功构建源码基线上连续执行“横屏启动补丁 + 顶部导航/AI 实验室补丁”两次，均通过幂等检查；本地 ffprobe 确认嵌入资源为 1920×878，输出资源 SHA-256 与输入一致。
- 本地 Gradle 无法下载 Gradle 9.3.1，错误为 UnknownHostException: services.gradle.org；因此本地没有完成 Kotlin 编译。
- 本节记录时 GitHub Actions Run ID 50975771294 正处于 Gradle 阶段；该次构建后续已成功完成，最终测试、APK 和视频校验结果见本文件 12.14。
- Android 17 实机安装、顶部导航实际尺寸、启动视频完整播放、游戏启动与视频 App 花屏回归仍待用户设备验收。


## 12.14 顶部导航 / AI 实验室版 7.3 已通过 CI 构建（2026-12-22）

### 最终 CI

- 主分支源码提交：`a37239cb7eb1b77875a84019d7642409dd1b449b`。
- GitHub Actions Run ID：`50975771294`，结论：**success**。
- 构建记录：https://github.com/afengxian520-rgb/-PULSE-Chinese/actions/runs/50975771294
- Gradle：`BUILD SUCCESSFUL in 3m 7s`。
- `compileDebugKotlin`、`testDebugUnitTest`、`assembleDebug` 均通过。
- 横屏资源应用、启动视频解码/转码、资源写入、源码归档、APK 包身份校验、APK 内视频分辨率与 SHA 校验、artifact 上传均通过。
- applicationId=`com.aistudio.hyperboost.mkvxyz`；versionCode=`100075`；versionName=`7.3`。
- Artifact：`XZ-Mode-7.3-Landscape-debug-APK`；ID=`17511474507`；Artifact ZIP SHA-256=`d323ac9232ebf9550cd6d3e132512d8174091639b14af347f50a811696cdd080`。

### APK 与启动视频

- APK 文件：`XZ-Mode-7.3-Landscape-debug.apk`；大小 32,348,994 bytes；SHA-256：`86e0d412f759ac65885a0a084cd791cb986b39d62f85f412581a5b5a37f06e4b`。
- APK 内视频从 APK 抽取后本地复核：H.264 + AAC，1920×878，60fps，约 3.343 秒。
- 最终 APK 内启动视频 SHA-256：`79170f18a490cac7aceb0365dfbab1a7209c30008eee04f8f44398f24f696a85`；与 CI 计算值一致。
- 原始用户 MP4 为 878×1920 竖版内容；本版在构建时裁去原录屏底部导航区域、旋转为横向并转码成 1920×878。使用的是用户提供视频的内容派生版，不是字节级原始 MP4 原样嵌入。
- 当前安装包是 debug APK，不是签名 release 包。

### 本轮 UI / AI 实验室内容

- 左侧竖栏已从横屏布局移除；页面导航搬至顶部横向导航。
- 首页增加短屏 compact 布局，缩短顶部、快捷行和功能卡片，卡片标题单行省略；游戏展示区域占用剩余空间。
- AI 实验室加入三角洲行动三项未来方案卡片：AI 实时听脚步并预测动向、AI 实时接管、识别对方可见装备/武器。所有卡片明确标记暂未实现，不会采集音频、自动接管游戏或执行识别。
- AI 模拟帧率只接入方案说明卡片，标记未启用。真实实现必须先有前台白名单游戏帧时间采样、瓶颈诊断和系统支持的 package 性能提示；真正插帧还需要游戏/系统/GPU 驱动支持。不能从游戏外部凭空制造真实渲染帧。
- 本轮未改写全局 CPU/GPU 频率、温控、SurfaceFlinger/Vulkan 或后台进程限制机制。

### 尚待用户实机验收

- **目前仅证明 CI 构建、测试和 APK 内资源通过；尚未在用户 Android 17 手机上安装运行。**
- 顶部导航实际尺寸、主页是否完全不裁切、启动视频播放和系统栏恢复、游戏启动和视频应用无花屏仍需要真实设备验证。
- 本轮没有实测 FPS、1% Low、温度或功耗 A/B 数据，不能声称性能已经提升。


## 12.15 启动视频反向旋转与紧凑式横屏主页重设计（2026-12-22）

### 用户反馈与修正方向

- 用户指出上一版视频的旋转方向错误，且首页仍保留过多常驻导航与大尺寸功能卡，遮挡主内容。
- 本轮把常驻顶部导航从多项横向标签改成仅保留 XZ 标识、当前页面标题和右上角菜单按钮；页面入口在点击菜单后展开，不再常驻占据横向空间。
- 首页重新组织为：游戏图标选择条 + 紧凑搜索框 + 占据剩余主要空间的当前游戏启动主视觉 + 底部四个小型快捷操作（性能、游戏管理、监控、工具）。移除旧的三张大型功能卡。
- 搜索框由 Material OutlinedTextField 改为自绘紧凑 BasicTextField，避免默认最小高度造成小屏横屏裁切。
- 顶部导航和首页重设计由 patch_xz_compact_redesign.py 实施；脚本已在本地从 Run #94 原始源码连续应用两遍，确认幂等。

### 启动视频方向修复

- 原来 CI 采用 ffmpeg `transpose=1`（顺时针）；本轮改为 `transpose=2`（逆时针），即相对上一版反向旋转。
- 新滤镜保留裁掉原录屏底部 80px 的处理，再旋转、补边至 1920×878，保持 60fps、H.264 + AAC。
- 本地反向旋转预览文件：`/mnt/data/xz-redesign/landscape-final-preview.jpg`。画面方向与上一版不同，中心白色六边形由前一版下侧移动到本版上侧。
- 最新 CI 转码视频 SHA-256（本轮构建输入资源）为：`94a279dd7447e6b59362fbd4e88a3ed37b46c19a50d7bb73d516d462b0981c03`。此值是本轮 CI 生成文件的哈希，不等同于 APK 内哈希；最终 APK 还须在步骤 35 提取核对后记录。

### 版本与补丁

- versionName 保持 `7.3`，versionCode 更新为 `100076`；applicationId 不变。
- 第一次 UI 重设计编译失败原因：两个被替换函数重复保留/插入 `@Composable` 注解，Kotlin 报 “This annotation is not repeatable”。已从补丁模板移除重复注解，并在本地重新应用验证。
- 第二次构建的 gzip 错误原因：单个 base64 压缩补丁文件上传内容不完整，gzip CRC 检查失败。已拆分为 6 个有序分片；本地拼接结果与原文件逐字节相同，并通过 gzip -t CRC 检查。CI 改为拼接分片后再解码。
- 最新源码修正提交：`2fa0a29744e675b19386aabdc5b1fdf6fff34042`。
- 最新 GitHub Actions Run：`50979596007`，最终结论 **success**。步骤 31–36 全部成功。
- Gradle：`BUILD SUCCESSFUL in 3m 12s`；`compileDebugKotlin`、`testDebugUnitTest`、`assembleDebug` 均通过。
- CI 核验包名 `com.aistudio.hyperboost.mkvxyz`，versionCode `100076`，versionName `7.3`。
- Artifact ID：`17514397057`；Artifact ZIP SHA-256：`1d08454f2b0ac77a78bcc043d89877dda289f8f3aede9177dc8123d7466b8c47`。
- 下载并本地复核 APK：`XZ-Mode-7.3-Landscape-debug.apk`，32,357,250 bytes，SHA-256 `ac096c86d64f3d05345486e724a483cc2285421772c28ea7252a94ffdcd57347`。
- 从最终 APK 提取启动视频，本地复核 H.264，1920×878，60fps；SHA-256 `94a279dd7447e6b59362fbd4e88a3ed37b46c19a50d7bb73d516d462b0981c03`，与 CI 计算值一致。
- 构建地址：https://github.com/afengxian520-rgb/-PULSE-Chinese/actions/runs/50979596007

### 当前验收边界

- 已有 CI 日志证明本轮视频生成尺寸为 1920×878、60fps，视频资源/横屏主页补丁应用成功。
- 本轮 APK 已完成 Kotlin 编译、单元测试、包内视频提取校验和 artifact 上传；新版 versionCode 100076 已可交付。
- Android 17 实机上的首页完整度、菜单交互、视频播放方向和游戏启动仍须安装后验收。
- 性能方面本轮只改界面与启动视频，没有增加新的实际游戏 FPS 优化算法；仍无实机 A/B 证据证明 FPS 提升。

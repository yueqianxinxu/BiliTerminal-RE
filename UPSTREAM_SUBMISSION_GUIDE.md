# 向上游提交与 CI 使用守则

> 写给在这个 fork（`yueqianxinxu/BiliTerminal-RE`）里干活、以及准备向真正上游（`zisekongling/BiliTerminal-RE`）提 PR 的人和 AI 代理。
> 配套的 CI 配置在 `.github/workflows/`，已知失败基线在 `.github/ci-baselines/`。

## 0. 标准流程（先记这一条）

改代码 → 推到 fork 的**功能分支**（不要直推 `main`）→ 在 fork 内开 **PR（分支 → `main`）** → 等待全量 CI → 只允许「基线内旧失败」和「infra 环境提示」其余必须全绿 → 合并回 fork `main` → 再从 fork `main` 或原分支向上游提 PR。

## 1. 什么时候跑什么

| 动作 | 跑哪些 | 说明 |
| --- | --- | --- |
| push 到 fork `main` | `ci.yml` 7 项 + `device-compat.yml` 快速通道（仅 API 34 一台） | 轻量快速体检，不占满并发 |
| **PR（分支 → fork `main`）** | 全量：`ci.yml` + `device-compat.yml` 4 个 API + `watch-ui.yml` 7 分片 | **唯一推荐的自检入口** |
| 每周一 02:00（Asia/Shanghai） | 全量（对 fork `main`） | 防止长期不合入导致基线漂移 |
| Actions 页面手动触发 | 全量（可选分支） | PR 之外需要复跑时使用 |
| 向上游提 PR | 只跑上游自己的轻量 CI（2 项） | **不会跑本 fork 的 DASH/UI 全量**，所以必须先在本 fork 通过 |

免费账号 Actions 并发上限为 20 个 job；`watch-ui.yml` 一轮就占 9 个左右，**不要同时开多个 PR**，旧的 queued/running 运行请在 Actions 页面手动 Cancel。

## 2. 三条流水线各查什么

### `ci.yml`（每次 push / PR 都跑）

| 检查项 | 内容 |
| --- | --- |
| 快速校验与路径分流 | 纯 `.md` / `docs/**` 改动跳过重型 Gradle；`scripts/ci` 单元测试；markdownlint |
| 工作流静态检查 | actionlint（查 `.github/workflows` 结构/表达式） |
| 变更范围建议（仅提示） | `scripts/ci/regression.py --suggest`，不阻断 |
| 编译自检 | `verifyVersionConsistency` + Debug 双 flavor + AndroidTest 测试包 |
| JVM 单测（普通版 standard） | `testStandardDebugUnitTest` + 15 个关键回归用例强制核对 |
| JVM 单测（共存版 coexist） | `testCoexistDebugUnitTest` + 同样核对 |
| Release 冒烟（R8） | `assembleRelease`，验证 R8 / proguard / keep 链路 |

### `device-compat.yml`（DASH 与播放器设备契约）

- API 19（Android 4.4）/ 21（5.0）/ 28（9）跑：`DashOwnedPoolCloseTest`、`VodLoopbackRangeTest`、`PlayerAudioGatewayCompatTest`；
- API 34（14，Wear）额外跑 `DashFormatPlatformTest`（`@SdkSuppress(minSdkVersion=29)`）；
- 期望用例清单从 androidTest 源码的 `@Test` 方法解析，每个用例必须出现终态 `0`，整场必须带 `INSTRUMENTATION_CODE: -1`，跳过/未执行/超时都不算通过；
- push 时只跑 API 34 快速通道；PR、周定时、手动跑全量 4 个 API。

### `watch-ui.yml`（手表 UI 回归）

- 构建 Debug + AndroidTest APK，在 Wear API 34 模拟器上跑 7 个分片（圆屏 5、方屏 2），覆盖 15 档分辨率/DPI × 3 档字号（0.5× / 1× / 2×）；
- 新版短视频实验包单独构建并在 round / square 上验证；
- 覆盖门禁：脚本 38 条单测、`font_gate`（字号硬编码只防退化，基线 `0205995`）、`page_inventory --require-complete`、`fleet.py` 公共矩阵核对。

## 3. 结果怎么读

- **绿**：真通过。
- **红**：真实问题（编译错、单测挂、基线外的新断言失败），必须修。
- **warning + `infra`**：模拟器/安装/超时等环境问题，脚本已自动换全新模拟器重试 3 次；仍失败只记 `infra`，不判红，但也**不出具「全通过」结论**（不允许假绿）。
- **warning + 基线命中**：命中 `.github/ci-baselines/` 里的已知旧失败，不算本次引入，同样不出具「全通过」结论。
- **Gradle 构建阶段报 `Could not GET … status code 429/5xx` / 超时 / 连接重置**：属于外部仓库限流或网络问题，`.github/scripts/run-gradle.sh` 会自动退避重试最多 5 次（30s 起、带随机抖动，全部构建任务含短视频实验包都走它），重试成功则整项照常通过；**真实编译错误、单测失败不会重试**，立刻按原退出码判红。
- **灰 skipped**：该触发方式下不跑。
- 失败定位：Actions → 对应 run → **Summary**，里面直接有失败档位/字号/用例、断言第一行（例如 `DashOwnedPoolCloseTest#closing… [failure（断言失败）]：java.lang.AssertionError: …`）；编译/单测错误看对应 job 日志。

## 4. 已知失败基线（`.github/ci-baselines/`）

| 文件 | 当前条目 |
| --- | --- |
| `dash-known-failures.txt` | `VodLoopbackRangeTest#dashManifestServesBothMediaFilesWithoutForwardingOpenRanges`、`VodLoopbackRangeTest#muxedFullFileAndBothSeekFormsRemainByteExact`、`DashOwnedPoolCloseTest#closingDefaultSessionRetiresIdleKeepAliveSocket@34` |
| `watch-ui-known-failures.txt` | `round-233-160/large/WatchBarsTest#downloadBars`、`round-466-320/default/ShortVideoBarsTest#shortVideoExperimentalBars` |

纪律：

1. 基线**只豁免真实断言失败（`-1` / `-2`）**；未执行、被跳过、超时、环境异常都不算基线，照常判红。
2. **不允许把新增失败写进基线让它消失**。确需登记必须同时满足：有上游 issue 链接或现象记录、人工确认非本次引入、注释里写明日期与原因。
3. 上游修好后**及时删掉对应行**，CI 立刻恢复严格判定。
4. 改动涉及基线相关模块时，先删掉对应基线行再跑，确认真的修好而不是被基线放过。

## 5. 向上游提交守则

1. **先同步上游再动手**：fork `main` 先与 `zisekongling/BiliTerminal-RE` 的 `main` 同步（GitHub 页面 Sync fork，或 `git fetch upstream && git merge --ff-only upstream/main`），避免夹带无关历史。
2. **只通过 PR 提交上游**，不 force push 上游已有分支；一个 PR 只做一件事。
3. **PR 说明必须写**：现象与根因（附 issue 号，如 #911 / #889）、改动点、验证级别（L0 静态 / L1 设备可观测 / L2 人工验收，定义见 `docs/agents/testing.md`）、未验证项清单。真机画面、音频、手感、登录态写操作按仓库规定标 L2，不得含糊成「已测」。
4. **fork 内全量 CI 必须通过**：新增失败为 0。允许留下的只有基线内旧失败与 `infra` 环境提示，并在 PR 里如实说明。
5. **禁止为了让 CI 变绿而**：改松测试断言、删用例、加 `@Ignore`、放大超时、跳过/注释掉检查。确属测试期望过期（上游策略变更导致），单独开一个 PR 说明依据（对照哪次提交、旧断言为什么不再成立），不与功能修复混在一起。
6. **三类改动分开提**：产品代码、测试代码、CI 配置互不夹带；CI 配置 PR 里不出现产品代码改动，反之亦然。
7. **不提交** secrets、真实账号数据、私有路径、私密机型统计；凭据一律走仓库 Secrets。
8. **发版只打上游格式的 tag**：`YY.MM.DD` / `YY.MM.DD.N` / `YY.MM.DD-beta.N` / `YY.MM.DD-exp.N`；发版前必须跑过一次全量。
9. **审阅反馈**：直接在原分支追加提交，不新开 PR；合并后删除分支。
10. **文档类改动**遵守 markdownlint（`docs/agents/docs.md` 的范围与命令），版本号保持 `build.gradle` 与 `strings.xml` 一致。

## 6. 不要做的事

- 不要直接 push fork `main` 就当作「测过了」——那只走快速通道（`ci` + DASH API 34），不含全量 DASH 与手表 UI。
- 不要把 `infra`（模拟器/网络/超时）当成代码 bug 去改；重跑或看队列即可。
- 不要同时开很多 PR 把并发占满；也不要在免费账号上跑超大矩阵的重复触发。
- 不要在 CI 里用 `continue-on-error`、`|| true` 之类手段掩盖失败；唯一允许的放过通道就是第 4 节的基线文件。

## 7. 改动 CI 本身的规则

- 改 `.github/**` 后先看 actionlint 与 `ci.yml` 的「工作流静态检查」是否通过；
- 新增/删除检查项时，同步更新本文件第 1、2 节；
- 新增或删除基线条目时，同步更新本文件第 4 节的表格。

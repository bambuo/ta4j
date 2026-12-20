# 参与 ta4j 开发

ta4j 已运行多年，用户众多，使用场景各异。我们欢迎贡献，并优先考虑项目的长期可维护性。提交议题或拉取请求前，请先阅读以下说明。

## 基本原则

1. **公开 API 是对用户的承诺。** 在包之间移动类、重命名方法或以其他方式破坏二进制或源码兼容性，都会迫使下游用户重构代码。只有收益明显大于迁移成本时才接受不兼容变更，即使如此也要提供保留旧接口的弃用兼容层和迁移说明。
2. **特定场景的实现放在核心模块之外。** ta4j 应能适应多种应用场景。对使用方式有强烈偏好的功能组合，例如指标仪表板、定制报表格式、硬编码的经纪商行为，更适合放在独立模块或示例项目中。向核心模块贡献代码时请聚焦可复用的基本组件。
3. **优先补充有用的功能。** 欢迎新增指标、规则、序列化工具和文档。单纯移动文件等机械式重构或不影响行为的风格调整通常不会合并。
4. **用测试说明行为。** 修复缺陷或新增功能，都需要有针对性的测试来展示预期行为并防止回归。

- **创建或更新 PR 前，按变更范围运行检查。** 修改 Java、POM 或其他构建输入后，在 macOS、Linux、Git Bash 或 WSL 下运行 `scripts/run-full-build-quiet.sh`，在 Windows PowerShell 下运行 `scripts/run-full-build-quiet.ps1`，也可直接运行 `./mvnw -B clean license:format spotless:apply verify`。静默构建脚本会运行所有非演示测试，修复本地许可证头和格式问题，并保存完整日志。CI 使用 `--validate-only`，若仍需修复则检查失败。
- **修改脚本或 GitHub Actions 后**，运行 `scripts/run-script-checks.sh`。Windows 下使用 `scripts/run-full-build-quiet.ps1 --preflight-only`（优先使用 WSL，其次为 Git Bash）。此检查使用固定版本的 actionlint 和隔离的脚本测试夹具，不调用真实 Maven。常规 Maven 构建和仅涉及 Java 的 CI 不运行这套检查。仅涉及脚本或工作流的 CI 不运行 Maven。混合变更须通过两项检查。
- `Build and Verify` 始终是必需的汇总检查，涵盖选定的检查和实时发布冻结保护。`scripts/check_scope.py` 会检查已删除的文件和重命名前后的路径。范围未知或判断失败时不得静默放行。

- **在迭代过程中使用专注的本地质量循环：** `./mvnw -pl ta4j-core -am clean compile spotbugs:check`和 `./mvnw -pl ta4j-core -am test jacoco:report jacoco:check` 这些设置对于您正在修改的模块来说是有意为之的，要求非常严格；SpotBugs 循环在扫描之前会先编译模块输出，因此您可以一次调整一个工具，然后再重新运行整个验证命令。

- **在需要时修复格式和许可证头信息：** `./mvnw -B license:format spotless:apply`或 `mvn -B license:format spotless:apply` 首次参与交易的投资者几乎总是会遇到这种情况；在最终验证命令之前，请先本地运行格式化命令。

## 贡献清单

1. **使用 Java 25+ 和 Maven 3.9+** 构建过程在 Maven 验证期间强制执行这些版本。
2. **从问题开始** 对于任何非平凡的情况，都应使用它来确认与[Roadmap](https://ta4j.github.io/ta4j-wiki/Roadmap-and-Tasks.html)的匹配，并在开启新账户之前进行对齐。[Search existing issues](https://github.com/ta4j/ta4j/issues?q=is%3Aissue)在开启新账户之前使用。
3. **分支与分支** 从 `master`。
   ```bash
   git clone https://github.com/<you>/ta4j.git
   cd ta4j
   git checkout -b feature/your-topic
   ```
4. **实施+测试** 对于 Java/POM/build-input 的变更，在推送之前请使用支持的 Maven gate（仅脚本/动作的变更使用上述的 standalone gate）：
   ```bash
   scripts/run-full-build-quiet.sh
   # 或者直接运行Maven：
   ./mvnw -B clean license:format spotless:apply verify
   ```
   在 Windows PowerShell 下，使用 `scripts/run-full-build-quiet.ps1` 运行原生 Maven。只有脚本或工作流相关路径发生变化时才运行独立的脚本检查。其 `--preflight-only` 适配器优先使用 WSL，不可用时回退到 Git Bash。也可直接运行 `mvnw.cmd -B clean license:format spotless:apply verify`。请检查并提交格式和许可证头的修复。CI 会通过 Bash 入口使用 `--validate-only` 验证，遗漏修复会导致检查失败。
   在您添加、修复或更改功能时更新 `CHANGELOG.md`。
5. **打开 PR** 针对 `ta4j/master`。鼓励提交 PR 以获取早期反馈。优先选择[well-formed commit messages](http://tbaggery.com/2008/04/19/a-note-about-git-commit-messages.html)。

**可选：启用工作流检查钩子** - 如果您正在修改 GitHub Actions 工作流，请启用预推送钩子以尽早捕获语法错误：
```bash
git config core.hooksPath .githooks
```
然后安装 `actionlint`（例如 `brew install actionlint`）。该钩子会在推送之前自动检查 `.github/workflows/`下的任何修改过的文件。

## 贡献优先级

1. 优先处理以下路线图中的事项：[路线图](https://ta4j.github.io/ta4j-wiki/Roadmap-and-Tasks.html).
2. 添加性指标/分析指标/规则，这些不会改变现有的行为。
3. 测试覆盖率或文档改进。
4. 错误修复（较小的局部化修复更容易实现；较大的重构应该首先讨论）。
5. API 更改：仅在有明确的理由、弃用补丁以及迁移文档的情况下才进行。

## 编码预期

- 选择清晰性胜过巧妙性；编写的代码是你一年后想要调试的。
- 保持 PR 的范围。如果您发现不相关的问题，请提交单独的 PR 或发送单独的 PR。
- 每个新的公共类/方法都需要带有 `@since <version>`的 Javadoc。
- 将指标参数使用原始数据表示（例如，`int timeFrame`）。在内部使用 `series.numFactory()`将其转换为 `Num`。
- 不要全局缓存 `Num`实例——始终从相关工厂获取它们。

## 指标贡献

首先打开一个问题来讨论新的指标。每个指标都必须附带相应的测试：
- `src/main/java/org/ta4j/core/indicators/.../NewIndicator.java`
- `src/test/java/org/ta4j/core/indicators/.../NewIndicatorTest.java`

## 标记了测试工作流

常规的新闻发布和推送 CI 会跳过由 `ta4j.excludedTestTags`配置的测试标签。
从 GitHub Actions 中手动运行标记套件，或者本地执行：

- `xvfb-run ./mvnw -B test -Dgroups=integration -Dta4j.excludedTestTags=analysis-demo,benchmark,requires-cuda,requires-metal,requires-opencl,requires-display,requires-headless`
- `xvfb-run ./mvnw -B test -Dgroups=benchmark -Dta4j.excludedTestTags=requires-cuda,requires-metal,requires-opencl`
- `xvfb-run ./mvnw -B test -Dgroups=analysis-demo -Dta4j.excludedTestTags= -Dta4j.analysisDemoInstrument=coinbase:BTC-USD -Dta4j.analysisDemoOutputDir=target/analysis-demos/elliott-wave`

这些示例与 Linux GitHub 动作运行器相匹配。在 macOS 上，当本地显示能够满足 UI 依赖的测试时，可以使用 XQuartz 或在不使用 `xvfb-run` 的情况下运行 Maven 命令。在 Windows 上，可以使用 WSL2、CI 运行器或等效的 X 服务器。

专门的工作流如下：

- `Run Integration Tagged Tests` (`.github/workflows/test-tag-integration.yml`)
- `Run Benchmark Tagged Tests` (`.github/workflows/test-tag-benchmark.yml`)
- `Run Analysis Demo Tagged Tests` (`.github/workflows/test-tag-analysis-demo.yml`)
- `EW Snapshot Analysis` (`.github/workflows/elliott-wave-snapshot-analysis.yml`)

预定的运行是根据标签进行选择的。设置 `TA4J_TAGGED_TEST_<TAG>_SCHEDULE_ENABLED=true`、`TA4J_TAGGED_TEST_<TAG>_SCHEDULE_SLOT=daily`、`weekly`或 `monthly`。
未设置的变量会使计划中的运行被禁用，而手动工作流的调度则不受计划变量的影响。`EW Snapshot Analysis`工作流仅支持手动操作，运行在托管的 Ubuntu 系统上，可以接受 `instrument`、`exchange`和 `lookbackDays`输入，并上传实时 Elliott 宏快照报告、图表、情景展望 JSON 文件、缓存的提供者响应以及完整的演示日志。
长格式 BTC 锚定校准并非 JUnit 测试条。在需要多小时校准结果而不是实时监控快照时，请运行 `ElliottWaveAnchorCalibrationHarness`作为明确的示例任务。

`analysis-demo`标签用于生成分析报告的示例，每个带标签的测试或类中只能使用这个标签。
其工作流默认为 `coinbase:BTC-USD`，接受由提供商提供的手动输入，例如 `coinbase:ETH-USD`或 `coinbase:ETH/USD`，并上传生成的 JSON 文件、图表以及从 `target/analysis-demos/**`获取的提供商响应数据。
版本 1 仅支持 Coinbase 工具。对于计划内的分析-演示运行，`weekly`是预定的插槽；使用 `TA4J_TAGGED_TEST_ANALYSIS_DEMO_SCHEDULE_ENABLED=true`与 `TA4J_TAGGED_TEST_ANALYSIS_DEMO_SCHEDULE_SLOT=weekly`，并将 `TA4J_ANALYSIS_DEMO_INSTRUMENT`设置为覆盖计划中的工具。
`benchmark`标签用于需要选择参与者的性能测试方法。`requires-display`标签用于必须创建真实窗口的 Swing/AWT 测试，而 `requires-headless`标签则用于故意不执行显示行为的检查。

## API 生命周期与@since 政策

- 在每一个新引入的类和 API 成员中添加 `@since <version>`，使用不带 `-SNAPSHOT`的发布版本进行引入（例如 `0.22.4`，而不是 `0.22.4-SNAPSHOT`）。
- 这为折旧跟踪和生命周期自动化提供了一个可靠的参考点。
- 新 API 在发布后的接下来的 5 次小版本更新中可能会表现出波动率。
- 例如：在 `0.22.4` 中添加的 API 可能会因 `0.27.4`（包括该版本）而变得不兼容，或者被移除。
- 请将此窗口视为实验/测试版本，并避免涉及生产级的关键依赖项，除非您明确接受迁移风险。

## 分支模型

改进、新功能和修复问题应该被推送到主分支的[fork](https://help.github.com/articles/fork-a-repo/)版本中。 一旦完成，它们将在[pull request](https://help.github.com/articles/about-pull-requests/)期间与主分支合并。 GitHub 操作被配置为运行测试，验证许可证头文件和源代码格式。 在 PR 合并后，将部署一个新的 SNAPSHOT。

这个开发过程与[github flow](https://docs.github.com/en/get-started/quickstart/github-flow)类似。

* **只有主分支的内容才会成为发布内容。**
* **开发阶段使用主分支；临时发布候选分支在升级前会验证发布情况。开发分支并非强制性的。**

### 发布流程

对于维护者来说，发布流程完全通过 GitHub Actions 工作流自动化进行。该流程包括：

- **自动化发布调度**：AI 驱动的调度器分析变化并决定版本的升级（补丁/小版本/大版本）
- **双阶段发布工作流**：`prepare-release.yml`负责准备发布提交和 Pull 请求，`publish-release.yml`则负责标签管理和部署工作。
- **发布状态监控**：自动检查标签可达性、版本差异以及过期的版本发布请求。
- **GitHub 发布自动化**：自动创建带有产物和发布说明的 GitHub 版本。

有关发布过程的详细信息，请参见主仓库中的[RELEASE_PROCESS.md](../RELEASE_PROCESS.md)。

## 快速提示

- 在迭代 `BarSeries`时，使用 `series.getBeginIndex()`而不是 `0`。
- 请记住 `DecimalNum.min(...)`和 `DecimalNum.minus(...)`之间的区别。
- 如有疑问，请询问。尽早进行修正比在后期修改大型的版本提交要简单（且更快）。

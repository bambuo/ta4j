# ta4j 仓库根目录的 AGENTS 指南

本文件仅规定全仓库通用的要求。如果框架已经把本文件注入上下文，无需反复调用工具读取。

## 1）交付前检查（必须）

按改动范围选择验证方式。CI 通过 `scripts/check_scope.py` 采用同样的判断规则。

- 修改 Java、Maven POM、构建输入或参与编译的资源时，运行 `scripts/run-full-build-quiet.sh`（Windows 使用 `scripts/run-full-build-quiet.ps1`）。这些包装脚本只运行 Maven 检查。
- 修改脚本、GitHub Actions、包装脚本或工作流说明时，运行 `scripts/run-script-checks.sh`（Windows 适配命令为 `scripts/run-full-build-quiet.ps1 --preflight-only`）。这套独立检查会运行 actionlint 和隔离的脚本测试，并模拟开销较大的工具。
- 同时涉及两类改动时，两套检查都要运行。仅修改文档且不改变可执行工作流说明或脚本约定时，可以省略测试。
- 仅修改脚本或 Actions 时无需运行 Maven。常规 Maven 构建和只涉及 Java 的 CI 改动均不应运行脚本或 Actions 的测试夹具。

所有选中的检查都必须通过。请报告每项结果及其在 `.agents/logs/` 下的日志路径。运行 Maven 后还须报告 `Tests run / Failures / Errors / Skipped` 汇总，失败数和错误数必须均为零。迭代期间运行针对性测试，最终候选补丁完成后，对每套适用的检查各运行一次。

## 2）快速反馈（建议）

开发和调试时优先运行针对性测试，例如 `mvn -pl ta4j-core test -Dtest=...`。

## 3）测试失败处理（必须）

- 不得忽略构建或测试失败。
- 未经用户明确批准，不得跳过测试。

## 4）查找适用的 AGENTS 指南（必须）

编辑某个功能区域前，先查找并遵守所有适用的局部 `AGENTS.md`。

- 从当前仓库或工作区根目录运行 `bash scripts/agents_for_target.sh <file-or-class>`，按优先级列出目标路径适用的 `AGENTS.md`。
- 更深层、离目标更近的 `AGENTS.md` 优先于范围更广的指南。
- 只应用与改动路径相关的要求。
- 该工具仅用于查找按路径生效的 `AGENTS.md`。仍须独立遵守系统、开发者、用户及具体工作流的指令，包括个人的拉取请求流程要求。

## 5）流程与工作树

管理工作树生命周期、操作产品需求文档（PRD）或检查清单，以及修改 `scripts/AGENTS.md` 所辖目录内的脚本时，须先阅读该指南。仅阅读无关代码时无需加载。

## 特定任务的工程要求

实施 Java 改动、设计 API（包括只编写 PRD 或检查清单）、修改测试、优化测试运行时间或评审这些工作前，先阅读 [JAVA_REVIEW.md](JAVA_REVIEW.md)。其中规定了复用审查、逻辑整合、公开接口、局部变量类型和测试耗时管理要求。只有在纯文档工作不涉及设计、规定或评审 Java、API 或测试行为时，才可以省略阅读。上述纯文档改动的验证豁免不免除这些工程要求。

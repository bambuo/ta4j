# `ta4j/scripts` 的 AGENTS 指南

编辑辅助脚本，或从此目录编排工作树及流程命令时，请遵守本指南。

## 构建脚本约定

- `run-full-build-quiet.sh` 和 `run-full-build-quiet.ps1` 默认运行本地贡献者的 Maven 检查，对所有非演示标签执行会修改文件的 `clean license:format spotless:apply verify`。托管 CI 使用 `--validate-only` 执行不修改源文件的 `clean license:check spotless:check verify`。只有明确要运行指定的 Maven 目标时才使用 `--goals "goal..."`。常规和针对性的 Maven 调用均不运行脚本或 Actions 测试。`--preflight-only` 是独立脚本测试套件的兼容别名。
- `run-full-build-quiet.sh` 默认超时为 3 分钟，可用 `QUIET_BUILD_TIMEOUT_SECONDS` 覆盖。通过 `QUIET_BUILD_HEARTBEAT_SECONDS` 控制周期性的运行状态提示。
- `run-full-build-quiet.sh` 须保持精简输出。将完整日志写入 `.agents/logs/`，标准输出只转发 WARN 和 ERROR 级别的信息，最后输出构建总耗时、可用的测试汇总、已生成的 JaCoCo 覆盖率及日志路径。不要为每个步骤添加开始或成功提示。
- 保留对指定模块、测试标签及质量工具选项的 Maven 参数透传，例如 `scripts/run-full-build-quiet.sh -- -pl ta4j-core` 和 `scripts/run-full-build-quiet.sh --goals test -- -Dgroups=integration`。
- 为兼容 macOS，`mktemp` 模板须以 `XXXXXX` 结尾。
- 脚本和 Actions 测试通过独立的 `run-script-checks.sh` 并行运行。新增的 `scripts/tests/test_*.sh` 测试须相互隔离、结果可复现、操作范围限于临时目录，并能在 `BASH_ENV=/dev/null` 下安全运行。
- 若脚本测试只验证命令结构、输出解析或失败处理，应模拟 Maven、GitHub、网络调用及跨 Shell 启动等高开销操作。仅在实际发布、构建工作流或显式启用的冒烟测试中运行真实工具。

## 查找局部 AGENTS 指南

- `agents_for_target.sh` 应能从仓库根目录或工作区根目录运行。
- 接受类名、文件名或路径，按优先级打印从当前仓库或工作区根目录找到的匹配目标所适用的 `AGENTS.md`。
- 该工具只负责查找按路径生效的 `AGENTS.md`。代理仍须单独加载系统、开发者、用户及具体工作流的指令。

## 工作树与流程

- 复杂工作优先使用 `.agents/worktrees/` 下的专用工作树。
- 实施过程中持续更新 PRD 或检查清单，以便恢复工作时减少重复调查。
- 使用分支前缀 `feature/`、`bugfix/` 或 `refactor/`。

## 发布辅助脚本

- 将发布工作流的业务逻辑放在 `scripts/release/` 下的可复用脚本中，避免将大量逻辑复制到工作流 YAML。
- 新增发布辅助功能时，在 `scripts/tests/` 中补充测试，并确保 GitHub Actions 输出和产物经过清理，不含敏感信息。
- 发布辅助脚本应输出简洁的 `audit:` 日志行，并生成可通过 `actions/upload-artifact` 上传的结构化文件。

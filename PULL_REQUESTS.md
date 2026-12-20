# ta4j 拉取请求的专用规则

以下仓库级指令覆盖 ta4j 的用户级拉取请求默认设置。只对明确指定的 ID 应用对应指令，未指定范围的文字作为补充说明。

Override PR.RULE.PUSH_POLICY:

ta4j 是公开仓库。推送到上游已有的非默认分支无需询问，但首次推送新远程分支必须获得明确批准。任何向 `master` 或默认分支的推送也必须获得明确批准。

Extend PR.RULE.CHANGELOG_STYLE:

对于 ta4j 拉取请求，用户可见的行为改动、公开 API 改动、缺陷修复、构建或发布行为变化，以及影响用户或维护者工作流的文档改动，都须在 `CHANGELOG.md` 的 `Unreleased` 部分添加条目。只有纯测试改动、对用户和维护者均无可见行为变化的内部清理，或不改变文档所述行为和工作流预期的纯文档编辑可以省略。对于较大的改动，若有意省略变更日志，须在拉取请求说明或交接报告中解释原因。

Disable PDL.TASK.PR_MERGE:

完成条件为拉取请求已就绪且非草稿、本地验证通过、CI 结果可接受、最终复查无遗留问题、所有讨论均已解决，并明确交由人工合并。不得自动合入 `master`。

Override PDL.TASK.LINEAR_CLOSEOUT:

除非本次运行期间已由人工完成合并，否则将来源议题或文档移至“审核中”或“待合并”状态。只有拉取请求实际合并后才可标记为“已完成”。

Extend PDL.TASK.HANDOFF_REPORT:

交接时说明 ta4j 是公开仓库，拉取请求特意保持开放，供公众查看并由人工合并。最终交接前，除非用户明确要求保留，否则删除 `.agents/plans/` 下被 Git 忽略的临时 PRD 和检查清单。若有意保留，须在交接时说明路径和理由。

Require QAS.TASK.PR_HANDOFF:

创建 ta4j 拉取请求后，立即在评论中发送 `@coderabbitai full review`。首次评审不得用增量命令 `@coderabbitai review` 代替。只有 CodeRabbit 完成全面评审或明确报告无法评审后，才可进入最终交接。修复后若需在同一个拉取请求中再次评审，请使用 `@coderabbitai incremental review`，不得重复发送 `@coderabbitai full review`。

Override QAS.TASK.MERGE_POLICY:

改动 `master` 前必须留出人工查看的机会。自动化流程负责准备、验证、监控、根据反馈修复问题、解决讨论并交接已就绪的拉取请求。

Require QAS.TASK.FINAL_PR_SWEEP:

交接前，在线进行最后一次复查，检查顶层评论、需要处理的评审意见和未解决的评审讨论。

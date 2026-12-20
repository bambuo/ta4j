// 可信的默认分支控制器。从不加载 PR 代码或相关文件。
const STATUS = 'Build and Verify';
const PREFIX = 'Release freeze:';
const REF_PREFIX = 'refs/heads/release-freeze/';
const NOTICE = '<!-- ta4j:release-freeze-notice -->';

/** 仅对配置好的作者、标签和发布分支保留手动的 PR 豁免。 */
function trustedRelease(pr, authors) {
  return pr.head?.ref?.startsWith('release/') && authors.has(pr.user?.login?.toLowerCase()) &&
    pr.labels?.some(label => label.name === 'release');
}

/** 发现所有冻结状态，并刷新每个开放的 PR 头，以及测试合并的 SHA。 */
async function snapshot(github, context) {
  const { owner, repo } = context.repo;
  const base = context.payload.repository.default_branch;
  const authors = new Set((process.env.RELEASE_FREEZE_AUTHORS || 'TheCookieLab').split(',').map(x => x.trim().toLowerCase()));
  const refs = await github.paginate(github.rest.git.listMatchingRefs, { owner, repo, ref: 'heads/release-freeze/' });
  const locks = refs.filter(ref => ref.ref.startsWith(REF_PREFIX)).map(ref => ref.ref).sort();
  const listed = await github.paginate(github.rest.pulls.list, { owner, repo, state: 'open', base, per_page: 100 });
  // 每头部刷新并测试合并 SHA；列表响应可能会过时。
  const prs = [];
  for (const candidate of listed) {
    const { data: pr } = await github.rest.pulls.get({ owner, repo, pull_number: candidate.number });
    if (pr.state === 'open' && pr.base.ref === base) prs.push(pr);
  }
  const releases = prs.filter(pr => trustedRelease(pr, authors));
  return { base, locks, prs, releases, authors };
}

/** 自动冻结会阻止每一个 PR；手动发布的 PR 则保留其原有的豁免权。 */
function blocked(state, pr) {
  return state.locks.length > 0 || (state.releases.length > 0 && !trustedRelease(pr, state.authors));
}

/** GitHub 必需检查可能以分支头或测试合并提交的 SHA 为准。 */
function shas(pr) {
  return [...new Set([pr.head.sha, pr.merge_commit_sha].filter(Boolean))];
}

/** 比较发现快照时，不依赖于 API 的排序。 */
function key(state) {
  return JSON.stringify([state.locks, state.prs.map(pr => [pr.number, pr.head.sha, pr.merge_commit_sha, blocked(state, pr)]).sort()]);
}

/** 阅读最新的由控制器管理的叠加层，但不要解读不相关的 CI 状态。 */
async function previousStatus(github, context, sha) {
  const statuses = await github.paginate(github.rest.repos.listCommitStatusesForRef,
    { ...context.repo, ref: sha, per_page: 100 });
  return statuses.find(status => status.context === STATUS && status.description?.startsWith(PREFIX) &&
    status.creator?.login === 'github-actions[bot]');
}

/** 仅更新冻结提交状态平面；切勿替换实际的 CI CheckRun。 */
async function setStatus(github, context, sha, frozen) {
  const previous = await previousStatus(github, context, sha);
  const desired = frozen ? 'failure' : 'success';
  if ((!frozen && !previous) || previous?.state === desired) return previous;
  await github.rest.repos.createCommitStatus({ ...context.repo, sha, context: STATUS, state: desired,
    description: `${PREFIX} ${frozen ? 'active; merging is paused' : 'clear; actual CI must also pass'}`,
    target_url: `https://github.com/${context.repo.owner}/${context.repo.repo}/actions/runs/${context.runId}` });
  return { state: desired };
}

/** 保留现有的冻结通知；通知失败绝不会削弱状态执行的力度。 */
async function notices(github, context, state, core) {
  for (const pr of state.prs) {
    try {
      const comments = await github.paginate(github.rest.issues.listComments,
        { ...context.repo, issue_number: pr.number, per_page: 100 });
      const existing = comments.find(comment => comment.user?.type === 'Bot' && comment.body?.includes(NOTICE));
      const frozen = blocked(state, pr);
      const body = `${NOTICE}\nRelease freeze is active on ${state.base}. Merging is paused until the release is reconciled.\n` +
        [...state.locks.map(ref => `- ${ref}`), ...state.releases.map(item => `- Release PR #${item.number}`)].join('\n');
      if (!frozen && existing) await github.rest.issues.deleteComment({ ...context.repo, comment_id: existing.id });
      else if (frozen && existing && existing.body !== body) await github.rest.issues.updateComment({ ...context.repo, comment_id: existing.id, body });
      else if (frozen && !existing) await github.rest.issues.createComment({ ...context.repo, issue_number: pr.number, body });
    } catch (error) {
      core.warning(`Release notice for #${pr.number}: ${error.message}`);
    }
  }
}

/** 在保留成功测试通道的同时，恢复冻结失败的最终通道。 */
async function retryAggregate(github, context, state, core, overlays) {
  // 每个精确运行最多只能进行一次仅聚合的尝试。切勿重新运行 Maven 脚本作业。
  for (const pr of state.prs) {
    if (blocked(state, pr)) continue;
    const previous = overlays.get(pr.head.sha);
    if (previous?.state !== 'success') continue;
    const runs = await github.paginate(github.rest.actions.listWorkflowRuns,
      { ...context.repo, workflow_id: 'test.yml', event: 'pull_request', head_sha: pr.head.sha, per_page: 100 });
    const run = runs[0];
    if (!run || run.status !== 'completed' || run.run_attempt !== 1 || run.head_sha !== pr.head.sha) continue;
    if (!run.pull_requests?.some(item => item.number === pr.number && item.head.sha === pr.head.sha && item.base.sha === pr.base.sha)) continue;
    const jobs = await github.paginate(github.rest.actions.listJobsForWorkflowRun,
      { ...context.repo, run_id: run.id, filter: 'latest', per_page: 100 });
    const aggregate = jobs.find(job => job.name === STATUS);
    if (!aggregate || aggregate.conclusion !== 'failure' || !jobs.every(job => job.name === STATUS ||
        ['success', 'skipped', 'neutral'].includes(job.conclusion))) continue;
    try {
      // 重新运行的汇总还比较了原始范围输出与实时头部/底部/合并情况。
      await github.rest.actions.reRunJobForWorkflowRun({ ...context.repo, job_id: aggregate.id });
      core.info(`Requested one aggregate-only retry for #${pr.number}; successful test jobs are retained.`);
    } catch (error) {
      core.warning(`Aggregate retry for #${pr.number}: ${error.message}; rerun that gate manually.`);
    }
  }
}

/** 在调用方共用的短时并发组内核对并同步稳定的目标。 */
async function synchronize({ github, context, core, withNotices = false }) {
  // 所有调用者使用相同的短期并发组，包括获取/释放任务。
  for (let attempt = 0; attempt < 3; attempt++) {
    const before = await snapshot(github, context);
    const targets = new Map();
    for (const pr of before.prs) {
      // 多个公共许可证可以共享一个 SHA 值。任何被阻止的公共许可证必须获得豁免。
      for (const sha of shas(pr)) targets.set(sha, targets.get(sha) || blocked(before, pr));
    }
    const overlays = new Map();
    for (const [sha, frozen] of targets) overlays.set(sha, await setStatus(github, context, sha, frozen));
    const after = await snapshot(github, context);
    if (key(before) !== key(after)) continue;
    if (withNotices) await notices(github, context, after, core);
    await retryAggregate(github, context, after, core, overlays);
    core.info(`audit:release_freeze locks=${after.locks.length} releases=${after.releases.length} prs=${after.prs.length}`);
    return after;
  }
  throw new Error('Release freeze targets kept changing; refusing an incomplete merge barrier');
}

/** 在所需的聚合数据通过之前，拒绝接受已冻结或已更改的 PR。 */
async function assertMergeAllowed({ github, context }) {
  if (context.eventName !== 'pull_request') return;
  const state = await snapshot(github, context);
  const pr = state.prs.find(item => item.number === context.payload.pull_request.number);
  if (!pr || pr.head.sha !== process.env.TESTED_HEAD || pr.base.sha !== process.env.TESTED_BASE ||
      pr.merge_commit_sha !== process.env.TESTED_MERGE || blocked(state, pr)) {
    throw new Error('release-freeze: merging is paused or this PR head changed; retry the aggregate after reconciliation');
  }
}

module.exports = { synchronize, assertMergeAllowed, trustedRelease };

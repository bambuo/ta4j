#!/usr/bin/env bash
set -euo pipefail

# =============================================================================
# prepare-release.sh
#
# 责任：
#   - 验证工具
#   - 将“Unreleased”移动到标准的每个发布版本变更日志中。
#   - 更新README.md中的版本引用
#   - 生成独立的发布说明文件
#
# 它不提供以下功能：
#   - 没有Maven调用
#   - 不进行版本升级
#   - 无需标记
#   - 没有Git提交
#
# 使用：
#   scripts/prepare-release.sh <release-version>
#
# 输出：
#   release_version=<version>
#   release_notes_file=<file>
#
# =============================================================================

if [[ $# -ne 1 ]]; then
  echo "Usage: $0 <release-version>" >&2
  exit 1
fi

RELEASE_VERSION="$1"
RELEASE_NOTES_FILE="release/${RELEASE_VERSION}.md"

# -----------------------------------------------------------------------------
# 工具检查
# -----------------------------------------------------------------------------
for tool in git perl python3; do
  command -v "$tool" >/dev/null 2>&1 || {
    echo "Error: required tool '$tool' not found" >&2
    exit 1
  }
done

# -----------------------------------------------------------------------------
# 更新 CHANGELOG.md 文件
# -----------------------------------------------------------------------------
update_changelog() {
  local version="$1"
  local outfile="$2"

  python3 - "$version" "$outfile" <<'PY'
import datetime, sys, re
from pathlib import Path

version = sys.argv[1]
outfile = Path(sys.argv[2])

changelog = Path("CHANGELOG.md")
text = changelog.read_text()

today = datetime.date.today().strftime("%Y-%m-%d")
release_header = f"## {version} ({today})"

# 失败时采用关闭操作，而不是删除历史记录或覆盖存档。
if outfile.exists():
    sys.exit(f"Error: release notes already exist: {outfile}")
match = re.match(r"^##[ \t]+\[?Unreleased\]?[ \t]*\n", text)
if not match or re.search(r"^##[ \t]+", text[match.end():], re.MULTILINE):
    sys.exit("Error: CHANGELOG.md must contain only the Unreleased section")

unreleased_block = text[match.end():].strip()
if not unreleased_block or unreleased_block == "- _No changes yet._":
    unreleased_block = "_No notable changes recorded._"

outfile.parent.mkdir(exist_ok=True, parents=True)
outfile.write_text(f"{release_header}\n\n{unreleased_block}\n")
changelog.write_text("## Unreleased\n\n- _No changes yet._\n")

PY
}

# -----------------------------------------------------------------------------
# README哨兵验证
# -----------------------------------------------------------------------------
require_readme_sentinels() {
  if [[ ! -f README.md ]]; then
    echo "Error: README.md not found" >&2
    exit 1
  fi

  local missing=0
  local markers=(
    "TA4J_VERSION_BLOCK:core:stable:begin"
    "TA4J_VERSION_BLOCK:core:stable:end"
    "TA4J_VERSION_BLOCK:core:snapshot:begin"
    "TA4J_VERSION_BLOCK:core:snapshot:end"
    "TA4J_VERSION_BLOCK:examples:stable:begin"
    "TA4J_VERSION_BLOCK:examples:stable:end"
    "TA4J_VERSION_BLOCK:examples:snapshot:begin"
    "TA4J_VERSION_BLOCK:examples:snapshot:end"
  )

  for marker in "${markers[@]}"; do
    if ! grep -Eq "<!--[[:space:]]*${marker}[[:space:]]*-->" README.md; then
      echo "Error: missing README sentinel <!-- ${marker} -->" >&2
      missing=1
    fi
  done

  if [[ $missing -ne 0 ]]; then
    exit 1
  fi
  if ! grep -Fq '[![Release version](https://img.shields.io/github/v/release/ta4j/ta4j?display_name=tag&color=blue&label=Version)](https://github.com/ta4j/ta4j/releases/latest)' README.md; then
    echo "Error: missing release version badge" >&2
    exit 1
  fi
}

# -----------------------------------------------------------------------------
# 快照版本计算器
# -----------------------------------------------------------------------------
compute_snapshot_version() {
  local version="$1"
  python3 - "$version" <<'PY'
import re
import sys

version = sys.argv[1]
m = re.match(r"^(\d+)\.(\d+)\.(\d+)$", version)
if not m:
    print(f"Error: invalid release version '{version}' (expected major.minor.patch)", file=sys.stderr)
    sys.exit(1)

major, minor, patch = map(int, m.groups())
print(f"{major}.{minor}.{patch + 1}-SNAPSHOT")
PY
}

# -----------------------------------------------------------------------------
# 说明/版本参考更新器
# -----------------------------------------------------------------------------
update_readme() {
  local version="$1"
  local snapshot_version="$2"

  export VERSION="$version"
  export SNAPSHOT_VERSION="$snapshot_version"

  perl -0777 -i -pe '
    sub bump_version_tags {
      my ($block, $v) = @_;
      $block =~ s{(<version>)[^<]+(</version>)}{$1$v$2}g;
      return $block;
    }

    # 核心稳定
    s{
      (<!--\s*TA4J_VERSION_BLOCK:core:stable:begin\s*-->)
      (.*?)
      (<!--\s*TA4J_VERSION_BLOCK:core:stable:end\s*-->)
    }{$1 . bump_version_tags($2, $ENV{VERSION}) . $3}gsex;

    # 核心快照
    s{
      (<!--\s*TA4J_VERSION_BLOCK:core:snapshot:begin\s*-->)
      (.*?)
      (<!--\s*TA4J_VERSION_BLOCK:core:snapshot:end\s*-->)
    }{$1 . bump_version_tags($2, $ENV{SNAPSHOT_VERSION}) . $3}gsex;

    # 示例 稳定
    s{
      (<!--\s*TA4J_VERSION_BLOCK:examples:stable:begin\s*-->)
      (.*?)
      (<!--\s*TA4J_VERSION_BLOCK:examples:stable:end\s*-->)
    }{$1 . bump_version_tags($2, $ENV{VERSION}) . $3}gsex;

    # 示例快照
    s{
      (<!--\s*TA4J_VERSION_BLOCK:examples:snapshot:begin\s*-->)
      (.*?)
      (<!--\s*TA4J_VERSION_BLOCK:examples:snapshot:end\s*-->)
    }{$1 . bump_version_tags($2, $ENV{SNAPSHOT_VERSION}) . $3}gsex;
  ' README.md

  perl -0pi -e "s|Current version: \`[0-9]+\\.[0-9]+(\\.[0-9]+)?\`|Current version: \`${version}\`|g" README.md || true

  if ! grep -Fq "<version>${VERSION}</version>" README.md; then
    echo "Error: expected release version ${VERSION} to appear in README.md" >&2
    exit 1
  fi

  if ! grep -Fq "<version>${SNAPSHOT_VERSION}</version>" README.md; then
    echo "Error: expected snapshot version ${SNAPSHOT_VERSION} to appear in README.md" >&2
    exit 1
  fi

}


echo "Preparing release: $RELEASE_VERSION"

require_readme_sentinels
SNAPSHOT_VERSION="$(compute_snapshot_version "$RELEASE_VERSION")"
update_changelog "$RELEASE_VERSION" "$RELEASE_NOTES_FILE"
update_readme "$RELEASE_VERSION" "$SNAPSHOT_VERSION"

echo
echo "release_version=${RELEASE_VERSION}"
echo "release_notes_file=${RELEASE_NOTES_FILE}"

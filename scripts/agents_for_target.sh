#!/usr/bin/env sh
set -eu

target_glob="${1:-}"
if [ -z "$target_glob" ]; then
  echo "Usage: $(basename "$0") <target_filename_or_glob>" >&2
  exit 2
fi

workspace_root() {
  # 如果可用，优先使用git根目录
  if command -v git >/dev/null 2>&1; then
    root="$(git rev-parse --show-toplevel 2>/dev/null || true)"
    if [ -n "$root" ]; then
      echo "$root"
      return
    fi
  fi

  # 否则，继续寻找共同的项目指标
  d="$PWD"
  while [ "$d" != "/" ]; do
    if [ -d "$d/.git" ] || \
       [ -f "$d/pyproject.toml" ] || \
       [ -f "$d/package.json" ] || \
       [ -f "$d/pom.xml" ] || \
       [ -f "$d/build.gradle" ] || \
       [ -f "$d/go.mod" ] || \
       [ -f "$d/Cargo.toml" ]; then
      echo "$d"
      return
    fi
    d="$(dirname "$d")"
  done

  # 回退：当前目录
  echo "$PWD"
}

root="$(workspace_root)"

# 在根目录下查找匹配项，包括隐藏和被忽略的文件，这样即使在过滤过的目录中也能发现AGENTS候选文件。
if command -v rg >/dev/null 2>&1; then
  file_listing() {
    rg --files --no-ignore --hidden -g "$target_glob" "$root" 2>/dev/null
  }
else
  # 可移植的替代方案：BSD和GNU的find都支持-name和-path类型的glob匹配。
  # MSYS/Git Bash的find命令会输出反斜杠分隔符；请对其进行规范化处理，使AGENTS.md文件中的路径能够以标准的斜杠分隔方式显示。
  # 路径形式的目标（包含“/”符号）会保留包括递归全局表达式在内的rg路径输入约定（例如“**”）。
  file_listing() {
    case "$target_glob" in
      */*)
        if [ -f "$root/$target_glob" ]; then
          printf '%s\n' "$root/$target_glob"
          return
        fi
        local clean_glob="${target_glob#./}"
        case "$clean_glob" in
          *\*\*/*)
            local prefix="${clean_glob%%\*\*/*}"
            local suffix="${clean_glob#*\*\*/*}"
            prefix="${prefix%/}"
            if [ -n "$prefix" ]; then
              local p0="./$prefix/$suffix"
              local p1="./$prefix/*/$suffix"
              local p2="./$prefix/*/*/$suffix"
              local p3="./$prefix/*/*/*/$suffix"
              local p4="./$prefix/*/*/*/*/$suffix"
            else
              local p0="./$suffix"
              local p1="./*/$suffix"
              local p2="./*/*/$suffix"
              local p3="./*/*/*/$suffix"
              local p4="./*/*/*/*/$suffix"
            fi
            (
              cd "$root" || exit
              find . -type f \( -path "$p0" -o -path "$p1" -o -path "$p2" -o -path "$p3" -o -path "$p4" \) 2>/dev/null \
                | sed "s|^\./|$root/|" \
                | tr '\\' '/'
            )
            ;;
          *)
            local dir_prefix="${clean_glob%/*}"
            local base_name="${clean_glob##*/}"
            (
              cd "$root" || exit
              if [ -d "$dir_prefix" ] && case "$dir_prefix" in *\**|*\?*) false;; *) true;; esac; then
                find "$dir_prefix" -maxdepth 1 -type f -name "$base_name" 2>/dev/null \
                  | sed "s|^|$root/|" \
                  | tr '\\' '/'
              else
                find . -type f -path "./$clean_glob" 2>/dev/null \
                  | sed "s|^\./|$root/|" \
                  | tr '\\' '/'
              fi
            )
            ;;
        esac
        ;;
      *)
        find "$root" -type f -name "$target_glob" 2>/dev/null | tr '\\' '/'
        ;;
    esac
  }
fi

file_listing \
| while IFS= read -r file; do
    [ -z "$file" ] && continue
    dir="$(dirname "$file")"

    # 从目标的目录向上移动到工作区根目录
    while :; do
      agents="$dir/AGENTS.md"
      if [ -f "$agents" ]; then
        echo "$agents"
      fi

      [ "$dir" = "$root" ] && break
      parent="$(dirname "$dir")"
      [ "$parent" = "$dir" ] && break
      dir="$parent"
    done
  done \
| awk '!seen[$0]++'

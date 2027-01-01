#!/usr/bin/env bash
# 运行 Gradle，并把「外部仓库/网络失败」与「真实构建失败」区分开：
#   - 命中 429 / 5xx / 超时 / 连接重置等基础设施错误：最多重试 N 次（默认 5，可用 GRADLE_RETRY_ATTEMPTS 覆盖），
#     退避 30s 起、每次递增，并带随机抖动，避免多个并行 job 同时重试再次撞上限流窗口；
#   - 真实失败（编译错误、单测失败、断言失败）：立刻以原退出码结束，不重试、不掩盖。
# 用法：bash .github/scripts/run-gradle.sh <gradle 参数...>
set -uo pipefail

attempts="${GRADLE_RETRY_ATTEMPTS:-5}"
log="$(mktemp)"
cleanup() { rm -f "$log"; }
trap cleanup EXIT

# 外部依赖/网络/限流类错误（只用于判断「要不要重试」）
INFRA_RE="status code (408|429|5[0-9][0-9])|Could not (GET|HEAD|POST) 'https?://|Read timed out|Connect timed out|Connection timed out|Connection reset|Connection refused|Remote host terminated|Unexpected end of file from server|Temporary failure in name resolution|Network is unreachable|No route to host|SSLHandshakeException|handshake timed out|peer not authenticated"
# 明确是代码/测试本身的失败：哪怕输出里也夹带了网络字样，也直接判红不重试
REAL_RE="There were failing tests|FAILED tests|Compilation failed|^e: file://|^e: (Unresolved reference|Expecting|Cannot)|^error: "

# Gradle 自带的仓库层重试（HTTP 层的临时错误在解析依赖时先内部退避一次）
resolve_opts=(
  "-Dorg.gradle.internal.repository.max.retries=5"
  "-Dorg.gradle.internal.repository.initial.backoff=2000"
)

for attempt in $(seq 1 "$attempts"); do
  set +e
  ./gradlew "${resolve_opts[@]}" "$@" 2>&1 | tee "$log"
  rc=${PIPESTATUS[0]}
  set -e
  if [ "$rc" -eq 0 ]; then
    exit 0
  fi
  if grep -qE "$REAL_RE" "$log"; then
    echo "::warning::Gradle 返回真实失败（rc=${rc}）：编译/测试本身出错，不重试、不当作基础设施问题"
    exit "$rc"
  fi
  if grep -qiE "$INFRA_RE" "$log"; then
    if [ "$attempt" -lt "$attempts" ]; then
      # 退避 + 随机抖动（0-20s），避免多个 job 同一秒一起重试又撞上限流
      delay=$((attempt * 30 + RANDOM % 20))
      echo "::warning::Gradle 因外部仓库/网络失败（第 ${attempt}/${attempts} 次尝试，rc=${rc}），${delay} 秒后重试"
      sleep "$delay"
      continue
    fi
    echo "::warning::外部仓库/网络失败连续 ${attempts} 次（rc=${rc}），最后一次日志见上；这属于基础设施问题，不是代码错误"
  fi
  exit "$rc"
done

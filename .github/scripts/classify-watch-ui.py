#!/usr/bin/env python3
"""读手表 UI 分片产出的 profiles-*.json，按当前基线判断结论。

font_results / page_results 取值语义（与 scripts/watch-ui/fleet.py 一致）：
  0 通过；1 界面断言失败；2 环境异常/未完成/超时。

输出一行结论（供 workflow 捕获）：
  pass      全部通过
  baseline  只有已知基线失败（.github/ci-baselines/watch-ui-known-failures.txt 里的档位）
  infra     没有失败断言，但存在环境异常/未完成（应重试，不算代码红灯）
  assert    出现不在基线里的界面断言失败（真实红灯，不重试）
  unknown   没有任何结果文件（按基础设施问题处理）

基线键格式：profile/字号/ShortClassName#method，例如 round-233-160/large/WatchBarsTest#downloadBars。
"""
import argparse
import json
import pathlib
import sys


def load_baseline(path):
    if not path or not path.is_file():
        return set()
    keys = set()
    for line in path.read_text(encoding="utf-8").splitlines():
        line = line.strip()
        if line and not line.startswith("#"):
            keys.add(line)
    return keys


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("reports", nargs="?", default="reports/watch-ui")
    ap.add_argument("--baseline", type=pathlib.Path, default=None)
    args = ap.parse_args()

    baseline = load_baseline(args.baseline)
    root = pathlib.Path(args.reports)
    state_values = []  # (profile, font, case_or_None, state)
    for path in sorted(root.rglob("profiles-*.json")):
        try:
            data = json.loads(path.read_text(encoding="utf-8"))
        except (OSError, ValueError):
            continue
        if not isinstance(data, dict):
            continue
        for profile, row in data.items():
            if not isinstance(row, dict):
                continue
            fonts = row.get("font_results") or {}
            pages = row.get("page_results") or {}
            for font, state in fonts.items():
                if state == 0:
                    continue
                cases = [c for c, v in (pages.get(font) or {}).items() if v == state]
                if not cases:
                    state_values.append((profile, font, None, state))
                for case in cases:
                    state_values.append((profile, font, case, state))

    if not state_values:
        print("unknown")
        return 0

    def key_of(profile, font, case):
        return f"{profile}/{font}/{case.rsplit('.', 1)[-1]}" if case else None

    has_env = False
    has_new_assert = False
    has_baseline = False
    for profile, font, case, state in state_values:
        if state == 2:
            has_env = True
        elif state == 1:
            key = key_of(profile, font, case)
            if key and key in baseline:
                has_baseline = True
            else:
                has_new_assert = True
        else:
            has_env = True

    if has_new_assert:
        print("assert")
    elif has_env:
        print("infra")
    elif has_baseline:
        print("baseline")
    else:
        print("pass")
    return 0


if __name__ == "__main__":
    sys.exit(main())

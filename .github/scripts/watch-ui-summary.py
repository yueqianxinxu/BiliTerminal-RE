#!/usr/bin/env python3
"""列出各分片 profiles-*.json 里未通过的「配置档 / 系统字号 / 用例」，写进 Step Summary。

状态语义与 scripts/watch-ui/fleet.py 一致：0 通过；1 界面断言失败；2 环境异常/未完成。
传入 --baseline 时把已知基线失败标注为「基线已知（非本次引入）」，其余标注「新增失败」。
"""
import argparse
import json
import pathlib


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
    rows = []
    for path in sorted(root.rglob("profiles-*.json")):
        try:
            data = json.loads(path.read_text(encoding="utf-8"))
        except (OSError, ValueError):
            continue
        if not isinstance(data, dict):
            continue
        for profile, row in sorted(data.items()):
            if not isinstance(row, dict):
                continue
            fonts = row.get("font_results") or {}
            pages = row.get("page_results") or {}
            for font, state in sorted(fonts.items()):
                if state == 0:
                    continue
                cases = sorted(c for c, v in (pages.get(font) or {}).items() if v == state)
                if not cases:
                    cases = ["（无逐用例明细）"]
                for case in cases:
                    short = case.rsplit(".", 1)[-1]
                    if state == 2:
                        label = "环境异常/未完成（非界面断言）"
                    elif state == 1:
                        key = f"{profile}/{font}/{short}"
                        label = "基线已知失败（非本次引入）" if key in baseline else "**新增失败（界面断言）**"
                    else:
                        label = f"未知状态 {state}"
                    rows.append(f"- `{profile}` / 字号 `{font}` / {label} / `{short}`")
    print("\n".join(rows) if rows else "- 无失败明细")


if __name__ == "__main__":
    main()

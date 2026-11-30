#!/usr/bin/env python3
"""通过 GitHub Contents API 批量上传文件（本地 git push 不通时的兜底）。"""
import base64
import json
import os
import subprocess
import sys

REPO = "liuhuoc/MoonTV-Android"

FILES = [
    ("Cargo.toml", "perf: release profile 体积优先优化"),
    ("core/Cargo.toml", "perf: tokio 按需启用 feature"),
    ("core/src/api.rs", "feat: 内置原项目真实视频源，首次启动自动写入"),
    ("config.example.json", "docs: 示例配置替换为真实源列表"),
    ("android/app/build.gradle.kts", "build: 正式签名+ABI裁剪+资源收缩+移除无用依赖"),
    ("android/app/proguard-rules.pro", "build: 添加 JNA/UniFFI 混淆保护规则"),
    (".github/workflows/build-apk.yml", "ci: 单ABI构建+正式签名+体积优化"),
]

def gh_api(path, method="GET", payload=None):
    cmd = ["gh", "api", f"repos/{REPO}/contents/{path}"]
    if method != "GET":
        cmd += ["-X", method]
    if payload is not None:
        cmd += ["--input", payload]
    cmd += ["--jq", ".sha // .commit.sha // .message"]
    r = subprocess.run(cmd, capture_output=True, text=True)
    return r.stdout.strip(), r.returncode

def main():
    ok = 0
    for path, msg in FILES:
        sha, _ = gh_api(path)
        with open(path, "rb") as f:
            payload_data = {
                "message": msg,
                "content": base64.b64encode(f.read()).decode(),
            }
        if sha and len(sha) == 40 and not sha.startswith("{"):
            payload_data["sha"] = sha
        pfile = "/tmp/upload_payload.json"
        with open(pfile, "w") as f:
            json.dump(payload_data, f)
        result, code = gh_api(path, "PUT", pfile)
        status = "OK" if code == 0 and len(result) >= 7 and not result.startswith("{") else f"FAIL({result[:60]})"
        print(f"{status:20} {path}")
        if status == "OK":
            ok += 1
    print(f"\n{ok}/{len(FILES)} 上传成功")
    return 0 if ok == len(FILES) else 1

if __name__ == "__main__":
    sys.exit(main())

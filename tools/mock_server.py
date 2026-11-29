#!/usr/bin/env python3
"""本地模拟 CMS V10 源站，用于验证 Core 的解析/聚合/去重/健康度逻辑。"""

import json
import time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib.parse import urlparse, parse_qs

PORT = 18080
KEYWORD = "庆余年"

# 两个源有重叠条目，用来验证去重（标题有空格差异、年份相同）
SOURCE_A = {
    "code": 1,
    "list": [
        {
            "vod_id": 101,
            "vod_name": "庆余年 第二季",
            "vod_pic": "http://img/1.jpg",
            "vod_year": 2024,
            "vod_remarks": "更新至第12集",
            "type_name": "剧集",
            "vod_content": "<p>范闲继续冒险</p>",
            "vod_play_url": "第1集$http://a/1.m3u8#第2集$http://a/2.m3u8",
            "vod_play_from": "A线路",
        },
        {
            "vod_id": 102,
            "vod_name": "庆余年 第一季",
            "vod_pic": "http://img/2.jpg",
            "vod_year": 2019,
            "type_name": "剧集",
            "vod_play_url": "第1集$http://a/11.m3u8",
        },
        {"vod_name": "无ID的坏数据"},
    ],
}

SOURCE_B = {
    "code": 1,
    "list": [
        {
            "vod_id": "b201",
            "vod_name": "庆余年第二季",  # 空格不同，应被去重合并
            "vod_pic": "",
            "vod_year": "2024",
            "vod_remarks": "全36集",
            "vod_play_url": "正片$http://b/1.m3u8$$$第1集$http://b/backup.m3u8",
            "vod_play_from": "B线路$$$备用线路",
        },
        {
            "vod_id": "b202",
            "vod_name": "其他测试剧",
            "vod_year": 2023,
            "vod_play_url": "第1集$http://b/2.m3u8",
        },
    ],
}


class Handler(BaseHTTPRequestHandler):
    def log_message(self, *_):
        pass

    def do_GET(self):
        parsed = urlparse(self.path)
        params = parse_qs(parsed.query)
        action = params.get("ac", [""])[0]
        wd = params.get("wd", [""])[0]
        ids = params.get("ids", [""])[0]

        if "sourceb" in parsed.path:
            data = dict(SOURCE_B)
        else:
            data = dict(SOURCE_A)

        # 详情请求
        if action == "videolist" and ids:
            detail = next(
                (item for item in data["list"] if str(item.get("vod_id", "")) == ids),
                None,
            )
            data = {"code": 1, "list": [detail] if detail else []}
        elif not wd:
            data = {"code": 0, "msg": "缺少搜索词"}

        # 模拟 B 源偶尔慢一点
        if "sourceb" in parsed.path:
            time.sleep(0.15)

        body = json.dumps(data, ensure_ascii=False).encode("utf-8")
        self.send_response(200)
        self.send_header("Content-Type", "application/json; charset=utf-8")
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)


if __name__ == "__main__":
    print(f"Mock CMS V10 源站启动于 http://127.0.0.1:{PORT}", flush=True)
    print(f"  源A: http://127.0.0.1:{PORT}/sourcea/api.php/provide/vod", flush=True)
    print(f"  源B: http://127.0.0.1:{PORT}/sourceb/api.php/provide/vod", flush=True)
    ThreadingHTTPServer(("127.0.0.1", PORT), Handler).serve_forever()

#!/usr/bin/env sh
set -eu
cd "$(dirname "$0")"
PORT="${1:-8000}"
if ! command -v python3 >/dev/null 2>&1; then
  echo "[错误] 未找到 python3，请先安装 Python 3。"
  exit 1
fi
echo "正在启动本地静态网页（仅监听 127.0.0.1）..."
echo "浏览器访问: http://127.0.0.1:${PORT}/"
echo "当前版本路线 A 蓝牙尚未启用，课堂签到请使用教师端局域网网址。"
echo "按 Ctrl+C 停止服务。"
python3 -m http.server "${PORT}" --bind 127.0.0.1
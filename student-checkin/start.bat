@echo off
setlocal
cd /d "%~dp0"
set PORT=%1
if "%PORT%"=="" set PORT=8000
where python >nul 2>nul
if errorlevel 1 (
  echo [错误] 未找到 python，请先安装 Python 3 并加入 PATH。
  pause
  exit /b 1
)
echo 正在启动本地静态网页（仅监听 127.0.0.1）...
echo 浏览器访问: http://127.0.0.1:%PORT%/
echo 路线 A：在浏览器点击「连接教师蓝牙」，选择教师设备后输入学号与签到码（需 Chrome/Edge 且系统蓝牙已开启）。
echo 按 Ctrl+C 停止服务。
start "" "http://127.0.0.1:%PORT%/"
python -m http.server %PORT% --bind 127.0.0.1
endlocal
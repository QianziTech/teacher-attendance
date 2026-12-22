# 学生签到网页包（student-checkin）

本目录同时是：

1. 路线 B 局域网 Web 签到的学生页面源（App 通过 Gradle `assets.srcDirs` 直接打包本目录）；
2. 路线 A localhost + Web Bluetooth 网页包的基础（`bluetooth.js` 当前为占位）。

## 文件

- `index.html`：共用签到页面，局域网模式由教师端服务替换课程/班级/时间占位符。
- `style.css`：本地样式，无外部字体、无 CDN。
- `app.js`：表单校验与 `POST /api/checkin` 提交。
- `bluetooth.js`：路线 A Web Bluetooth 占位；localhost 模式显示预览提示。
- `start.bat` / `start.sh`：本机静态服务启动脚本，仅监听 `127.0.0.1`。

## 本地预览

- Windows：`start.bat 8000`
- macOS/Linux：`./start.sh 8000`

打开 `http://127.0.0.1:8000/` 可预览页面样式；当前不会执行蓝牙签到。路线 A 接通后将在 `bluetooth.js` 中实现设备过滤、GATT 连接、分片写入与结果轮询。

## 路线 B 使用

不需要运行本目录脚本。教师在 App「考勤」页开启「路线 B · 局域网 Web 签到」后，把卡片展示的网址发给学生即可。
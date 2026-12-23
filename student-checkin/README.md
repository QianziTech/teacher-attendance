# 学生签到网页包（student-checkin）

本目录同时是：

1. 路线 B 局域网 Web 签到的学生页面源（App 通过 Gradle `assets.srcDirs` 直接打包本目录）；
2. 路线 A localhost + Web Bluetooth 网页包（`bluetooth.js` + `app.js` 中的蓝牙模式）。

页面按访问方式自动选择模式：

| 访问方式 | 模式 | 说明 |
|---|---|---|
| `http://教师IP:端口/s/{32 位令牌}` | 路线 B | 表单经 `POST /api/checkin` 提交，不需要蓝牙 |
| `http://127.0.0.1:8000/`（本机回环） | 路线 A | 先连接教师蓝牙，再经 GATT 分帧提交 |

## 文件

- `index.html`：共用签到页面；路线 B 由教师端服务替换课程/班级/时间占位符，路线 A 由脚本改写为蓝牙模式。
- `style.css`：本地样式，无外部字体、无 CDN。
- `app.js`：模式判定、表单校验；路线 B 走 `POST /api/checkin`，路线 A 调用 `window.BleCheckIn`。
- `bluetooth.js`：路线 A Web Bluetooth 客户端（设备过滤、GATT 连接、读 SESSION、分帧写 CHECKIN、轮询 RESULT、断连）。
- `start.bat` / `start.sh`：本机静态服务启动脚本，仅监听 `127.0.0.1`。

## 路线 A 使用步骤

1. 教师在「考勤」页创建「仅 BLE」或「双入口（BLE + Web）」场次，并打开「路线 A · localhost + Web Bluetooth」开关。
2. 学生笔记本进入本目录，启动本机静态服务：
   - Windows：`start.bat 8000`
   - macOS / Linux：`./start.sh 8000`
3. 用 Chrome 或 Edge 打开 `http://127.0.0.1:8000/`，点击「连接教师蓝牙」，在系统弹窗中选择教师设备。
4. 连接成功后页面会显示“场次令牌已获取”，填写学号与教师展示的 6 位签到码，点击「通过蓝牙提交签到」。
5. 页面按帧协议分片写入（4 字节帧头 + 每帧最多 16 字节），随后轮询 RESULT 特征直到终态，显示真实结果后主动断开连接。

注意：

- 需要 `window.isSecureContext` 与 `navigator.bluetooth`；普通局域网 HTTP 地址不满足安全上下文，必须用回环地址。
- 蓝牙连接成功不等于签到成功；只有 RESULT 返回终态才代表业务结果，写入被拒绝（乱序、超时、上一条未完成）时页面会提示重新连接。
- 入口关闭、场次结束或教师端退到后台后，SESSION 读取会返回空值，页面提示入口已关闭。
- 浏览器或硬件不支持时，请改用教师提供的局域网网址（路线 B）或联系教师人工点名。

## 路线 B 使用

不需要运行本目录脚本。教师在 App「考勤」页开启「路线 B · 局域网 Web 签到」后，把卡片展示的网址发给学生即可。

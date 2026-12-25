# 教师考勤 App（V3 双路线）

面向高校 C++、少儿编程与 GESP 小班（10～30 人）的安卓教师考勤工具。教师端是唯一数据中心，学生端使用浏览器，不要求安装 App。

当前仓库已完成 **V3.0 P0 第一阶段**的 Phase 0～2、路线 B 局域网 Web 签到与路线 A（localhost + Web Bluetooth / BLE GATT），并完成 JVM 单元测试与 Android 模拟器端到端验证：

- 已完成：工程骨架与规范、传统考勤、教师端五页签、SQLite 数据层、统一业务层、路线 B 局域网 Web 签到、路线 A 蓝牙广播与 GATT 帧协议（含学生端 Web Bluetooth 客户端）、统计与 CSV 导出、场次签到结果只读详情页（概览、状态筛选、姓名/学号检索、与卡片共用导出）。
- 待验证：路线 A 的真机 BLE 外设模式与学生笔记本 Web Bluetooth 端到端、路线 B 的真实跨设备局域网与手机浏览器。
- 后续：P1（二维码、个人口令、修改日志、备份恢复）。

## 工程信息

- 语言：Java 17 编译器设置，最低运行 Android 5.0（API 21）
- 构建：Gradle 8.14 + Android Gradle Plugin 8.7.3
- SDK：compileSdk / targetSdk 35
- 包名：`com.qtzero.attendance`
- 界面：AndroidX AppCompat + Material Components + Fragment + RecyclerView
- 数据：SQLiteOpenHelper（数据库版本 3）
- HTTP：内置纯 Java `ServerSocket` 服务，无额外第三方依赖
- 蓝牙：Android BLE 外设模式（`BluetoothLeAdvertiser` + `BluetoothGattServer`），帧协议为纯 Java 实现；学生端使用浏览器 Web Bluetooth
- 学生网页：仓库根目录 `student-checkin/`，同时作为 App assets 来源

## 当前验证状态

| 验证项 | 状态 | 说明 |
|---|---|---|
| JVM 单元/集成测试 | 通过 | 14 个测试类共 91 项，0 失败；覆盖状态机、令牌、CSV、HTTP 解析、限流、真实 socket 服务与 30 并发签到、BLE 帧协议/重组/连接中枢/业务与 30 并发请求、场次结果筛选与检索 |
| Debug 构建 | 通过 | `:app:assembleDebug` 成功，APK 位于 `app/build/outputs/apk/debug/app-debug.apk` |
| 模拟器端到端（传统考勤 + 路线 B） | 通过 | Android 14（API 34）AVD `ch8test`，通过 `adb forward` 完成开课、建场次、Web 签到、人工请假、403/409、自动刷新、结束停服、统计与 SAF CSV 导出，无崩溃日志 |
| 模拟器端到端（路线 A） | 通过（服务端侧） | `emulator-5554`（API 37）验证广播启动、GATT 服务与三特征注册、开关启停、结束场次停服、模拟 BLE 签到落库、跨入口防重；未验证真实 GATT 客户端连接 |
| 模拟器端到端（场次结果页） | 通过 | `emulator-5556`（AVD `ch8test`，API 34）：进行中/已结束查看、状态筛选、学号检索、空态、结果页导出与卡片导出回归、键盘避让，无崩溃日志 |
| 真机 BLE + 笔记本 Web Bluetooth | 待验证 | 真机外设模式、浏览器连接与读写特征、RESULT 轮询与断连、并发与降级提示尚未验收 |
| 真实局域网/真机 | 待验证 | 未连接真机；跨设备局域网互通、AP 隔离、手机浏览器兼容性尚未验收 |

详细记录见 [测试与验收记录](docs/测试与验收记录.md)。模拟器验收截图：`docs/screenshots/`。

## 快速开始

### 1. 环境要求

- JDK 17 或更高版本（本机使用 `C:\Program Files\Java\jdk-21`）
- Android SDK Platform 35 与 Build-Tools 35.0.0
- Android 真机或模拟器（API 21+；路线 B 建议 API 24+）

创建不进入版本库的 `local.properties`：

```properties
sdk.dir=C\:\\Users\\你的用户名\\AppData\\Local\\Android\\Sdk
```

### 2. 构建与测试

```powershell
$env:JAVA_HOME = 'C:\Program Files\Java\jdk-21'
.\gradlew.bat :app:testDebugUnitTest :app:assembleDebug --offline --console=plain
```

依赖缓存已具备时可使用 `--offline`；首次在新环境构建请去掉 `--offline` 让 Gradle 下载依赖。Debug APK 位于：

```text
app/build/outputs/apk/debug/app-debug.apk
```

### 3. 教师端演示流程

1. 打开「设置」→「生成演示课程与 10 名学生」，自动创建演示课程和 10 名学生。
2. 打开「考勤」→ 选择课程、迟到判定分钟数（默认 10 分钟）、入口模式（仅局域网 Web / 双入口（BLE + Web）/ 仅 BLE / 仅人工点名），点击「创建场次」。
3. 路线 B：打开「路线 B · 局域网 Web 签到」开关；确认教师设备已连接 Wi-Fi 或热点后，把卡片上的网址和 6 位签到码展示给学生。
4. 路线 A：打开「路线 A · localhost + Web Bluetooth」开关，状态显示“广播中 · 已连接 N 台”；学生用笔记本 Chrome / Edge 打开本机 localhost 网页连接教师蓝牙后提交（详见 [路线 A 说明](docs/路线A蓝牙签到说明.md)）。
5. 学生提交后教师端名单每 2.5 秒自动刷新签到状态，也可人工修正、请假、撤销或解除锁定；两个入口共用同一份名单与签到码，跨入口重复提交返回“已完成签到”。
6. 点击「结束场次」，到「统计」查看场次与累计出勤；场次卡片可点「查看结果」进入只读结果页（概览、状态筛选、姓名/学号检索），场次卡片与结果页均可导出 UTF-8 CSV（带 BOM，可用 Excel 直接打开）。

### 4. 学生 localhost 网页包

`student-checkin/` 提供独立静态网页及启动脚本：

- Windows：双击 `start.bat`（默认 `http://127.0.0.1:8000/`，仅监听回环地址）
- macOS / Linux：`./start.sh`

该目录同时承担两个用途：路线 B 页面源（教师端 Web 服务直接下发）与路线 A 网页包（浏览器通过 Web Bluetooth 连接教师设备，需安全上下文与 Chrome / Edge）。局域网签到请直接使用教师端「路线 B」卡片展示的网址。

## 文档索引

- [项目文档 V3.0](docs/教师考勤APP项目文档-改3.docx)
- [工程规范](docs/工程规范.md)
- [架构与接口契约](docs/架构与接口契约.md)
- [路线 A 蓝牙签到说明](docs/路线A蓝牙签到说明.md)
- [路线 B 使用与接口说明](docs/路线B局域网签到说明.md)
- [测试与验收记录](docs/测试与验收记录.md)
- [实施进度](docs/实施进度.md)

## 已知边界

- 路线 A 的广播、GATT 服务与帧协议已实现并在模拟器验证服务端侧；真机 BLE 外设模式、学生笔记本 Web Bluetooth 端到端与并发仍待验证。
- 设置页「模拟 BLE 签到（走帧协议）」只跳过蓝牙硬件，不能替代真机验收。
- 路线 B 为受控课堂演示用的明文 HTTP，仅用于同一可互通局域网，禁止公网映射。
- 应用退到后台时会停止 Web 服务与蓝牙广播并使当前入口令牌失效，回到前台需重新开启；进程重启后会恢复进行中场次，但入口保持关闭。
- 模拟器与 JVM 测试不能替代真机 BLE 与真实跨设备局域网验收。
- P1 的二维码、个人随机口令、修改日志、备份恢复暂未实现；应用内 PIN 未实现；当前仅支持竖屏。
- V1/V2 旧库迁移仅预留兼容逻辑，仓库内无旧版工程可供完整迁移测试。
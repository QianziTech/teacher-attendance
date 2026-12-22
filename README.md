# 教师考勤 App（V3 双路线）

面向高校 C++、少儿编程与 GESP 小班（10～30 人）的安卓教师考勤工具。教师端是唯一数据中心，学生端使用浏览器，不要求安装 App。

当前仓库处于 **V3.0 P0 第一阶段**：

- 已完成：传统考勤、教师端五页签、SQLite 数据层、路线 B 局域网 Web 签到。
- 后续：路线 A（localhost + Web Bluetooth / BLE GATT）、P1（二维码、个人口令、修改日志、备份恢复）。

## 工程信息

- 语言：Java 17 编译器设置，最低运行 Android 5.0（API 21）
- 构建：Gradle 8.14 + Android Gradle Plugin 8.7.3
- SDK：compileSdk / targetSdk 35
- 包名：`com.qtzero.attendance`
- 界面：AndroidX AppCompat + Material Components + Fragment + RecyclerView
- 数据：SQLiteOpenHelper（数据库版本 3）
- HTTP：内置纯 Java `ServerSocket` 服务，无额外第三方依赖
- 学生网页：仓库根目录 `student-checkin/`，同时作为 App assets 来源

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
.\gradlew.bat :app:testDebugUnitTest :app:assembleDebug --offline
```

若本机没有离线缓存，去掉 `--offline` 让 Gradle 下载依赖。Debug APK 位于：

```text
app/build/outputs/apk/debug/app-debug.apk
```

### 3. 教师端演示流程

1. 打开「设置」→「生成演示课程与名单」，自动创建演示课程和 10 名学生。
2. 打开「考勤」→ 选择课程、迟到判定分钟数、入口模式「仅局域网 Web」，点击「创建场次」。
3. 打开「路线 B · 局域网 Web 签到」开关；确认教师设备已连接 Wi-Fi 或热点后，把卡片上的网址和 6 位签到码展示给学生。
4. 学生笔记本连接同一局域网，在浏览器访问该网址，输入学号和签到码提交。
5. 教师端在名单中查看状态，可人工修正、请假、撤销或解除锁定。
6. 点击「结束场次」，到「统计」查看场次与累计出勤，并导出 UTF-8 CSV。

### 4. 学生 localhost 网页包

`student-checkin/` 提供独立静态网页及启动脚本：

- Windows：双击 `start.bat`
- macOS / Linux：`./start.sh`

当前版本路线 A 的 BLE 连接尚未启用；该目录先承担路线 B 页面源与后续路线 A 网页包基础。局域网签到请直接使用教师端「路线 B」卡片展示的网址。

## 文档索引

- [项目文档 V3.0](docs/教师考勤APP项目文档-改3.docx)
- [工程规范](docs/工程规范.md)
- [架构与接口契约](docs/架构与接口契约.md)
- [路线 B 使用与接口说明](docs/路线B局域网签到说明.md)
- [测试与验收记录](docs/测试与验收记录.md)
- [实施进度](docs/实施进度.md)

## 已知边界

- 路线 A（BLE 广播、GATT 服务、Web Bluetooth、GATT 帧协议）尚未实现，界面保留占位卡片。
- 路线 B 为受控课堂演示用的明文 HTTP，仅用于同一可互通局域网，禁止公网映射。
- 应用退到后台时会停止 Web 服务并使当前入口令牌失效，回到前台需重新开启。
- 模拟器/单元测试不能替代真机 BLE 与真实跨设备局域网验收。
- P1 的二维码、个人随机口令、修改日志、备份恢复暂未实现。
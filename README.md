# 时光流（Event Flow）

一个给两个人用的私密记录 App：Android 原生客户端 + 腾讯云 CloudBase（Serverless）。
个人独立开发，已上线自用。当前版本 `0.5.8`（versionCode `14`）。

## 功能

- **双人空间**：邮箱验证码登录；一方创建空间生成邀请码，另一方输入邀请码加入。邀请码一次性使用、24 小时过期，一个空间最多两个人。
- **时间线**：发文字、选情绪（甜甜 / 想念 / 委屈）、可以带一张照片；支持编辑和删除自己的记录，点图片全屏查看。顶部会显示「那年今日」：往年同一天写过的记录，最多 3 条。
- **纪念日**：在一起、生日、倒计时、其他四种类型，日用日历选择，自动算「已经 N 天 / 还有 N 天」；生日支持「我 / TA」；满月、每 30 天、100 天、520 天、周年等里程碑都在本地按起始日推算，不额外存记录。另有桌面小组件和每天 9 点左右的本地提醒。
- **空间 · 我们的星空**：每天晚上可以点亮一颗星，每人每天一次；两个人都点了就算同框（同一天两颗星）。有月历、同框天数、连续同框、累计星星，以及 3 / 7 / 30 / 100 / 365 天同框里程碑。断签不清零。
- **纸片小人**：星空下面站两个 2D 小人，颜色按性别区分，身高按各自填写的身高缩放。两人同框时默认牵着手；点他们会依次做「抱一下 / 击个掌 / 摸摸头」，身高差不足 12cm 时不会触发摸头。纯 Compose Canvas 绘制，没有 3D 和骨骼动画。
- **悄悄话**：写一封带解锁时间的信，可以带一张图。没到时间或没拆开之前，服务端不会把正文和图片发给对方。拆封后才能看到内容；作者只能在对方拆封前删除。删除后记录不消失，对方那边只看到「已删除」占位。对方有新悄悄话时，右下角信封按钮上会挂一颗红心，点进去看过一次就消失。
- **我的**：改头像、名片背景（都先裁剪再上传）、对 TA 的称呼、小人性别和身高；打开或关闭通知提醒、查看用户协议与隐私政策、导出全部数据；支持系统深色模式。
- **离线可用**：断网时仍能查看本地已有数据，也可以新建记录草稿，会标成「待上传」，联网后重试同步。

## 技术栈

| 层 | 选型 |
| --- | --- |
| 客户端 | Kotlin 2.2、Jetpack Compose（Material 3）、单 Activity + `HorizontalPager`、ViewModel + StateFlow、Coroutines |
| 本地存储 | Room 2.8（当前数据库版本 7，带 6 段显式迁移）；会话令牌用 Android Keystore 的 AES-256-GCM 加密后存本地 |
| 网络与图片 | OkHttp 4.12、Coil 2.7（按 `record-photo:<fileId>` 做缓存键）、`ImageDecoder` 解码缩放 + JPEG 质量阶梯压缩 |
| 后台任务 | WorkManager（本地纪念日提醒）、前台每 60 秒自动刷新（只在界面可见时） |
| 后端 | 腾讯云 CloudBase：单个 Node.js 18 HTTP 云函数 `api`（约 1400 行）、NoSQL 文档数据库（8 个集合：`couples` / `members` / `invites` / `records` / `anniversaries` / `photos` / `whispers` / `checkins`）、云存储 COS（私有读） |
| 认证与安全 | CloudBase 邮箱验证码登录；云函数用 `/auth/v1/certs` 公钥验签 JWT，只认 `sub` 作为用户 ID；集合权限全部关闭，读写只走云函数 |
| 测试与工具 | JUnit 4（72 条 JVM 单测，覆盖日期、纪念日、里程碑、星空、小人规则、上传重试、帖子回应规则等纯逻辑）；Python 导出包校验/还原脚本 |

## 架构

```
Compose UI
   │  只观察状态，不直接请求网络
ViewModel (StateFlow)
   │
Repository
   │
Room（本地唯一数据源）
   │
SyncManager（唯一允许发业务 HTTP 请求的地方）
   │  HTTPS + Bearer access_token
CloudBase 网关 → 云函数 api（Node 18）
                   ├─ NoSQL 文档数据库（8 个集合）
                   ├─ 云存储 COS（私有读，限时签名 URL 下载）
                   └─ /auth/v1/certs 验签 JWT
```

几条固定规则：

- 页面全部读 Room，不同步等网络；联网后由同步层写入 Room，界面自动更新。
- 用户身份只取验签后的 JWT `sub`，不信任请求体或查询参数里自报的 uid。
- 云存储里的照片不经过云函数下载，客户端拿限时链接直连 COS（有效期不超过 2 小时）。
- 服务端 API Key 只放在云函数环境变量里，不进 APK、不进仓库。
- 接口统一返回 `{ "ok": true, "data": ... }` 或 `{ "ok": false, "code": "...", "message": "..." }`。

## 几个关键实现

### 离线与同步

- 新建记录先写 Room，状态为 `PENDING`，同步成功后改为 `SYNCED`；离线或失败时为 `FAILED`，界面显示「待上传」，不会假装已同步。
- 每条记录用客户端生成的 UUID 作为主键，重试同步不会产生重复数据。
- 修改、删除记录和拉取对方的新数据需要联网；刷新方式为下拉、切到对应页或前台每 60 秒自动刷新。

### 上传幂等与重试

- 每次上传生成一个 `uploadId`，服务端按它去重；超时重试复用同一个 `uploadId`，不会留下重复文件或重复记录。
- 同一台手机同时只上传一张照片（Mutex 串行）。
- 遇到超时、网络异常、HTTP 408 / 429 / 5xx 时最多尝试 4 次，间隔 0.8s → 1.6s → 3.2s，加 0–300ms 随机抖动；业务类 4xx 不重试。
- 重试期间按钮显示「网络拥挤，重试中…」，全部失败才提示「网络拥挤，请稍后重试」。

### 图片压缩与缓存

- 压缩分两步：解码时把最长边缩到 1280px（`ImageDecoder` 自动处理 EXIF 方向），然后从 JPEG 质量 85 开始逐档降到 25，目标不超过 1MB；服务端上限保持 2MB，兼容旧版本。
- 照片限时链接每次刷新都会变，所以 Coil 的内存和磁盘缓存键统一用 `record-photo:<fileId>`，不用签名 URL；刷新链接不会清掉已显示的图片；退出登录统一清缓存。

### 悄悄话的隐私规则

- 未拆封的悄悄话，服务端对收件人只返回 `locked=true`、空正文、空图片字段，本地数据库也不存。
- 拆封接口会检查：调用者必须是收件人、已到解锁时间、记录未被删除；拆封时写入 `openedAt`。
- 删除只允许作者本人在对方拆封前操作；对方已经拆阅后删除会返回 409 `WHISPER_OPENED`。删除采用留痕方式：作者还能看到内容和「已删除」，对方只看到占位。
- 信封红心不只看拆没拆：点进悄悄话列表看过一次就消失，已看过的 id 记在本地；之后有新的来信会重新出现。

### 导出与校验

「我的」页可以导出完整压缩包，包含 `data.json`、`manifest.json`、原图和 `schemaVersion`（当前为 7）。仓库提供了校验脚本：

```bash
python tools/verify_export_package.py <导出的.zip>
# 还可以还原成方便查看的目录和 SQLite：
python tools/verify_export_package.py <导出的.zip> --restore-dir ./restored
```

脚本会检查：版本号、文件清单与 SHA-256、各集合数量和引用关系、照片与记录对应、是否误带凭据字段、未拆封悄悄话是否泄漏正文等。

### 测试与发布

- 日期计算、纪念日规则、里程碑、星空排布、小人动作规则、上传重试等纯逻辑都在 `domain/` 下，并有对应 JUnit 测试：`./gradlew :app:testDebugUnitTest`（72 条）。
- 发布包用固定 keystore 签名，签名配置从 `local.properties` 读取，keystore 文件和密码不进仓库；每次发版递增 `versionCode`，老用户可以直接覆盖安装，登录状态和数据都保留。
- 每次功能改动都在两台真机上安装验收，再提交 Git。

## 目录结构

```
Event_Flow/
├─ app/                                  Android 客户端
│  └─ src/main/java/com/eventflow/couple/
│     ├─ data/                           API 客户端、认证、会话、图片压缩、Room 定义
│     ├─ domain/                         纯逻辑：日期、里程碑、星空、小人、上传重试等
│     ├─ sync/                           同步、导出、提醒任务
│     ├─ ui/                             各页面与组件（Compose）
│     └─ widget/                         桌面小组件
├─ cloudfunctions/api/index.js           CloudBase 云函数（全部 /api/* 接口）
├─ tools/verify_export_package.py        导出包校验 / 还原脚本
├─ cloudbaserc.json                      云函数部署配置
├─ AGENTS.md                             项目约定与硬性禁止事项
└─ 开发方案.md                            设计取舍、版本迭代和验收记录
```

## 本地构建

环境要求：JDK 17、Android SDK（compileSdk 36，minSdk 26）、Node.js 18+（只跑云函数时需要）。

1. 在 `local.properties` 里配置 `sdk.dir` 指向本机 Android SDK。只有打正式 release 包时才需要额外配置签名：

   ```properties
   ef.storeFile=/path/to/your-release.keystore
   ef.storePassword=...
   ef.keyAlias=...
   ef.keyPassword=...
   ```

2. 构建调试包、运行单测：

   ```bash
   ./gradlew :app:assembleDebug
   ./gradlew :app:testDebugUnitTest
   ```

3. 打正式包（配置了签名后）：

   ```bash
   ./gradlew :app:assembleRelease
   ```

4. 后端：当前 `ApiConfig.kt` 里的环境 ID、两个域名和客户端 publishable key 指向作者自己的 CloudBase 环境。如果换到自己的环境，需要同时修改 `ApiConfig.kt`、`cloudbaserc.json`，在 CloudBase 控制台开启邮箱验证码登录、创建上面 8 个集合并关闭集合权限、给云函数配置环境变量 `TCB_ENV` 和 `CLOUDBASE_APIKEY`（服务端密钥，绝不能写进客户端），再绑定业务网关路由 `/api/*` 到函数 `api`。云函数首次部署前在 `cloudfunctions/api` 目录执行 `npm install`。

## 版本记录

- 当前 `0.5.8` / versionCode 14：时间线浏览密度优化——底部记录栏默认收起只留向上箭头把手（点开点收、发送成功自动折叠）、卡片与输入框瘦身、评论只露最新 1 条、表情入口只留按钮去长按；上一版为时间线帖子轻回应（12 个表情 + 50 字评论）。
- 更早的版本（从 0.2.0 到 0.5.5）和每次验收记录见 [`开发方案.md`](开发方案.md)。
- 项目约定和不能违反的规则见 [`AGENTS.md`](AGENTS.md)。

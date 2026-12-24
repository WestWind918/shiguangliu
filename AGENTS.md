# AGENTS.md — 时光流（Event Flow）项目规则（软约束）

本文件约束后续所有参与编码的 AI 工具/助手。软约束：遇到问题可以改，但改动前先告知用户，并同步更新 `开发方案.md`。与 `开发方案.md` 冲突时以方案为准，先提出再动手。

## 项目事实

- 应用名「时光流」，包名 `com.eventflow.couple`（定死）。
- 原生 Android：Kotlin + Jetpack Compose + Room。
- 后端：CloudBase 环境 `eventflow-d8gyq9t96eed07776`（个人版，ap-shanghai，2027-01-15 到期）。
- 数据库：**NoSQL 文档型数据库**（不是 MySQL，不是 PostgreSQL；无 RLS / PostgREST）。
- 认证域名：`https://eventflow-d8gyq9t96eed07776.api.tcloudbasegateway.com`
  - `/auth/v1/*`：CloudBase 平台邮箱验证码登录（verification → verification/verify → signup → certs）
  - 客户端只带 publishable key；验证码由平台生成并发送，自建云函数不参与发码
- 业务域名：`https://eventflow-d8gyq9t96eed07776-1561220949.ap-shanghai.app.tcloudbase.com`
  - `/api/*` → 网关路由 → 单个 HTTP 云函数 `api`（Node 18，端口 9000），带 `Authorization: Bearer <access_token>`
  - 两个域名不可混用：认证域名下的 `/api/*` 只认管理员凭证，普通 user token 会被拒
- 云存储 bucket：`6576-eventflow-d8gyq9t96eed07776-1561220949`，服务端域名 `eventflow-d8gyq9t96eed07776.storage.tcloudbase.com`。

## 硬性禁止

- 不引入 LeanCloud，不引入 CloudBase Android SDK；客户端纯 HTTPS（OkHttp/Ktor）。
- 不调用平台 `/v1/functions/{name}` 路径；客户端不直连数据库、不直传管理员凭证。
- 集合权限保持「无权限」，一切读写经云函数 `api`。
- 服务端 API Key（`CLOUDBASE_APIKEY`）只放云函数环境变量；不进 APK、不进 Git、不进日志、不进响应。
- 不信任请求体/查询参数里自报的 uid；uid 只从验签后的 JWT `sub` 取。
- 不返回、不打印 `x-cloudbase-context`、请求头全集、`process.env`；不做回显调试接口。
- 签名 keystore 与密码不进 Git。

## 架构分层

- 固定链路：`UI → ViewModel → Repository → Room`。Room 是本地唯一事实来源；UI 只观察 Room，不直接调 HTTP 或 DAO。
- 首页（M8/M9）为底部三 Tab「时间线 / 纪念日 / 我的」+ `HorizontalPager` 并列滑动，不得再改回二级页/返回按钮；纪念日页顶部主卡与桌面小组件都只读 Room 派生数据；时间线作者标识用 `MemberAvatar`（fileId 作 Coil 缓存键）+ 称呼（本人「我」，对方显示 `session.partnerNickname`，空则「TA」），未设置头像用暖色爱心兜底。
- HomeScreen 的 Scaffold 必须 `contentWindowInsets = WindowInsets(0)`（页头自己做 `statusBarsPadding`，否则顶部双倍状态栏空白）；纪念日新增表单默认收起（`AnniversaryUiState.formOpen=false`），由「＋ 新增纪念日」按钮展开；时间线情绪标签固定 `甜甜/想念/委屈` 三个。
- 「我的」页（v2.6）：名片封面占上半屏并顶到状态栏（无页头标题/介绍文字），封面左下放 76dp `MemberAvatar` +「我」，「点头像或背景，换一张」仅在头像或背景缺失或上传中显示；头像/名片背景选图后必须先走 `ImageCropDialog` 裁剪（头像 1:1、背景按上半屏比例）再上传，不得直接传原图；悄悄话入口是第三栏右下角 56dp 圆形悬浮信封（`ic_mail`），有对方写来、尚未点进看过的悄悄话时在信封右上角挂 20dp 红色爱心角标（`ic_heart`），不显示数字、不新增整行卡片；**点进悄悄话查看一次后红心即消失（不必等拆封）**——已看过的来信 id 存在本地 `UiPrefs.seenWhisperIds`（点悬浮信封时把当前所有来信 id 记入），新来信 id 未看过仍会重新出红心。
- 桌面小组件只读 `widget/WidgetSnapshotStore` 的 SharedPreferences 快照（ViewModel 在数据变化时写入），不联网、不直接打开 Room。
- 同步层独立（WorkManager + 手动下拉刷新），是唯一允许发业务 HTTP 请求的模块；Repository 不做「有时本地、有时远端」的分支。
- 接口统一返回 `{ "ok": true, "data": ... }` 或 `{ "ok": false, "code": "...", "message": "..." }`。

## 离线口径（冻结）

- 在线写入；离线只允许查看 Room 已有数据 + **新建**草稿（`syncState = PENDING / FAILED`，界面显示「待上传」，不假装已同步）；联网后按客户端 UUID 幂等重试。
- 不做完整离线双向同步引擎：不做后台自动合并、不做版本冲突解决、不做离线改/删生效、不做墓碑长期保留策略。
- 修改/删除记录、拉取对方更新需要联网（手动下拉刷新）。
- 需要改变此口径时，先停下询问用户；`syncState` 字段保留 `LOCAL_ONLY / PENDING / SYNCED / FAILED`。

## 数据模型（仅这 8 个集合）

`couples` / `members` / `invites` / `records` / `anniversaries` / `whispers` / `checkins` / `comments`。

- 时间存 UTC 毫秒；`_id` 为客户端 UUID（records/anniversaries）或服务端生成；软删除 `deleted: true` + `deletedAt`。
- `records`、`anniversaries` 追加式、只允许作者本人改删（服务端校验 `authorUid/ownerUid == 当前 uid`），另一方只读；纪念日创建者拥有。
- 邀请码：服务端生成 ≥8 位随机码，只存 SHA-256 哈希，不存明文；24 小时过期，一次性核销，成员上限 2。
- 一个 uid 只能属于一个情侣空间。新增集合/字段前先问用户并同步更新方案。
- `anniversaries.kind`（M8，`TOGETHER/BIRTHDAY/COUNTDOWN/OTHER`，旧数据默认 `OTHER`）：`TOGETHER`（在一起起始日）每空间仅 1 条（服务端 409 `TOGETHER_EXISTS`）；`repeatYearly` 由服务端按 kind 归一化（在一起/生日按年，倒计时一次性）；`birthdayFor`（v2.7，`SELF/PARTNER`，仅生日有意义，旧数据默认 `PARTNER`）**相对创建者 `ownerUid`** 标明是谁的生日：新增表单选「我 / 对 TA 的称呼（空则 TA）」，展示与提醒必须用 `BirthdayFor.isSubjectSelf(birthdayFor, ownerUid, viewerUid)` 换算成观看者视角；卡片头部胶囊显示换算后的「我」或 `session.partnerNickname`（空则「TA」）；未到当天时文案必须用将来语气（`MilestoneMath.birthdayOrdinalNote`：「这将是…」），当天才说「今天是…」。里程碑（满月/每 30 天/100 天/520 天/周年）与「第 N 个生日」全部由起始日客户端本地推导，**不得落库成额外记录**；日期类逻辑放 `domain/` 纯函数并补 JUnit。
- M9 资料：`members` 加 `avatarFileId / backgroundFileId / partnerNickname`；只能通过 `POST /api/profile` 改自己的文档；头像/背景 fileId 必须在当前空间 `photos` 中；`partnerNickname`（我对对方的称呼，≤16 字）只返回给本人（bootstrap 的 `myPartnerNickname`），**不得返回给另一方、不得写进导出**。
- v4.3 纸片小人形象：`members` 增 `gender`（`M`/`F`/`''` 中性）与 `heightCm`（0=默认 170，或 140..210），仅本人可经 `POST /api/profile` 修改；bootstrap 的 members 带出、导出 schema 7 的 members 也带出（`verify_export_package.py` 同步）。Room v7（`member_profiles` 加两列）。「我的」页「我的小人形象」弹窗改这两项；形象是个人资料不是空间数据。
- 纸片小人规则全在 `domain/CoupleFigure`（身高 0/非法回退 170、夹紧 140..210；`heightScale` 只做整体等比缩放不得拉伸宽度；摸头需身高差 ≥12cm 否则由 `nextAction` 跳过换击掌）；点击动作循环只允许 HUG → HIGH_FIVE → HEAD_PAT →（可摸头）/ HUG（`CoupleFigure.nextAction`），**HOLD（牵着手）只作为同框默认姿态，不能再作为点击动作或文案出现**；提示胶囊固定「点点我们」。`ui/CoupleStage.kt` 是低精度 2D 平涂拼贴（头/裙/上衣/腿/鞋/双臂/发型简单图形，禁止引入骨骼绑定或 3D），男生雾蓝、女生暖珊瑚+长发+A 字裙、中性米杏；「我」固定站左朝右、TA 站右朝左；点击只在站位区（夜空高度 45%..84%）触发，动作是一次性补间（约 0.42s 进 / 停 1.5s / 0.38s 回）播完回默认状态，不做常驻循环；星星带为 0.17..0.55、夜空占屏高 70%，下方留给小人。
- 小人默认姿态（v4.3.2）：`CoupleStage(holdingHands = summary.todayBoth)` 经 `holdAmount`（480ms 插值）决定默认间距（0.205 → 0.172）与默认手势（垂手 → 牵手）；所有动作（拥抱/击掌/摸头/牵手）的起点与终点都相对这个默认姿态补间——同框时从牵手姿态出发、结束后直接回牵手姿态（禁止先回站立垂手再跳成牵手），未同框时才从分开站立出发并回到分开站。
- 小人造型（v4.3.5）：无脖子（悬浮头部，头与躯干间留 0.018h 空隙）、无脚/鞋；腿长 0.304h、躯干 0.388h（总高不变，可见腿长≈躯干的 2/3）、头半径 0.145h，圆头直接落地；其余配色/裙/高光沿用 v4.3.1。**小人形象弹窗不要加解释性小字（尤其不要提示身高差不足/摸头条件）**。
- 悄悄话自定义解锁时间（v4.3.5）：不再让用户手输日期/时间，使用 `WhisperDatePickerDialog`（今天及以后的日期）与 `WhisperTimePickerDialog`（24h），仍写入 `customDate`(yyyy-MM-dd)/`customTime`(H:mm)；切到「自定义」时 VM 预填明天 21:00。
- v4.2 星空点亮 `checkins`：`_id = uid + "_" + date`（YYYY-MM-DD 本地日期），字段 `coupleId / uid / date / createdAt`；每人每天最多一条，`POST /api/checkins {date}` 幂等（服务端只接受北京日期 ±1 天内的「今天」，超出 400 `CHECKIN_DATE_OUT_OF_RANGE`），`GET /api/checkins` 返回本空间全部记录；同一天两人都有记录 = 同框（双星）；无删除接口、断签不清零。导出 schema 6 带 `checkins[]` 与 `counts.checkins`（校验脚本同步还原 `checkins` 表）；Room v6 新增 `checkins` 表，登出/换号清理。
- v4.5 帖子轻回应 `comments`（第 8 个集合）：一条帖子下有两种「回应」，都由对方或自己写、不代表记录本身。
  - 公共字段：`_id`, `coupleId`, `recordId`, `authorUid`, `kind`(`EMOJI`/`TEXT`), `emoji`, `content`, `createdAt`, `updatedAt`, `deleted`, `deletedAt`。帖子必须属于本空间且未删除。
  - `EMOJI`：**一人一帖只有一个**，`_id = recordId + "_" + uid`；表情只用白名单 12 个（`domain/Reactions.EMOJIS` = 服务端 `REACTION_EMOJIS`：❤️ 🥰 😘 🤗 😂 🥺 😭 😍 👍 🎉 🌙 🍲，改名单两边同步）；`POST /api/comments {recordId, kind:"EMOJI", emoji}`：再点同一个 = 取消（直接移除该文档，不留痕），点别的 = 直接换，返回 `action: added/switched/removed`。
  - `TEXT`：客户端 UUID 幂等、**1..50 字**（服务端 `COMMENT_MAX_LEN=50`，`requireText`），发出后**不能编辑**，只能作者本人软删（`POST /api/comments/delete`）；`GET /api/timeline` 一并返回本空间未删除的 `comments[]`，Room v8 新表 `comments` 在 `refreshTimeline` 同一事务里 `clearComments + upsertComments`；登出/换号清空。
  - 走在线写入、不入离线草稿队列；未同步草稿记录禁止回应/评论；不做推送、红点、未读数、评论配图。
  - UI（`TimelineScreen`）：卡片下方一行——左=已有表情汇总胶囊（我点过的用 `primaryContainer` 高亮，点胶囊直接切/取消），右=「☺ 表情」「评论 N」两个胶囊入口；**v4.6 起只在点「☺ 表情」时展开 6×2 表情条（42dp 圆形热区，选中高亮，点选即提交并收起），已去掉长按手势**；卡片上评论摘录**只露最新 1 条**（>1 条时下方显示「查看全部 N 条评论」）；评论底部面板（`ModalBottomSheet`）展示完整列表 + 输入框 + `x/50` 计数 + 发送按钮。**评论文字必须比正文更淡更小**：正文 `bodyMedium` 15sp/21sp `onSurface`，评论 `bodySmall/onSurfaceVariant`，称呼用 `labelSmall SemiBold` 本人 primary / 对方 tertiary。
  - 时间线密度与输入栏（v4.6）：底部记录编辑区默认**收起**（`TimelineUiState.composerOpen=false`），只露一条通栏把手（36dp 高、居中 `ic_chevron_up` 箭头，展开后旋转 180°），点一下展开、再点收回（收起时清焦点并隐藏键盘；草稿/照片/情绪存 VM 不丢；收起且草稿或已加照片时把手旁显示主色小圆点；上传中/发送中收起时把手显示「上传中… / 网络拥挤，重试中… / 记录中…」）。**发送成功（含存为待同步草稿）后 VM 自动把 `composerOpen` 置回 false**。展开面板：情绪标签用 `MoodPill`（labelSmall 小胶囊，非 FilterChip）、照片入口用 `PhotoPill`、输入框用 `CompactInputField`（`BasicTextField` 自绘，最小高 44dp、最多 3 行自动长高、聚焦描边变主色）、「记录」按钮 46dp 高；**只压高度、不减输入框左右宽度**。
  - 时间线卡片瘦身（v4.6）：列表左右 14dp、卡片间距 8dp；卡片圆角 16dp、内边距 12dp、头像 24dp；正文 15sp/21 行高；**照片保持 150dp 不缩**；时间与「编辑/删除」保留在原位置不动；`OnThisDayCard`/评论底部面板输入框同步用紧凑尺寸。
  - 导出升 `schemaVersion = 8`（`comments[]` 含软删墓碑，`counts.comments / commentsDeleted`）；`verify_export_package.py` 校验 kind/emoji 白名单/50 字/recordId 存在并还原 `comments` 表。
- M9 悄悄话 `whispers`：`_id`(UUID), `coupleId`, `authorUid`, `recipientUid`(服务端按空间成员推导，不信客户端), `content`(≤300 字), `photoFileId`(≤1 张), `unlockAt`(毫秒，必须 > 创建时刻), `openedAt`, `createdAt`, `updatedAt`, `deleted`, `deletedAt`。**未拆封前服务端绝不下发正文/图片**（`GET /whispers` 对收件人未拆封条目只回 `locked=true, content="", photoFileId=""`，本地 Room 也不存）；`POST /whispers/open` 校验调用者是 recipient、`now >= unlockAt`、未删后才返回正文/图片并写 `openedAt`；写后不可编辑，仅作者可软删，且**必须在收件人未拆封前**（`openedAt` 为空；已拆阅后 `POST /whispers/delete` 返回 409 `WHISPER_OPENED`，作者卡显示「已拆阅，不能删除」且无删除按钮）。**删除留痕（v2.8）**：删除后记录不消失——`GET /whispers` 返回已删条目，本地 `observeWhispers()` 不过滤 `deleted`；作者侧保留原文/图片（`locked=false`）并显示「已删除」、无删除按钮；收件人侧只显示「发送了一条悄悄话」+「已删除」占位（服务端 `locked=true, content="", photoFileId=""`，即使删前已拆阅也要在刷新后清空本地正文/图片）；已删条目不可再拆/再删；悄悄话入口红心角标不计已删未拆条目；不做通知、不做离线草稿。

## 鉴权与登录

- 云函数从 `Authorization: Bearer <access_token>` 取 JWT，经 `/auth/v1/certs` 公钥验签并取 `sub` 作为 uid。
- 登录用 CloudBase 邮箱验证码；access/refresh token 存 EncryptedSharedPreferences 或 DataStore + Android Keystore；401 时刷新一次，失败回登录页。
- **刷新 token 的请求绝对不能带 `Authorization: Bearer <publishable_key>`**（认证域名 `/auth/v1/token?client_id=<环境ID>` 只带 body `grant_type=refresh_token`/`refresh_token`/`client_id` 及 `X-SDK-Version`/`x-device-id`）；带了会被当成客户端凭证刷新，返 401 `token hash not match`。刷新成功会轮换 access/refresh，必须写回新 refresh_token；只有认证服务明确 400/401 拒绝才清会话，网络异常/5xx 保留会话。
- 申请人邀请码核销：服务端校验哈希、过期、未用、成员上限 2。

## 接口范围（首版）

`POST /api/session/bootstrap`、`POST /api/couple/create`、`POST /api/invite/create`、`POST /api/invite/redeem`、`GET /api/timeline`、`POST /api/records`、`POST /api/records/delete`、`GET/POST /api/anniversaries`、`POST /api/anniversaries/delete`、`POST /api/photos/download-urls`、`POST /api/photos/upload`、`POST /api/profile`、`GET/POST /api/whispers`、`POST /api/whispers/open`、`POST /api/whispers/delete`、`GET/POST /api/checkins`、`POST /api/comments`、`POST /api/comments/delete`、`GET /api/export`。
超出范围的新接口先和用户确认。

## 安全

- 照片放云存储，私有读 + 限时链接（有效期 ≤ 2 小时），库里只存 fileID；非本空间文件不得签发链接。
- 照片加载必须用 fileId 作 Coil 缓存键（`record-photo:<fileId>` 的 `memoryCacheKey/diskCacheKey`），禁止直接拿签名 URL 当默认缓存键（每次刷新签名都变会导致重复下载）；刷新链接不清空旧 `photoUrls`，退出登录必须清 Coil 内存/磁盘缓存与 `PhotoUrlCache`。
- 导出 JSON + 原图 + 清单 + `schemaVersion`（v2.8 起为 5：纪念日带 `kind` 与 `birthdayFor`、`members` 带 `avatarFileId/backgroundFileId` 但不含 `partnerNickname`、`whispers` 只导出「自己写的（含已删除） + 对方已拆且未删除的」正文/图片，对方未拆封或对方已删除的只留 `locked=true, content="", photoFileId=""` 占位；`tools/verify_export_package.py` 已同步）；导出包不得包含 token/密钥。
- 本地提醒（M8）：WorkManager 每日约 09:00 跑 `ReminderWorker`，规则在 `domain/ReminderMath`（当天 + 提前 1 天；同一天同事件按本地 SharedPreferences 去重），不接服务端推送；Android 13+ 需 `POST_NOTIFICATIONS`，拒绝时静默跳过。
- 不部署任何回显请求头/环境变量的调试接口。

## 体验与动画（v3.0）

- 体验与动画（v3.0）：动画一律纯 Compose 客户端实现、不动接口与数据。彩蛋/拆信/角标类动画必须「一次性或仅在有状态时组合」：`HeartCelebration` 播一次约 2.4s 即停；`BreathingBadge` 仅 `unopenedIncoming > 0` 时组合；`MilestoneGlow` 仅里程碑当天组合；不要做常驻循环粒子。照片 Coil 请求统一加 `.crossfade(220)` 但必须保留 `memoryCacheKey/diskCacheKey = record-photo:<fileId>`。时间线列表项用 `Modifier.animateItem()`。底部 Tab 选中图标使用 spring bouncy 缩放（`HomeTabItem`）。
- 那年今日（v3.0）：`domain/OnThisDay` 纯函数从已同步未删除记录中挑往年同月同日（仅 MM-dd、按年份由近到远、默认最多 3 条），只读展示在时间线列表顶部，不落库、不可编辑；跨零点日期刷新共用 `Common.kt` 的 `rememberToday()`。

## 发布与合规（v4.0）

- 正式分发用 `./gradlew assembleRelease`。release 签名读取 `local.properties`（gitignored）里的 `ef.storeFile / ef.storePassword / ef.keyAlias / ef.keyPassword`；keystore 位于仓库外 `D:/APP/agentdada/eventflow-release/`，**绝不入库、不外发**（备份说明见该目录 README.txt）。发布新版本必须递增 `versionCode` 且沿用同一 keystore，否则老用户无法覆盖升级。
- 首次启动必须先经 `AgreementScreen` 同意用户协议与隐私政策（`UiPrefs.LEGAL_VERSION` 控版）；协议正文或 `LEGAL_VERSION` 有变动时同步更新 `LegalScreens.kt` 与本节/开发方案；「我的」页保留「用户协议与隐私政策」查看入口。
- 通知权限（Android 13+ `POST_NOTIFICATIONS`）必须先弹 `HomeScreen` 的用途说明弹窗，用户点「去开启」后再调系统权限请求；拒绝不得阻断任何其他功能；「我的」页通知提醒行可跳系统设置。
- 前台自动刷新只在 `RESUMED` 期间运行：`HomeScreen` 用 `repeatOnLifecycle` 进入/回前台立即刷新，前台每 60s 轮询 `onRefresh + onRefreshWhispers`，退后台必须停止；禁止后台常驻轮询。
- 深色模式：界面颜色只走 `MaterialTheme.colorScheme`（新界面不要硬编码浅底色/深色字）；`ShiGuangTheme` 已按 `isSystemInDarkTheme()` 切换 `WarmColors / WarmDarkColors`，`MainActivity` 同步系统栏图标明暗；新增界面必须同时适配浅色与深色。
- 时间线记录仅作者本人可编辑/删除（服务端已有校验）；客户端只对「本人 + SYNCED」记录显示编辑/删除入口。编辑沿用 `POST /records` 幂等 upsert 且保持原照片列表；删除走 `POST /records/delete` 后本地移除。
- v4.0 真机验收已完成（2026-12-16 23:25）：两台已卸载旧 debug 包、装上同一发布签名的 `app-release.apk`（0.2.0）并登录。此后发版直接 `adb install -r app-release.apk`（同签名）可保留登录与数据；不要再用 debug 包覆盖发布签名的手机（签名不同装不上）。
- 已知 polish（未改）：「我的」页顶部位置时右下悬浮信封会压住设置卡右侧「去开启」，点行左侧或滚动即可避开；后续调整悬浮按钮布局时一并处理。
- v4.1（0.3.0，versionCode 3）：vivo、iQOO 均已覆盖安装（保留登录）并验收图片全屏查看与纪念日日历选择器（iQOO 19:33 复测通过）。后续发版继续 `adb install -r app-release.apk`。
- v4.2（0.4.0，versionCode 4）：双机已覆盖安装并验收「空间」Tab 我们的星空（今日点亮、双星同框、统计、月历翻月、3/7 天里程碑动画、导出 schema 6 还原）。
- v4.3（0.5.0，versionCode 6）：纸片小人已接入星空（性别配色/身高缩放/牵手·拥抱·击掌·摸头），「我的」页可设形象；真机验收通过。
- v4.3.1（0.5.1，versionCode 7）：同框当天默认常驻牵手 + 美术打磨（A 字裙/鞋/暖光/爱心闪光）；vivo 单机验收（另一台被带走）。后续只用留机继续开发。
- v4.3.5 / v4.3.6（0.5.4，versionCode 10）：全应用小字精简、悄悄话自定义解锁改日历/时间选择器、纸片小人比例按「可见腿长 ≈ 躯干 2/3」修正（躯干 0.388h、腿 0.304h，总高不变）；2026-12-17 22:54 双机（vivo 10AE9Q037T000GZ、iQOO 10AF932EL900AHM）`adb install -r` 覆盖安装成功（保留登录）。
- v4.3.7（0.5.5，versionCode 11）：悄悄话信封红心改为「点进查看一次即消失」（本地 `UiPrefs` 记录已看来信 id，不等拆封）；构建通过，APK 已放项目根 `shiguangliu-0.5.5.apk`，未确认安装到手机。
- v4.6（0.5.8，versionCode 14）：时间线浏览密度优化——底部记录编辑区默认收起只剩向上箭头把手（点开点收、发送成功自动折叠、草稿有提示点）；输入框/按钮/情绪与照片胶囊全部压矮（只压高度不减宽度）；卡片圆角 16/内边距 12/间距 8/正文 15sp、照片仍 150dp、时间与编辑删除原位保留；卡片评论只露最新 1 条；表情入口只留「☺ 表情」按钮，去掉长按。无云端变更，72 条单测通过，iQOO 真机截图验收通过。
- v4.5（0.5.7，versionCode 13）：时间线帖子轻回应——长按表情（12 个白名单，一人一帖一个、点同取消点别换）+ 评论（≤50 字、发出不可改仅作者可删）；新集合 `comments`、接口 `POST /api/comments` 与 `/api/comments/delete`、`GET /api/timeline` 附 `comments[]`；Room v8 迁移新表 `comments`；导出 schema 8；云函数已部署、`comments` 集合已探测建好；72 条单测通过；Android 侧时间线 UI 重做（表情条/评论摘录/底部面板）。
- v4.4（0.5.6，versionCode 12）：照片上传抗并发拥堵——客户端 `SyncManager.uploadPhoto` 加 `Mutex` 单客户端串行上传；`domain/UploadRetry` 对超时/IO 异常与 HTTP 408·429·5xx 做 4 次指数退避（0.8s→1.6s→3.2s+0~300ms 抖动，同 uploadId 幂等），业务 4xx 不重试；重试时时间线/头像背景/悄悄话三处上传文案显示「网络拥挤，重试中…」并发一次提示；`ImageCompressor` 收紧到最长边 1280px、目标 ≤1MB（裁剪预览仍 1600px）；单测 69 条全过。

## 图片查看与日期选择（v4.1）

- 时间线记录照片与「那年今日」缩略图点击后打开 `ui/PhotoViewer.kt` 的 `PhotoViewerDialog`（全屏黑底、双指缩放 1–5 倍、双击 2.5 倍/再双击还原、放大后可拖动、右上 × 与系统返回关闭）；查看器必须继续使用 `record-photo:<fileId>` 作为 Coil 缓存键，加载失败走 `onPhotoExpired` 重取签名链接。新增可点击大图的入口复用同一个 `PhotoViewerDialog`。
- 纪念日日期只通过 Material3 `DatePickerDialog` 选择，不再手输 `YYYY-MM-DD`；所有日期约束与年份范围统一在 `domain/AnniversaryDateRule`（在一起/生日不晚于今天，倒计时不早于今天，其他不限；年份范围按类型收敛），`MainViewModel.selectAnniversaryKind` 切换类型时若已选日期不合法要清空，`addAnniversary` 保存校验复用同一规则；改规则必须同步 `AnniversaryDateRuleTest`。

## 空间与星空（v4.2）

- 底部 4 Tab 固定顺序：时间线(0) / 纪念日(1) / 空间(2) / 我的(3)，`HomeScreen` 的 `pageCount = 4`；切到空间页调 `onRefreshSpace()` 静默刷新点亮记录，切到我的页（page==3）才刷新悄悄话；`requestedPage` 合法范围 0..3。
- 「空间」页（`ui/SpaceScreen.kt`）只展示「我们的星空」：通栏大夜空（顶到状态栏、高约 64% 屏高、底部 36dp 圆角；星位带 y=0.21..0.68，下方留白给 v4.3 纸片小人站位）、点亮按钮/状态文案、统计卡（同框天数 / 连续同框 / 累计星星）、可翻月的月历（格子显示 0/1/2 颗星点）。**v4.2 不含纸片小人**（留到 v4.3，不要把小人或动作塞进这个页面）。
- 星星排布规则（v4.2.1）：`StarSky.starSlot(i)` 用 R2 低差异序列 + 小抖动给每个点亮过的日子分配**固定、互不重叠**的星位（第 N 个日子占第 N 个位置，不重排、不堆叠、不随数量缩放位置）；`STAR_CAPACITY = 600`，超出天数的旧星退化成极暗远星仍绘制不丢弃；单颗半径随用量 3.1dp→1.55dp 收缩。**禁止再画双星连线**：只有一人点亮 = 暗星（无白心、光晕小），两人同天 = 两颗亮星靠近（偏移 1.26r，方向按序号黄金角旋转）。改星位/容量/半径必须同步 `StarSkyTest`。
- 统计与月历计算全部放 `domain/StarSky`（`summarize` / `dayMap` / `milestoneFor` / `monthWeeks`），连续同框：今天双方都点则数到今天，否则从昨天往前数（不提前判负）；断签不清零、星星只增不减。改动必须同步 `StarSkyTest`。
- 里程碑纸片动画仅 3/7/30/100/365 天（一次性约 2.8s，不做粒子系统/常驻循环），由 `UiPrefs.markStarMilestoneSeen(date, days)` 保证同一档当天只播一次；字幕放夜空卡片顶部避免与底部主文案重叠。
- 点亮只能当天（`lightToday()` 已点亮不重复请求）；夜空累计星星最多绘制最近 70 天（统计仍按全量数据），不要为了展示去无限增加绘制。

## 真机 adb 操作经验（2026-12-16）

- adb 路径 `D:\Android\Sdk\platform-tools\adb.exe`；vivo A=`10AE9Q037T000GZ`（1260×2800），iQOO B=`10AF932EL900AHM`（1216×2640）。
- 点击/输入前先用 `adb shell "uiautomator dump /sdcard/ui.xml >/dev/null 2>&1; cat /sdcard/ui.xml"` 导出并用 Python 解析 `text`/`class=EditText` 的 `bounds` 取中心坐标；**不要按缩略截图目测估算**（容易偏 100px，导致点到邮箱框、按钮无响应或误触）。
- 输入前确认焦点已在目标框（可 `dumpsys input_method | grep mInputShown=true` 或看截图光标）；`input text` 只进当前焦点。`input text` 非 ASCII 不支持，空格用 `%s`（如 `'v4%sauto%srefresh'`）。
- **键盘未弹出时 `input keyevent 4` 等于系统返回键**：会把 App 退到后台甚至丢失登录页已填状态。只在确认键盘已弹时发 BACK 收键盘。
- 手机亮屏/解锁：`input keyevent 224`（唤醒）+ `input swipe 600 2400 600 800 200`；vivo 在执行重负载时 USB adb 偶尔短暂掉线（`device not found`），一般几秒后自回，重新 `adb devices` 确认再操作即可，不要连续盲点。

## 开发流程

- 里程碑 M0–M9 按 `开发方案.md` 第 9 节推进；M1（CloudBase 闸门）未通过不写业务界面。
- 每阶段完成后按验收标准实测（真机双账号 + curl），不通过不进下一阶段。
- 遇到环境限制（如邮箱验证码 REST 细节）按方案第 10 节兜底，并告知用户。

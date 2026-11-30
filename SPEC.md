# 阳泉文旅卡 · 实现规格（SPEC）

> 放羊任务的唯一事实来源。需求与口径以 `docs/DEV-DOC-V2.0.html`（《阳泉文旅卡小程序开发文档 V2.0 详版》）为准，本文件只讲「怎么落地」：谁负责什么、怎么写、怎么验。
> 已确认口径：**核销不算钱，结算时算**（核销记录只抄写当时的结算单价，金额在月度结算时计算）。

## 1. 目标与交付物

按开发文档实现「卖卡 — 实名 — 动态码 — 核销 — 结算」闭环及四端页面：

| 交付物 | 位置 | 内容 |
|---|---|---|
| 后端 | `backend/` | Spring Boot 3.5.7 / Java 17 / MyBatis-Plus / Flyway / MySQL 8.4；文档第七章 100 个接口 + 脚手架补充接口（后台登录等）；文档 5.11 的 10 个定时任务；每个模块的集成测试 |
| 小程序 | `miniprogram/` | 微信原生，文档 4.1 的 16 页（U1~U15） |
| 核销 H5 | `h5-verify/` | Vue 3 + Vant，文档 4.2 的 10 页（V1~V7） |
| 工会 H5 | `h5-union/` | Vue 3 + Vant，文档 4.3 的 7 页（G0~G5） |
| 运营后台 | `admin-web/` | Vue 3 + Element Plus，文档 4.4 的 12 页（B1~B12）+ 登录 |

最终验收：`bash scripts/verify-all.sh` 全绿（后端测试 + 三个 Web 前端类型检查 / 单测 / 构建 + 小程序骨架检查）。

## 2. 仓库结构与归属

| 目录 | 归属（Manager） | 说明 |
|---|---|---|
| `backend/src/main/java/cn/yqcard/common`、`framework`、`platform`（已有文件）、`mall` | 主控（脚手架，冻结） | 统一返回 / 错误码 / 鉴权 / SPI / 参数 / 审计 / 通知 / 短信 / 加密 / 替身订单与支付 |
| `backend/.../cn/yqcard/trade`、`cn/yqcard/card` | 后端·交易与卡 | 产品价格、订单扩展、支付事件、退款；卡实例、实名、学生证、隐私 |
| `backend/.../cn/yqcard/verify` | 后端·核销域 | 动态码、核销、撤销、补录、复核、商户与权益、核销员账号 |
| `backend/.../cn/yqcard/channel` | 后端·工会渠道 | 建档、登录、团购单、合同发票、名单导入、兑换码 |
| `backend/.../cn/yqcard/settle`、`cn/yqcard/platform` 下新增子包 | 后端·结算与平台 | 结算出单 / 封顶核减 / 异议 / 付款；工作台、参数、审计、账号、上传接口 |
| `miniprogram/` | 小程序前端 | 16 页 + api 模块（`app.json`、`app.js`、`app.wxss`、`utils/` 已有文件冻结） |
| `h5-verify/`、`h5-union/`、`admin-web/` | Web 前端 | 页面 + api 模块 + 单测 |

**热文件（只有主控能改，Worker 一律不得编辑）**：`backend/pom.xml`、`backend/src/main/resources/**`（含 `V1__init.sql`、`application*.yml`）、`cn/yqcard/common/**`、`cn/yqcard/framework/**`、已有的 `cn/yqcard/platform/**`、`cn/yqcard/mall/**`、`backend/src/test/java/cn/yqcard/test/IntegrationTestBase.java`、根目录 `package.json` / `pnpm-workspace.yaml` / `pnpm-lock.yaml`、三个前端的 `package.json` 与 `vite.config.ts`、`miniprogram/app.json|app.js|app.wxss`、`miniprogram/utils/**`、`scripts/**`、`docs/**`。
确实需要改热文件时，**在完成报告里写清楚原因与建议改法**，不要自己改。

## 3. 环境与命令

所有命令在 Git Bash 里执行，**先 `source scripts/env.sh`**（设置便携 JDK / Maven / MySQL 路径与编码）。工作目录是 `E:\yq-card-ws`（指向仓库的 ASCII 联接点；真实路径含中文，MySQL 不支持，所以一律走联接点）。

| 操作 | 命令 |
|---|---|
| 确认 MySQL 在跑（没跑会启动，端口 3307） | `bash scripts/mysql-start.sh`（已运行则直接退出） |
| 后端测试（**每个 Worker 必须用这个**，隔离库与构建目录） | `bash scripts/backend-test.sh <我的slug> [测试类模式]` |
| 后端本地运行（18080） | `bash scripts/backend.sh run` |
| 某个前端 | `pnpm --filter yq-h5-verify dev`（`yq-h5-union`、`yq-admin` 同理）；`type-check` / `test:unit` / `build` |
| 小程序 | 微信开发者工具导入 `miniprogram/`（游客 appid）；骨架检查 `node scripts/check-miniprogram.js` |

**外部服务全部是替身（mock）**：
- 微信登录：`POST /api/v1/auth/login {code:"mock:<名字>"}` → openid = `mock_<名字>`（可复现）。
- 支付：`POST /api/v1/dev/pay/{orderNo}`（或 `/pay/notify`）= 支付成功回调，发布 `OrderPaidEvent`。
- 退款：`WechatPayClient` mock，直接成功。
- 短信验证码：固定 `123456`（`yq.sms.mock-fixed-code`）；订阅消息 / 告警只写 `t_notify_log`。
- 后台账号：`admin`（超管）/ `ops01`（运营）/ `fin01`（财务），密码 `yqcard123`。
- 初始化数据：6 家景区 id 1~6（娘子关、藏山、冠山、固关长城、翠枫山、大汖温泉），卡产品 id 1，价格规则 id 1~4（市民 98 / 工会不足 1 万张 93 / 工会 ≥1 万张 88 / 学生 49 限量 3000），权益 6 条（A 档 25 / B 档 18 / D 档 30），全局参数 28 个（附录 C）。

## 4. 后端编码规范

- **分层**：每个模块内 `controller` / `service` / `mapper` / `entity` / `dto`（入参）/ `vo`（出参）分包。Controller 只做参数校验与编排；业务写在 Service；Mapper 加 `@Mapper` 继承 `BaseMapper<Entity>`；实体加 `@TableName("t_xxx")` + `@Data`，主键 `@TableId(type = IdType.AUTO)`。
- **返回**：所有接口返回 `ApiResponse<T>`（`ApiResponse.ok(data)`）；业务失败抛 `BizException(ErrorCode.XXX, "补充")`；参数校验失败用 `BizException.param("具体原因")`；分页入参 `PageQuery.of(pageNo, pageSize)`，出参 `PageResult.of(page)`。
- **错误码**：只用 `ErrorCode` 枚举里已有的码（与文档附录 A 一致）；需要新码时报告主控。
- **登录态**：Controller 里直接 `AuthContext.user()` / `AuthContext.verify()` / `AuthContext.channel()` / `AuthContext.admin()`。后台接口的角色要求用 `@RequireAdminRole({"FINANCE"})`（超管恒通过），核销端景区管理员专属接口用 `@RequireVerifyRole(2)`。
- **事务**：写操作的 Service 方法加 `@Transactional`；跨模块 SPI 调用默认会加入调用方事务。乐观锁：实体加 `@Version private Integer version;`（已启用插件）。
- **JSON 列**（如 `exclude_dates`、`objection_record_ids`）：字段类型用 `String` 存 JSON 字符串，或 `List`/`Map` + `@TableField(typeHandler = JacksonTypeHandler.class)` 且实体 `@TableName(autoResultMap = true)`。
- **金额** `BigDecimal`（序列化为字符串）；**时间** `LocalDateTime` / `LocalDate`；「今天」一律 `Yq.today()`（Asia/Shanghai）；到期日 `Yq.expireDateOf(start)`（起算日 + 364 天）。
- **脱敏与校验**：`Yq.Masks.name/idCard/mobile`、`Yq.IdCards.isValidIdCard/isValidName/isValidMobile`；证件号 / 手机号 / 姓名明文只出现在入参对象里，**禁止打日志、禁止写进审计 before/after**；加密用 `CryptoService.encrypt/decrypt`，检索摘要用 `sha256Hex`。
- **审计**：关键操作（冻结、延期、补发、换绑、退款受理 / 审核、补录、复核、封顶核减、重出单、付款、参数修改、账号操作、兑换码作废）调用 `AuditLogService.log(action, targetType, targetId, before, after, summary)`；定时任务用 `logSystem`。
- **通知**：`NotifyService.subscribe(scene, openid, title, params, bizType, bizId)` / `sms(...)` / `alert(type, detail)`；场景名与文案见文档附录 D。
- **参数**：阈值一律读 `ParamService`（如 `getInt("verify.cancel_minutes")`、`getDecimal("card.cap_amount")`），不要写死数字。
- **单号**：`Yq.OrderNos.next("DD")`（订单）/ `"GH"`（团购单）。
- Lombok 可用（`@Data`、`@Slf4j`、`@RequiredArgsConstructor` 等）；DTO / VO 优先用 `record`。
- 请求体日期时间接受 `yyyy-MM-dd HH:mm:ss` 与 ISO 两种格式；金额入参用字符串或数字均可。

## 5. 跨模块契约（SPI，`cn.yqcard.framework.spi`，冻结）

调用方只依赖接口，实现类放各自模块（`@Service`，命名 `XxxSpiImpl`），可能出现循环依赖的注入点加 `@Lazy`。

| 接口 | 实现方 | 主要使用方 |
|---|---|---|
| `ProductSpi`（产品、价格规则查询） | trade | card、channel |
| `CardSpi`（卡生命周期：开卡、兑换开卡、批量开卡、续费、补差价激活、退款置态、核销次数 ±1） | card | trade、verify、channel |
| `TradeSpi`（系统自动退款、库存回补） | trade | card 的定时任务 |
| `VerifyRecordSpi`（可结算核销记录、挂结算单、标记已结算） | verify | settle |
| `MerchantSpi`（商户与权益查询） | verify | settle、trade、platform |
| `ChannelSpi`（按卡作废兑换码、查工会单位） | channel | card 的定时任务 |

各实现方要在集成测试里覆盖 SPI 的核心方法（至少：正常路径 + 一条拒绝路径）。

## 6. 数据与迁移

- `V1__init.sql` 是冻结的库表基线（已在真实 MySQL 8.4 上执行通过：22 张表、初始化数据）。**不要新增迁移脚本、不要改表结构**；确有需要写进报告。
- 表的写权限：trade → `t_card_product`、`t_price_rule`、`t_order_ext`（`t_order` 只能通过 `OrderService`）；card → `t_card`、`t_card_holder`；verify → `t_verify_record`、`t_verify_account`、`t_merchant`、`t_benefit`；channel → `t_channel`、`t_channel_order`、`t_redeem_code`；settle → `t_settle_statement`、`t_settle_item`；platform 新接口 → `t_sys_param`（通过 `ParamService`）、`t_audit_log`（通过 `AuditLogService`）、`t_admin_user`（通过 `AdminUserService`）。读其他模块的表只用于查询 / 统计（如工作台），不要写。
- `t_card.settled_amount` 与 `t_verify_record.cap_flag` 是二期预留，本期**不写**。

## 7. 定时任务归属（文档 5.11，`@Scheduled`，阈值读参数）

| 任务 | 归属 |
|---|---|
| 每 5 分钟 已支付未开卡补开 | trade |
| 每日 00:10 卡到期处理 + 到期提醒（前 30/7/1 天） | card |
| 每日 09:00 未实名提醒（第 30 天、第 80 天） | card |
| 每日 02:00 个人卡未实名退款（90 天） | card（调 `TradeSpi.autoRefundUnrealname`） |
| 每日 02:10 兑换码卡作废（90 天） | card（调 `ChannelSpi.voidRedeemCodeByCard`） |
| 每日 02:20 学生证超期退款（7 天） | card（调 `TradeSpi.autoRefundStudentRejected`） |
| 每日 02:30 兑换码到期作废（超过兑换截止） | channel |
| 每月 2 日 02:00 结算出单（上月） | settle |
| 每月 8 日 10:00 结算确认提醒 | settle |
| 每日 02:00 逾期默认确认 | settle |

任务方法要幂等（可重跑）、单次 ≤ 5 分钟；给每个任务写一个可直接调用的 Service 方法并测试它。

## 8. 测试规范

- 集成测试继承 `cn.yqcard.test.IntegrationTestBase`（真实 MySQL + Flyway + MockMvc，测试后回滚），放在与被测代码同一个包下，类名以 `Test` 结尾。
- 登录态：`userToken("名字")`、`adminLogin("fin01")`、`verifyToken(accountId, merchantId, role)`、`channelToken(channelId)`；造订单 `newOrder(userId, bizType, "98.00")`，支付成功 `paySuccess(orderNo)`。
- **支付成功事件在事务提交后发布**：涉及 `OrderPaidEvent` 的测试，把造数和触发动作都放进 `inNewTransaction(() -> ...)`。
- `BigDecimal` 比较：`assertThat(a.compareTo(b)).isZero()`（本版 AssertJ 的 `isEqualByComparing` 有泛型问题）。
- 测试类内部的 `@Component` 不会被扫描，需要用 `@Import(X.class)` 显式注册。
- 每个接口至少一条正常路径 + 关键错误码（以文档 9.3 的 40 条必测用例为检查清单，属于本模块的用例都要有对应测试）。
- 跑测试只用 `bash scripts/backend-test.sh <slug> [pattern]`，不要直接 `mvn`（会和别人共用 `target/`）。

## 9. 前端规范

- **HTTP**：`src/api/http.ts` 的 `get/post/put` 已处理 token、统一返回结构与 2001；页面只调 `src/api/<feature>.ts` 里有类型的函数；接口字段名以文档第七章为准（金额是字符串）。
- **页面**：三个 Web 端的路由与页面文件已建好（占位），在对应 `src/views/*.vue` 里实现；可复用片段放 `src/components/`。Vant 与 Element Plus 已全局注册，直接用标签。
- **单测**：vitest + `@vue/test-utils`；接口用 `vi.mock('../http')`；纯函数（金额 / 时间 / 脱敏 / 状态文案）必须有测试。
- **构建自检**：`pnpm --filter <包名> type-check && pnpm --filter <包名> test:unit && pnpm --filter <包名> exec vite build --outDir dist-<slug>`（避免多人同时写 `dist/`）。
- **核销 H5**：检票员场景，按钮 ≥ 48px、大字号；扫码 / 查卡 / 核销请求超时 3 秒（`get(url, params, { timeout: 3000 })`），超时提示「网络异常，请记录卡号后 4 位与时间」，**不显示为核销失败**；核销成功 2 秒自动回首页并语音播报；结算对账页只有景区管理员（`localStorage` 里的 `role`）可见。
- **工会 H5**：入口 `/:inviteCode` 是登录页，从路径参数读邀请码存 `localStorage['yq.channel.inviteCode']`，调 `POST /channel/sms`、`POST /channel/login`。
- **运营后台**：菜单与路由已建好，带角色过滤；页面用 Element Plus 的表格 / 表单 / 对话框实现；导出类接口返回文件流，用 `window.open` 或 `<a download>`。
- **小程序**：页面文件已建好（占位），用 `utils/request.js` 的 `get/post/put`（返回 data）与 `utils/auth.js`；自定义组件放 `components/`，在页面 json 里声明；视觉与文案参考 `docs/prototype-V1.3.1.html`（浏览器打开）。动态码页要求：黑底、码区 ≥ 屏宽 80%、`wx.setScreenBrightness({value:1})`、`wx.setKeepScreenOn(true)`、`wx.hideShareMenu()`，退出恢复亮度。
- 文案以文档为准：脱敏规则（4.5.6）、状态名（1.5）、核销失败提示语（5.5.6）。

## 10. 接口归属（文档 7.2 的编号 → Manager）

| Manager | 接口编号 |
|---|---|
| 后端·交易与卡 | 2~9、10~13、16、20~22（用户端）；51~67（后台：产品 / 价格 / 订单 / 退款 / 卡 / 实名）；`OrderPaidEvent` 监听 |
| 后端·核销域 | 14、15、17、18（用户端）；23~30（核销端）；68~78（后台：商户 / 权益 / 核销员 / 核销记录 / 补录 / 复核） |
| 后端·工会渠道 | 19、37~49（工会端）；85~92（后台：工会单位 / 代下单 / 兑换码 / 名单导入） |
| 后端·结算与平台 | 31~36（景区端结算对账）；50、79~84、93~97、98（后台：工作台 / 结算 / 参数 / 审计 / 账号 / 上传） |

脚手架已实现：1（登录）、5（支付参数）、99（支付回调）、100（健康检查）、后台登录。

## 11. 优先级

1. 主链路：下单支付开卡 → 实名 → 动态码 → 核销 → 结算出单与确认（后端先通，前端跟上是锦上添花）。
2. 其余接口与页面（工会、兑换码、名单导入、后台各页、定时任务）。
3. 时间不够时砍：导出文件的美化、动画、非核心统计。

## 12. 默认细节（文档附录 E.2，按此实现）

结算单每月 2 日出草稿，财务 3 日前确认封顶核减后才发景区；系统按核销时间顺序给建议核减额；重出单后景区 5 日内再确认、最多 2 轮；补差价后有效期自补差支付成功日起算；学生卡同一证件限 1 张；断网时系统不提供离线核销，景区按纸质登记自行决定是否放行，次日补录。

**个人信息删除的办结（2026-11-30 拍板）**：持卡人在小程序申请删除后，由运营在「实名审核 → 异常实名」办结（`POST /api/v1/admin/holders/{id}/delete-complete`）。办结 = 先发短信通知（当前为 mock），再把实名信息匿名化：姓名改「已注销」，证件号 / 手机号密文置空，前 4 位与手机尾号改 `****`，证件摘要换成不可再撞上真人的随机值，学生证照片引用与 openid 置空，`delete_status = 2`；审计 `privacy_delete_done`。后果按现状接受：卡本身不动（状态、有效期不变），但核销会被 3014 拦；办结后持卡人小程序卡包里看不到这张卡（实名行不再指向任何微信用户）；「一证两卡」不再计入旧卡；学生证照片文件不做物理删除（留给文件清理任务）；接入真实短信渠道后要把发送挪到事务提交之后。撤回授权（`auth_status = 0`）后台只看不改。

**后台账号重置密码**只记一条审计（`account_reset_pwd`）；**工会入口二维码**由后台纯前端生成（8px / 模块，296px）；**工会 H5「返回小程序首页」**只在 `__wxjs_environment === 'miniprogram'` 时渲染，小程序侧目前用底部弹层打开工会入口、未接入 web-view。

## 13. 已知的坑

- AssertJ：`isEqualByComparing` 在本版有泛型问题，用 `compareTo`。
- 测试类里的 `@Component` 要 `@Import`；`@TestConfiguration` 只用于测试专用 Controller。
- JWT 的 audience 是 Set，`JwtSupport` 已处理；签发用 `issueXxx` 方法。
- MyBatis-Plus 3.5.18 的分页插件在独立依赖 `mybatis-plus-jsqlparser`（已引入）；乐观锁插件已启用。
- `mvn -q` 失败时看自己构建目录下的 `target/<slug>/surefire-reports`。
- Windows 下 Git Bash 的 `PATH` 必须是 POSIX 路径（`env.sh` 已处理）；不要用 `E:\...` 形式拼 PATH。
- 不要用 `CI=1` 跑 `pnpm install`（会要求冻结 lockfile）；依赖已装好，不需要再 install。

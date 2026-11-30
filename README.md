# 阳泉文旅卡

依据《阳泉文旅卡小程序开发文档 V2.0（详版）》（`docs/DEV-DOC-V2.0.html`）实现的「文旅权益年卡」系统：**卖卡 → 实名 → 动态码 → 景区核销 → 按月结算** 闭环，四端页面（小程序、核销 H5、工会 H5、运营后台）。界面设计与文案规则见 `docs/DESIGN.md`（「一券通关」：配色、字号、布局、卡面、文案取舍）；业务原型参考 `docs/prototype-V1.3.1.html`。

已确认的核心口径：核销不算钱、结算时算（核销记录只抄写单价快照，封顶在结算时由财务核减）；卡开出后不支持退款（三类例外）；有效期按激活日 / 领取日 / 开卡日起算 365 天。实现约定见 `SPEC.md`。

## 目录

```
backend/        Spring Boot 3.5.7 + Java 17 + MyBatis-Plus + Flyway + MySQL 8.4（100 个接口 + 10 个定时任务）
miniprogram/    微信小程序（原生），16 页
h5-verify/      景区核销 H5（Vue 3 + Vant），10 页，部署在 /verify/
h5-union/       工会团购 H5（Vue 3 + Vant），7 页，部署在 /gh/
admin-web/      运营管理后台（Vue 3 + Element Plus），12 页，部署在 /admin/
docs/           开发文档与原型
scripts/        环境脚本、构建测试、验证
tools/          便携工具（JDK / Maven / MySQL，已 git-ignore）
```

## 快速开始

环境要求：Windows + Git Bash + Node ≥ 20 + pnpm（已装）。JDK、Maven、MySQL 不需要预装，脚本会把便携版放到 `tools/`。

```bash
bash scripts/setup-tools.sh     # 下载便携 JDK/Maven/MySQL，初始化并启动 MySQL（3307），建库 yq_card
source scripts/env.sh          # 每个终端先执行：设置 JAVA_HOME / Maven / MySQL 路径与 UTF-8 编码
bash scripts/verify-all.sh     # 全量验证：后端测试 + 前端类型检查/单测/构建 + 小程序骨架检查
```

> 仓库真实路径含中文，MySQL 在 Windows 下不支持，所以脚本会建一个纯 ASCII 的目录联接点 `E:\yq-card-ws` 指向本仓库；`env.sh` 里的工具路径都走联接点。

## 常用命令

| 操作 | 命令 |
|---|---|
| 启动后端（18080） | `bash scripts/backend.sh run` |
| 后端测试（隔离） | `bash scripts/backend-test.sh <slug> [测试类模式]`（库 `yq_card_test_<slug>`，构建目录 `target/<slug>`） |
| 后端打包 | `bash scripts/backend.sh build` |
| 核销 H5 开发 | `pnpm --filter yq-h5-verify dev`（5174，代理 `/api` 到 18080） |
| 工会 H5 开发 | `pnpm --filter yq-h5-union dev`（5175） |
| 后台开发 | `pnpm --filter yq-admin dev`（5176） |
| 小程序 | 微信开发者工具导入 `miniprogram/`（`project.config.json` 已带 AppID；开发时勾选「不校验合法域名」） |
| MySQL 启停 | `bash scripts/mysql-start.sh` / `bash scripts/mysql-stop.sh` |

## 联调用的替身与账号

- 微信登录：`POST /api/v1/auth/login`，`{"code":"mock:张三"}` → openid `mock_张三`。
- 支付：后端未接入微信支付，取支付参数的接口返回替身参数（带 `mock: true`）；小程序在开发环境点「微信支付」会自动改走 `POST /api/v1/dev/pay/{orderNo}`（等价于微信支付回调），不调起微信支付。
- 短信验证码固定 `123456`；订阅消息与告警只写 `t_notify_log`。
- 后台账号：`admin` / `ops01` / `fin01`，密码 `yqcard123`（超管 / 运营 / 财务）。
- 数据库：`127.0.0.1:3307`，库 `yq_card`，账号 `yqcard` / `yqcard`，root 密码 `yqcard`。
- 初始化数据：6 家景区、1 个卡产品、4 条价格规则、28 个全局参数（见 `backend/src/main/resources/db/migration/V1__init.sql`）。

## 更多

- 模块划分、接口归属、编码与测试规范：`SPEC.md`
- 界面设计与文案规则：`docs/DESIGN.md`
- 需求与口径：`docs/DEV-DOC-V2.0.html`

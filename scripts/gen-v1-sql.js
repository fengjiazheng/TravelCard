// 从 docs/DEV-DOC-V2.0.html 第六章抽取建表语句与初始化数据，
// 加上脚手架补充表与全局参数，生成 Flyway V1__init.sql。
const fs = require('fs');
const path = require('path');
const root = 'E:/yq-card-ws';
const html = fs.readFileSync(path.join(root, 'docs/DEV-DOC-V2.0.html'), 'utf8');
const blocks = [...html.matchAll(/<pre class="sql">([\s\S]*?)<\/pre>/g)].map(m => m[1]
  .replace(/&lt;/g, '<').replace(/&gt;/g, '>').replace(/&quot;/g, '"').replace(/&amp;/g, '&'));
if (blocks.length !== 9) throw new Error('expected 9 sql blocks, got ' + blocks.length);
const ddl = blocks.slice(0, 8).join('\n\n');
const seed = blocks[8];

const head = `-- =====================================================================
-- 阳泉文旅卡 · Flyway V1（初始库表）
-- 来源：《阳泉文旅卡小程序开发文档 V2.0（详版）》第六章 + 脚手架补充表
-- 生成方式见 scripts/gen-v1-sql.js；本文件冻结，模块开发不得新增迁移脚本，
-- 如确需改表请报告主控。
-- =====================================================================
SET NAMES utf8mb4;

-- ---------------------------------------------------------------------
-- 0. 脚手架补充表（替身）
--    文档假定「现有微商城 / 现有后台框架」已有下列能力；本仓库是独立实现，
--    用替身表承接。表名带 [替身] 注释，便于与文档的 17 张表区分。
-- ---------------------------------------------------------------------

-- 微信登录用户（现有会员体系的替身）
CREATE TABLE t_user (
  id           BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '主键',
  openid       VARCHAR(64)     NOT NULL COMMENT '微信 openid（mock 模式下由登录 code 推导）',
  unionid      VARCHAR(64)     NULL     COMMENT '微信 unionid',
  nickname     VARCHAR(64)     NULL     COMMENT '昵称',
  avatar       VARCHAR(512)    NULL     COMMENT '头像 URL',
  mobile_tail  CHAR(4)         NULL     COMMENT '手机号后 4 位',
  status       TINYINT         NOT NULL DEFAULT 1 COMMENT '1 正常 0 停用',
  create_time  DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  update_time  DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (id),
  UNIQUE KEY uk_openid (openid)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='[替身] 微信登录用户';

-- 现有商品表（文档约定：卡产品只占类型、名称、价格、状态 4 个字段）
CREATE TABLE t_goods (
  id            BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '主键',
  product_type  TINYINT         NOT NULL DEFAULT 1 COMMENT '1 普通商品 2 权益卡',
  name          VARCHAR(64)     NOT NULL COMMENT '商品名称',
  price         DECIMAL(10,2)   NOT NULL DEFAULT 0 COMMENT '展示价',
  status        TINYINT         NOT NULL DEFAULT 1 COMMENT '1 上架 0 下架',
  create_time   DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  update_time   DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (id),
  KEY idx_type_status (product_type, status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='[替身] 现有商品表';

-- 现有订单主表（文档约定：不改结构，卡业务字段全部放 t_order_ext）
CREATE TABLE t_order (
  id              BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '主键',
  order_no        VARCHAR(32)     NOT NULL COMMENT '订单号，如 DD2026112600031',
  user_id         BIGINT UNSIGNED NOT NULL COMMENT '下单用户 id（t_user.id）',
  biz_type        TINYINT         NOT NULL DEFAULT 1 COMMENT '业务类型 1 购卡 2 续费 3 补差价',
  total_amount    DECIMAL(10,2)   NOT NULL DEFAULT 0 COMMENT '订单金额',
  pay_amount      DECIMAL(10,2)   NOT NULL DEFAULT 0 COMMENT '实付金额',
  status          TINYINT         NOT NULL DEFAULT 0 COMMENT '0 待支付 1 已支付 2 已关闭（超时 / 取消）3 已全额退款',
  pay_channel     VARCHAR(16)     NULL     COMMENT '支付渠道：wechat / mock',
  transaction_id  VARCHAR(64)     NULL     COMMENT '微信支付单号（mock 为 mock- 前缀）',
  pay_time        DATETIME        NULL     COMMENT '支付成功时间',
  close_time      DATETIME        NULL     COMMENT '关闭时间',
  create_time     DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  update_time     DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (id),
  UNIQUE KEY uk_order_no (order_no),
  KEY idx_user (user_id, create_time),
  KEY idx_status (status, create_time)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='[替身] 现有订单主表';

-- 后台账号（文档约定复用现有后台框架；本仓库自建最小实现，角色见 3.6）
CREATE TABLE t_admin_user (
  id              BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '主键',
  name            VARCHAR(32)     NOT NULL COMMENT '姓名',
  account         VARCHAR(32)     NOT NULL COMMENT '登录账号',
  pwd_hash        VARCHAR(128)    NOT NULL COMMENT '密码哈希（bcrypt）',
  role_code       VARCHAR(32)     NOT NULL COMMENT 'SUPER_ADMIN 超级管理员 / OPERATOR 运营专员 / FINANCE 财务',
  status          TINYINT         NOT NULL DEFAULT 1 COMMENT '1 启用 0 停用',
  token_version   INT             NOT NULL DEFAULT 0 COMMENT '改密 / 停用 / 重置后 +1，使旧 token 失效',
  fail_count      INT             NOT NULL DEFAULT 0 COMMENT '连续登录失败次数',
  lock_until      DATETIME        NULL     COMMENT '锁定截止时间',
  last_login_time DATETIME        NULL     COMMENT '最近登录时间',
  last_login_ip   VARCHAR(45)     NULL     COMMENT '最近登录 IP',
  create_time     DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  update_time     DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (id),
  UNIQUE KEY uk_account (account)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='[替身] 后台账号';

-- 短信验证码（本期短信通道为 mock：固定万能码，仍落库便于测试与审计）
CREATE TABLE t_sms_code (
  id           BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '主键',
  mobile       VARCHAR(128)    NOT NULL COMMENT '手机号（AES-256 加密存储）',
  mobile_tail  CHAR(4)         NOT NULL COMMENT '手机号后 4 位',
  scene        VARCHAR(16)     NOT NULL COMMENT '场景：channel_login 工会登录 / privacy_delete 删除申请',
  code_hash    CHAR(64)        NOT NULL COMMENT '验证码 SHA-256 摘要',
  expire_time  DATETIME        NOT NULL COMMENT '过期时间',
  used_time    DATETIME        NULL     COMMENT '使用时间',
  ip           VARCHAR(45)     NULL     COMMENT '请求 IP',
  create_time  DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  PRIMARY KEY (id),
  KEY idx_mobile_scene (mobile_tail, scene, create_time)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='[替身] 短信验证码';

-- 通知发送记录（本期微信订阅消息 / 短信 / 告警均为 mock：只落库不真发）
CREATE TABLE t_notify_log (
  id           BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '主键',
  channel      VARCHAR(16)     NOT NULL COMMENT 'subscribe 订阅消息 / sms 短信 / alert 告警',
  scene        VARCHAR(32)     NOT NULL COMMENT '场景，如 card_activated / student_rejected / settle_pending',
  receiver     VARCHAR(128)    NOT NULL COMMENT '接收人：openid 或手机号（加密存储）',
  title        VARCHAR(64)     NULL     COMMENT '模板标题',
  content      VARCHAR(512)    NULL     COMMENT '渲染后的内容',
  status       TINYINT         NOT NULL DEFAULT 1 COMMENT '1 成功 0 失败',
  error_msg    VARCHAR(255)    NULL     COMMENT '失败原因',
  biz_type     VARCHAR(32)     NULL     COMMENT '关联对象类型：card / order / statement / channel_order',
  biz_id       VARCHAR(64)     NULL     COMMENT '关联对象 id',
  create_time  DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  PRIMARY KEY (id),
  KEY idx_scene_time (scene, create_time),
  KEY idx_biz (biz_type, biz_id),
  KEY idx_receiver (receiver(64))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='[替身] 通知发送记录';

-- ---------------------------------------------------------------------
-- 1. 文档 6.3 建表语句（16 张；t_order 见上面的替身表）
-- ---------------------------------------------------------------------

`;

const params = [
  ['card.cap_amount', '单卡年度封顶', '33.30', 1, '0.00', '9999.00', '结算时按此计算超封顶清单与建议核减额（合同约定，慎改）'],
  ['card.per_id_limit', '一证持卡上限', '2', 1, '1', '5', '实名与批量开卡时的名额校验；不追溯'],
  ['card.realname_limit_days', '待实名期限', '90', 1, '1', '365', '开卡 / 领取日起算；个人卡到期退款、兑换码卡到期作废；不追溯'],
  ['card.unrealname_remind_days', '未实名提醒日', '30', 1, '1', '90', '第 30 天提醒，另在第 80 天再提醒一次'],
  ['code.ttl_seconds', '动态码周期', '30', 1, '15', '120', '与前端倒计时、H5 解码超时联动'],
  ['code.accept_slices', '动态码容差片数', '1', 1, '0', '2', '接受前后各 N 个时间片'],
  ['verify.cancel_minutes', '撤销时限', '10', 1, '1', '60', '仅核销员本人、核销后 N 分钟内'],
  ['verify.alert_per_minute', '刷单告警阈值', '20', 1, '5', '200', '同账号 1 分钟内核销超过 N 笔告警'],
  ['verify.supplement_max_days', '补录最远天数', '30', 1, '1', '90', '补录的实际核销时间不得早于 N 天前'],
  ['settle.generate_day', '结算出单日', '2', 1, '1', '5', '每月 N 日 02:00 出上月结算单（草稿）'],
  ['settle.finance_confirm_day', '财务确认核减截止日', '3', 1, '1', '8', '财务须在该日前确认封顶核减（提醒用）'],
  ['settle.confirm_deadline_day', '景区确认截止日', '10', 1, '5', '20', '结算月份次月 N 日 24:00 前确认或提异议，逾期默认确认（合同条款）'],
  ['settle.remind_day', '确认提醒日', '8', 1, '1', '15', '该日 10:00 短信提醒未确认的景区'],
  ['settle.reissue_confirm_days', '重出单确认期', '5', 1, '1', '15', '重出单后景区的确认天数'],
  ['settle.max_review_rounds', '最多复核轮次', '2', 1, '1', '5', '超过后转线下协商，结算单挂起'],
  ['settle.objection_handle_days', '异议复核时限', '3', 1, '1', '10', '运营复核的承诺工作日（通知文案用）'],
  ['student.decide_days', '学生证驳回处理期', '7', 1, '1', '30', '驳回后 N 天内二选一，逾期自动全额退款；不追溯'],
  ['redeem.expire_default', '兑换码默认截止', 'next-year-03-31', 2, null, null, '生成兑换码时的默认兑换截止日，可在生成时单独指定'],
  ['redeem.length', '兑换码长度', '12', 1, '8', '16', '改动只影响新生成的码'],
  ['renew.before_days', '续费入口提前开放', '30', 1, '0', '90', '到期前 N 天显示续费入口'],
  ['account.pwd_min_len', '核销端密码最小长度', '8', 1, '6', '32', '须同时含字母和数字'],
  ['account.pwd_max_len', '核销端密码最大长度', '20', 1, '6', '32', '须同时含字母和数字'],
  ['account.lock_fail_count', '登录锁定失败次数', '5', 1, '3', '10', '连续失败 N 次锁定'],
  ['account.lock_minutes', '登录锁定分钟数', '15', 1, '5', '60', '锁定 M 分钟'],
  ['target.cards.union', '工作台渠道目标·工会', '20000', 1, '0', '99999999', '工作台「渠道进度」的目标值'],
  ['target.cards.citizen', '工作台渠道目标·市民', '7000', 1, '0', '99999999', '工作台「渠道进度」的目标值'],
  ['target.cards.student', '工作台渠道目标·学生', '3000', 1, '0', '99999999', '工作台「渠道进度」的目标值'],
  ['pay.company_account', '对公收款账户', '{"name":"阳泉文旅卡运营有限公司","bank":"中国工商银行阳泉分行营业室","account":"0409 0000 0000 0000"}', 4, null, null, '户名 / 开户行 / 账号，G2 收款信息展示'],
];
const q = v => v === null || v === undefined ? 'NULL' : `'${String(v).replace(/'/g, "''")}'`;
const paramSql = params.map(p =>
  `(${q(p[0])}, ${q(p[1])}, ${q(p[2])}, ${p[3]}, ${q(p[4])}, ${q(p[5])}, ${q(p[6])})`).join(',\n  ');

const tail = `
-- ---------------------------------------------------------------------
-- 2. 文档 6.4 初始化数据（样例，正式值以合同为准）
-- ---------------------------------------------------------------------

-- 替身商品（卡产品 goods_id 指向这里）
INSERT INTO t_goods (id, product_type, name, price, status)
VALUES (1001, 2, '阳泉文旅权益年卡 2027', 98.00, 1);

${seed}

-- ---------------------------------------------------------------------
-- 3. 全局参数（文档附录 C）
-- ---------------------------------------------------------------------
INSERT INTO t_sys_param
  (param_key, param_name, param_value, value_type, min_value, max_value, description)
VALUES
  ${paramSql};
`;

const out = path.join(root, 'backend/src/main/resources/db/migration/V1__init.sql');
fs.mkdirSync(path.dirname(out), { recursive: true });
fs.writeFileSync(out, head + ddl + '\n\n' + tail);
const sql = fs.readFileSync(out, 'utf8');
console.log('written', out, 'bytes', Buffer.byteLength(sql), 'lines', sql.split('\n').length,
  '| CREATE TABLE', (sql.match(/CREATE TABLE/g) || []).length, '| INSERT INTO', (sql.match(/INSERT INTO/g) || []).length);

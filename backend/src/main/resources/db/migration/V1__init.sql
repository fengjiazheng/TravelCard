-- =====================================================================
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

-- 1. 卡产品（商品表只占类型、名称、价格、状态 4 个字段，其余配置在本表）
CREATE TABLE t_card_product (
  id                  BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '主键',
  goods_id            BIGINT UNSIGNED NOT NULL COMMENT '关联现有商品表 id',
  product_name        VARCHAR(64)     NOT NULL COMMENT '产品名称，如：阳泉文旅权益年卡 2027',
  valid_days          INT             NOT NULL DEFAULT 365 COMMENT '有效期天数（自然日，含起算当日）',
  realname_limit_days INT             NOT NULL DEFAULT 90  COMMENT '待实名有效期（天）',
  benefit_desc        TEXT            NULL     COMMENT '权益说明（购卡页展示，须与合同一致）',
  usage_rules         TEXT            NULL     COMMENT '使用规则文案',
  refund_rule_text    TEXT            NULL     COMMENT '退改规则文案（与 5.8 一致）',
  status              TINYINT         NOT NULL DEFAULT 1 COMMENT '1 上架 0 下架',
  sort                INT             NOT NULL DEFAULT 0 COMMENT '排序，越小越靠前',
  create_time         DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  update_time         DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (id),
  UNIQUE KEY uk_goods (goods_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='卡产品';

-- 2. 价格规则
CREATE TABLE t_price_rule (
  id            BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '主键',
  product_id    BIGINT UNSIGNED NOT NULL COMMENT '卡产品 id',
  channel_type  TINYINT         NOT NULL COMMENT '销售渠道 1 工会 2 市民 3 学生',
  price         DECIMAL(10,2)   NOT NULL COMMENT '单价（元）',
  min_qty       INT             NOT NULL DEFAULT 1  COMMENT '阶梯起订量',
  max_qty       INT             NOT NULL DEFAULT 0  COMMENT '阶梯上限，0 表示不限',
  stock_limit   INT             NOT NULL DEFAULT 0  COMMENT '限量，0 表示不限；学生卡 3000',
  sold_count    INT             NOT NULL DEFAULT 0  COMMENT '已售数量，下单原子自增，关闭 / 退款回补',
  start_time    DATETIME        NULL     COMMENT '生效开始时间',
  end_time      DATETIME        NULL     COMMENT '生效结束时间',
  status        TINYINT         NOT NULL DEFAULT 1 COMMENT '1 启用 0 停用（售罄自动置 0）',
  create_time   DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP,
  update_time   DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  KEY idx_product (product_id, channel_type, status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='价格规则';

-- 4. 订单扩展（现有订单表不改结构，卡业务字段全部挂在这里）
CREATE TABLE t_order_ext (
  id                  BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '主键',
  order_id            BIGINT UNSIGNED NOT NULL COMMENT '现有订单表 id',
  order_no            VARCHAR(32)     NOT NULL COMMENT '订单号（冗余，便于查询与幂等）',
  biz_type            TINYINT         NOT NULL DEFAULT 1 COMMENT '业务类型 1 购卡 2 续费 3 补差价',
  product_id          BIGINT UNSIGNED NOT NULL COMMENT '卡产品 id',
  price_rule_id       BIGINT UNSIGNED NULL     COMMENT '命中的价格规则 id',
  channel_type        TINYINT         NOT NULL DEFAULT 2 COMMENT '销售渠道 1 工会 2 市民 3 学生',
  channel_id          BIGINT UNSIGNED NULL     COMMENT '工会单位 id',
  card_qty            INT             NOT NULL DEFAULT 1 COMMENT '卡数量',
  card_id             BIGINT UNSIGNED NULL     COMMENT '续费 / 补差价对应的卡 id',
  source_order_id     BIGINT UNSIGNED NULL     COMMENT '补差价对应的原订单 id',
  no_refund_confirmed TINYINT         NOT NULL DEFAULT 0 COMMENT '是否已勾选「卡开出后不支持退款」1 是 0 否',
  refund_type         TINYINT         NOT NULL DEFAULT 0 COMMENT '退款类型 0 无 1 系统自动·未实名超期 2 系统自动·学生证驳回后 7 天未选 3 用户选择·学生证驳回后选退款 4 客服受理的例外',
  refund_status       TINYINT         NOT NULL DEFAULT 0 COMMENT '退款状态 0 无 1 客服受理中 2 待财务审核 3 待打款 4 已退款 5 已驳回',
  refund_amount       DECIMAL(10,2)   NULL     COMMENT '应退金额',
  refund_reason       VARCHAR(255)    NULL     COMMENT '申请原因 / 受理意见 / 驳回原因',
  refund_apply_time   DATETIME        NULL     COMMENT '申请时间',
  refund_audit_time   DATETIME        NULL     COMMENT '财务审核时间',
  refund_finish_time  DATETIME        NULL     COMMENT '退款完成时间',
  refund_out_no       VARCHAR(32)     NULL     COMMENT '微信退款单号 out_refund_no，幂等键',
  student_deadline    DATETIME        NULL     COMMENT '学生证驳回后的 7 天处理截止时间',
  invoice_type        TINYINT         NOT NULL DEFAULT 1 COMMENT '发票抬头 1 个人 2 单位',
  invoice_title       VARCHAR(128)    NULL     COMMENT '发票抬头',
  invoice_tax_no      VARCHAR(32)     NULL     COMMENT '纳税人识别号',
  create_time         DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP,
  update_time         DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  UNIQUE KEY uk_order (order_id),
  KEY idx_card (card_id),
  KEY idx_refund (refund_status, refund_type)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='订单扩展';

-- 5. 卡实例
CREATE TABLE t_card (
  id                BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '主键，同时用于生成卡号序列',
  card_no           VARCHAR(20)     NOT NULL COMMENT '卡号：YQ + 开卡年份后两位 + 8 位序列，如 YQ2600001234',
  product_id        BIGINT UNSIGNED NOT NULL COMMENT '卡产品 id',
  order_id          BIGINT UNSIGNED NULL     COMMENT '来源订单（自购 / 续费）；批量开卡为空',
  seq_no            INT             NOT NULL DEFAULT 1 COMMENT '同一订单内的卡序号，防重复开卡',
  channel_order_id  BIGINT UNSIGNED NULL     COMMENT '来源团购单（兑换码 / 批量开卡）',
  channel_id        BIGINT UNSIGNED NULL     COMMENT '工会单位 id',
  channel_type      TINYINT         NOT NULL DEFAULT 2 COMMENT '销售渠道 1 工会 2 市民 3 学生',
  source_type       TINYINT         NOT NULL DEFAULT 1 COMMENT '卡来源 1 个人自购 2 兑换码 3 批量开卡',
  holder_id         BIGINT UNSIGNED NULL     COMMENT '实名人 id，未实名为空',
  status            TINYINT         NOT NULL DEFAULT 0 COMMENT '0 待实名 1 有效 2 已过期 3 已冻结 4 已退款 5 审核中 6 已作废',
  realname_deadline DATE            NULL     COMMENT '待实名截止日 = 开卡 / 领取日 + 90 天',
  start_date        DATE            NULL     COMMENT '有效期起算日（自购 = 激活日；兑换码 = 领取日；批量开卡 = 开卡日）',
  activate_time     DATETIME        NULL     COMMENT '实名激活时间',
  expire_date       DATE            NULL     COMMENT '到期日 = start_date + 364 天；续费时更新',
  verify_count      INT             NOT NULL DEFAULT 0 COMMENT '累计核销次数，核销 +1、撤销 -1',
  settled_amount    DECIMAL(10,2)   NULL     COMMENT '预留：二期实时计费用，本期不写',
  last_verify_time  DATETIME        NULL     COMMENT '最后一次核销时间',
  freeze_reason     VARCHAR(100)    NULL     COMMENT '最近一次冻结原因',
  version           INT             NOT NULL DEFAULT 0 COMMENT '乐观锁版本号',
  create_time       DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP,
  update_time       DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  UNIQUE KEY uk_card_no (card_no),
  UNIQUE KEY uk_order_seq (order_id, seq_no),
  KEY idx_holder (holder_id),
  KEY idx_expire (status, expire_date),
  KEY idx_realname (status, realname_deadline),
  KEY idx_channel_order (channel_order_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='卡实例';

-- 6. 实名信息（敏感信息加密存储）
CREATE TABLE t_card_holder (
  id                   BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '主键',
  real_name            VARCHAR(128)    NOT NULL COMMENT '姓名（AES-256 加密存储）',
  id_card_enc          VARCHAR(256)    NOT NULL COMMENT '身份证号密文（AES-256，含 IV）',
  id_card_hash         CHAR(64)        NOT NULL COMMENT '身份证号 SHA-256 摘要，用于唯一性校验、去重与行锁',
  id_card_head         CHAR(4)         NOT NULL COMMENT '前 4 位明文，仅用于展示「1403 ********** 1234」',
  id_card_tail         CHAR(4)         NOT NULL COMMENT '后 4 位明文，用于展示与客服检索',
  mobile               VARCHAR(128)    NOT NULL COMMENT '手机号（AES-256 加密存储）',
  mobile_tail          CHAR(4)         NOT NULL COMMENT '手机号后 4 位，用于检索',
  holder_type          TINYINT         NOT NULL DEFAULT 1 COMMENT '1 成人 2 学生 3 儿童',
  verify_status        TINYINT         NOT NULL DEFAULT 1 COMMENT '学生证核验 0 待审 1 通过 2 驳回（非学生卡恒为 1）',
  verify_img           VARCHAR(512)    NULL     COMMENT '学生证照片 URL（多张逗号分隔），私有桶',
  verify_time          DATETIME        NULL     COMMENT '审核时间',
  verify_reject_reason VARCHAR(100)    NULL     COMMENT '驳回原因',
  auth_status          TINYINT         NOT NULL DEFAULT 1 COMMENT '个人信息授权 1 已同意 0 已撤回',
  auth_time            DATETIME        NULL     COMMENT '单独同意《个人信息处理授权》的时间',
  delete_status        TINYINT         NOT NULL DEFAULT 0 COMMENT '删除申请 0 正常 1 删除申请中 2 已删除',
  openid               VARCHAR(64)     NULL     COMMENT '绑定微信 openid',
  create_time          DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP,
  update_time          DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  UNIQUE KEY uk_id_card_hash (id_card_hash),
  KEY idx_mobile_tail (mobile_tail),
  KEY idx_openid (openid)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='实名信息';

-- 7. 商户（景区）
CREATE TABLE t_merchant (
  id             BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '主键',
  merchant_name  VARCHAR(64)     NOT NULL COMMENT '商户 / 景区名称',
  merchant_type  TINYINT         NOT NULL DEFAULT 1 COMMENT '1 景区 2 餐饮 3 住宿 4 娱乐 5 购物（本期只有 1）',
  tier           VARCHAR(2)      NOT NULL DEFAULT 'B' COMMENT '档位 A / B / C / D',
  region_name    VARCHAR(32)     NULL     COMMENT '区域，如 平定县 / 盂县 / 郊区',
  address        VARCHAR(255)    NULL     COMMENT '地址',
  lng            DECIMAL(10,6)   NULL     COMMENT '经度，导航用',
  lat            DECIMAL(10,6)   NULL     COMMENT '纬度，导航用',
  open_time      VARCHAR(64)     NULL     COMMENT '开放时间文案',
  phone          VARCHAR(20)     NULL     COMMENT '景区电话',
  cover_imgs     VARCHAR(1024)   NULL     COMMENT '图片 URL，逗号分隔',
  intro          TEXT            NULL     COMMENT '简介',
  sort           INT             NOT NULL DEFAULT 0 COMMENT '排序',
  status         TINYINT         NOT NULL DEFAULT 1 COMMENT '1 启用 0 停用',
  create_time    DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP,
  update_time    DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  KEY idx_region (region_name, status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='商户';

-- 8. 权益配置（商户 × 卡产品）
CREATE TABLE t_benefit (
  id                     BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '主键',
  merchant_id            BIGINT UNSIGNED NOT NULL COMMENT '商户 id',
  product_id             BIGINT UNSIGNED NOT NULL COMMENT '卡产品 id',
  benefit_type           TINYINT         NOT NULL DEFAULT 1 COMMENT '1 免首道门票 2 折扣 3 免费体验',
  discount_rate          DECIMAL(5,2)    NULL     COMMENT '折扣率（benefit_type=2 时用，如 0.80）',
  limit_per_day          INT             NOT NULL DEFAULT 1 COMMENT '每日限次',
  limit_per_year         INT             NOT NULL DEFAULT 0 COMMENT '年度限次，0 表示不限',
  exclude_dates          JSON            NULL     COMMENT '不可用日期段，如 ["10-01~10-07"]',
  settle_price           DECIMAL(10,2)   NOT NULL DEFAULT 0 COMMENT '结算单价（元 / 次），签合同时锁定；D 档填合同约定的按次金额',
  valid_from             DATE            NULL     COMMENT '权益有效开始日',
  valid_to               DATE            NULL     COMMENT '权益有效结束日',
  benefit_desc           VARCHAR(255)    NULL     COMMENT '持卡人端展示的权益说明',
  change_order_no        VARCHAR(32)     NULL     COMMENT '最近一次单价变更的单号',
  change_effective_date  DATE            NULL     COMMENT '最近一次单价变更的生效日期',
  status                 TINYINT         NOT NULL DEFAULT 1 COMMENT '1 启用 0 停用',
  create_time            DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP,
  update_time            DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  UNIQUE KEY uk_merchant_product (merchant_id, product_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='权益配置';

-- 9. 核销记录（结算依据，永不删除）
CREATE TABLE t_verify_record (
  id                BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '主键',
  card_id           BIGINT UNSIGNED NOT NULL COMMENT '卡 id',
  card_no           VARCHAR(20)     NOT NULL COMMENT '冗余卡号，结算导出用',
  holder_mask       VARCHAR(8)      NULL     COMMENT '核销时的脱敏姓名快照，结算导出用',
  merchant_id       BIGINT UNSIGNED NOT NULL COMMENT '商户 id',
  merchant_name     VARCHAR(64)     NOT NULL COMMENT '冗余商户名，避免结算时联表',
  account_id        BIGINT UNSIGNED NOT NULL DEFAULT 0 COMMENT '核销员账号 id；后台补录为 0',
  verify_time       DATETIME        NOT NULL COMMENT '核销时间（补录时为实际核销时间）',
  verify_date       DATE            NOT NULL COMMENT '核销日期；撤销后保留原值',
  verify_type       TINYINT         NOT NULL DEFAULT 1 COMMENT '1 扫码 2 手输卡号 3 后台补录',
  code_slice        BIGINT          NULL     COMMENT '动态码时间片，追溯用；手输为空',
  request_id        VARCHAR(64)     NOT NULL COMMENT '幂等键（客户端 UUID；补录由后台生成）',
  status            TINYINT         NOT NULL DEFAULT 1 COMMENT '1 有效 2 已撤销',
  cancel_time       DATETIME        NULL     COMMENT '撤销时间',
  cancel_reason     VARCHAR(100)    NULL     COMMENT '撤销原因（误扫 / 未入园 / 设备故障）',
  active_date       DATE            NULL     COMMENT '唯一索引组成部分：有效记录 = verify_date，撤销后置 NULL 释放占位',
  settle_price      DECIMAL(10,2)   NOT NULL DEFAULT 0 COMMENT '核销时的结算单价快照（取自 t_benefit.settle_price），结算按此计算',
  cap_flag          TINYINT         NULL     COMMENT '预留：二期实时计费用，本期不写',
  settle_exclude    TINYINT         NOT NULL DEFAULT 0 COMMENT '逐笔复核 0 计费 1 不计费',
  exclude_reason    VARCHAR(100)    NULL     COMMENT '不计费原因',
  exclude_time      DATETIME        NULL     COMMENT '复核时间',
  statement_id      BIGINT UNSIGNED NULL     COMMENT '所属结算单 id',
  settle_status     TINYINT         NOT NULL DEFAULT 0 COMMENT '0 未结算 1 已结算',
  supplement_reason VARCHAR(100)    NULL     COMMENT '补录原因（verify_type=3 时必填）',
  ip                VARCHAR(45)     NULL     COMMENT '核销端 IP，复核用',
  create_time       DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  UNIQUE KEY uk_card_merchant_active (card_id, merchant_id, active_date),
  UNIQUE KEY uk_request (request_id),
  KEY idx_merchant_date (merchant_id, verify_date),
  KEY idx_statement (statement_id, status, settle_exclude),
  KEY idx_card_time (card_id, verify_time)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='核销记录';

-- 10. 核销端账号（检票员 / 景区管理员，统一由运营创建）
CREATE TABLE t_verify_account (
  id              BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '主键',
  account         VARCHAR(32)     NOT NULL COMMENT '登录账号，4~20 位字母数字',
  pwd_hash        VARCHAR(128)    NOT NULL COMMENT '密码哈希（bcrypt / password_hash）',
  real_name       VARCHAR(32)     NOT NULL COMMENT '姓名',
  merchant_id     BIGINT UNSIGNED NOT NULL COMMENT '绑定唯一景区；服务端据此强制校验',
  role            TINYINT         NOT NULL DEFAULT 1 COMMENT '1 检票员 2 景区管理员',
  status          TINYINT         NOT NULL DEFAULT 1 COMMENT '1 启用 0 停用',
  pwd_changed     TINYINT         NOT NULL DEFAULT 0 COMMENT '是否已修改初始密码；为 0 时登录后强制改密',
  token_version   INT             NOT NULL DEFAULT 0 COMMENT '改密 / 停用 / 重置后 +1，使旧 token 失效',
  fail_count      INT             NOT NULL DEFAULT 0 COMMENT '连续登录失败次数',
  lock_until      DATETIME        NULL     COMMENT '锁定截止时间',
  last_login_time DATETIME        NULL     COMMENT '最近登录时间',
  last_login_ip   VARCHAR(45)     NULL     COMMENT '最近登录 IP',
  create_by       BIGINT UNSIGNED NULL     COMMENT '创建人（后台账号 id）',
  create_time     DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP,
  update_time     DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  UNIQUE KEY uk_account (account),
  KEY idx_merchant (merchant_id, status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='核销端账号';

-- 11. 渠道单位（本期只有工会）
CREATE TABLE t_channel (
  id                 BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '主键',
  channel_name       VARCHAR(64)     NOT NULL COMMENT '单位名称',
  unit_type          TINYINT         NOT NULL DEFAULT 1 COMMENT '1 工会 2 企业 3 学校 4 社区',
  contact_name       VARCHAR(32)     NULL     COMMENT '经办人姓名',
  contact_mobile     VARCHAR(128)    NOT NULL COMMENT '经办人手机号（AES-256 加密存储）',
  contact_mobile_tail CHAR(4)        NOT NULL COMMENT '经办人手机号后 4 位，用于检索',
  invite_code        VARCHAR(16)     NOT NULL COMMENT '入口链接邀请码，如 YQGH001',
  status             TINYINT         NOT NULL DEFAULT 1 COMMENT '1 启用 0 停用',
  remark             VARCHAR(255)    NULL     COMMENT '备注',
  create_time        DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP,
  update_time        DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  UNIQUE KEY uk_invite_code (invite_code),
  KEY idx_mobile_tail (contact_mobile_tail)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='渠道单位';

-- 12. 团购单
CREATE TABLE t_channel_order (
  id                 BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '主键',
  order_no           VARCHAR(24)     NOT NULL COMMENT '团购单号，如 GH20261126001',
  channel_id         BIGINT UNSIGNED NOT NULL COMMENT '渠道单位 id',
  channel_name       VARCHAR(64)     NOT NULL COMMENT '冗余单位名称',
  product_id         BIGINT UNSIGNED NOT NULL COMMENT '卡产品 id',
  card_qty           INT             NOT NULL COMMENT '卡量',
  unit_price         DECIMAL(10,2)   NOT NULL COMMENT '阶梯单价',
  total_amount       DECIMAL(12,2)   NOT NULL COMMENT '订单金额',
  deliver_mode       TINYINT         NOT NULL DEFAULT 1 COMMENT '发放模式 1 兑换码 2 名单开卡',
  source             TINYINT         NOT NULL DEFAULT 1 COMMENT '来源 1 工会 H5 自助下单 2 运营后台代下单',
  status             TINYINT         NOT NULL DEFAULT 0 COMMENT '0 待提交 1 待付款 2 执行中 3 已完成 4 已取消',
  pay_type           TINYINT         NOT NULL DEFAULT 1 COMMENT '1 对公转账',
  pay_status         TINYINT         NOT NULL DEFAULT 0 COMMENT '付款状态 0 待付款 1 已确认',
  pay_time           DATETIME        NULL     COMMENT '收款确认时间',
  pay_amount         DECIMAL(12,2)   NULL     COMMENT '实收金额',
  pay_voucher        VARCHAR(512)    NULL     COMMENT '回单 / 流水凭证 URL',
  contract_file_url  VARCHAR(512)    NULL     COMMENT '盖章合同扫描件 URL',
  invoice_title      VARCHAR(128)    NULL     COMMENT '发票抬头',
  invoice_tax_no     VARCHAR(32)     NULL     COMMENT '税号',
  invoice_type       TINYINT         NOT NULL DEFAULT 1 COMMENT '1 增值税专用发票 2 普通发票',
  invoice_status     TINYINT         NOT NULL DEFAULT 0 COMMENT '0 未开 1 已开',
  redeem_expire_date DATE            NULL     COMMENT '兑换码兑换截止日',
  activated_count    INT             NOT NULL DEFAULT 0 COMMENT '已激活卡数（统计用）',
  remark             VARCHAR(255)    NULL     COMMENT '备注（如线下合同号）',
  create_time        DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP,
  update_time        DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  UNIQUE KEY uk_order_no (order_no),
  KEY idx_channel (channel_id, status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='团购单';

-- 13. 兑换码
CREATE TABLE t_redeem_code (
  id                BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '主键',
  code              CHAR(12)        NOT NULL COMMENT '12 位兑换码，字符集去掉 O I L 与 0 1',
  channel_order_id  BIGINT UNSIGNED NOT NULL COMMENT '所属团购单 id',
  product_id        BIGINT UNSIGNED NOT NULL COMMENT '可兑换的卡产品 id',
  batch_no          VARCHAR(20)     NOT NULL COMMENT '生成批次号',
  status            TINYINT         NOT NULL DEFAULT 0 COMMENT '0 未使用 1 已使用 2 已作废',
  card_id           BIGINT UNSIGNED NULL     COMMENT '兑换后生成的卡 id',
  expire_time       DATETIME        NOT NULL COMMENT '兑换截止时间',
  used_time         DATETIME        NULL     COMMENT '兑换时间',
  invalid_time      DATETIME        NULL     COMMENT '作废时间',
  invalid_reason    VARCHAR(100)    NULL     COMMENT '作废原因（超兑换截止 / 领取后 90 天未实名 / 运营作废）',
  create_time       DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  UNIQUE KEY uk_code (code),
  KEY idx_order (channel_order_id, status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='兑换码';

-- 14. 结算单（月 × 商户，一张单多个版本）
CREATE TABLE t_settle_statement (
  id                    BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '主键',
  merchant_id           BIGINT UNSIGNED NOT NULL COMMENT '商户 id',
  merchant_name         VARCHAR(64)     NOT NULL COMMENT '冗余商户名',
  settle_month          CHAR(7)         NOT NULL COMMENT '结算月份，如 2026-11',
  version               INT             NOT NULL DEFAULT 1 COMMENT '重出单版本号，红字冲减重出后 +1',
  verify_count          INT             NOT NULL DEFAULT 0 COMMENT '当月有效核销次数',
  unit_price            DECIMAL(10,2)   NOT NULL DEFAULT 0 COMMENT '出单时的合同单价快照',
  count_amount          DECIMAL(12,2)   NOT NULL DEFAULT 0 COMMENT '按次金额 = Σ 核销记录单价快照',
  adjust_amount         DECIMAL(12,2)   NOT NULL DEFAULT 0 COMMENT '红字冲减合计（≤ 0）',
  cap_deduction         DECIMAL(12,2)   NOT NULL DEFAULT 0 COMMENT '封顶核减合计（≤ 0），财务确认后写入',
  payable_amount        DECIMAL(12,2)   NOT NULL DEFAULT 0 COMMENT '应结金额 = count_amount + adjust_amount + cap_deduction',
  status                TINYINT         NOT NULL DEFAULT 0 COMMENT '0 草稿 1 待确认 2 已确认 3 已付款 4 有异议',
  confirm_type          TINYINT         NULL     COMMENT '确认方式 1 主动确认 2 逾期默认确认',
  confirm_time          DATETIME        NULL     COMMENT '确认时间',
  confirm_deadline      DATE            NOT NULL COMMENT '确认截止日：首次出单为结算月份次月 10 日；重出单为重出日 + 5 天',
  objection_reason      VARCHAR(255)    NULL     COMMENT '最近一次异议原因',
  objection_time        DATETIME        NULL     COMMENT '最近一次异议时间',
  objection_record_ids  JSON            NULL     COMMENT '异议涉及的核销记录 id 数组',
  review_rounds         INT             NOT NULL DEFAULT 0 COMMENT '复核轮次，最多 2 轮',
  pay_time              DATETIME        NULL     COMMENT '付款时间',
  pay_voucher           VARCHAR(512)    NULL     COMMENT '付款回单 URL',
  remark                VARCHAR(255)    NULL     COMMENT '备注（如「转线下协商」）',
  create_time           DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP,
  update_time           DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  UNIQUE KEY uk_merchant_month (merchant_id, settle_month)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='结算单';

-- 15. 结算明细行（只追加，不删除）
CREATE TABLE t_settle_item (
  id                BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '主键',
  statement_id      BIGINT UNSIGNED NOT NULL COMMENT '所属结算单 id',
  verify_record_id  BIGINT UNSIGNED NULL     COMMENT '对应核销记录 id；封顶核减汇总行为空',
  item_type         TINYINT         NOT NULL DEFAULT 1 COMMENT '1 核销明细 2 红字冲减 3 封顶核减',
  version           INT             NOT NULL DEFAULT 1 COMMENT '产生该行的结算单版本号',
  card_id           BIGINT UNSIGNED NULL     COMMENT '卡 id',
  card_no_tail      CHAR(4)         NULL     COMMENT '卡号后 4 位',
  holder_mask       VARCHAR(8)      NULL     COMMENT '脱敏姓名',
  verify_time       DATETIME        NULL     COMMENT '核销时间',
  qty               INT             NOT NULL DEFAULT 1 COMMENT '数量',
  unit_price        DECIMAL(10,2)   NOT NULL DEFAULT 0 COMMENT '单价',
  amount            DECIMAL(12,2)   NOT NULL DEFAULT 0 COMMENT '金额；红字冲减与封顶核减为负数',
  remark            VARCHAR(255)    NULL     COMMENT '原因（如「同设备短时多笔」「单卡累计超 33.30」）',
  create_time       DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  KEY idx_statement (statement_id, item_type),
  KEY idx_record (verify_record_id),
  KEY idx_card (card_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='结算明细';

-- 16. 全局参数
CREATE TABLE t_sys_param (
  id            BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '主键',
  param_key     VARCHAR(64)     NOT NULL COMMENT '参数键，如 card.cap_amount',
  param_name    VARCHAR(64)     NOT NULL COMMENT '参数名称',
  param_value   VARCHAR(255)    NOT NULL COMMENT '参数值（统一按字符串存储，按 value_type 解析）',
  value_type    TINYINT         NOT NULL DEFAULT 1 COMMENT '1 数字 2 文本 3 日期 4 JSON',
  min_value     DECIMAL(12,2)   NULL     COMMENT '取值下限（数字型）',
  max_value     DECIMAL(12,2)   NULL     COMMENT '取值上限（数字型）',
  description   VARCHAR(255)    NULL     COMMENT '说明',
  update_by     BIGINT UNSIGNED NULL     COMMENT '最近修改人（后台账号 id）',
  update_time   DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  create_time   DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  UNIQUE KEY uk_param_key (param_key)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='全局参数';

-- 17. 审计日志（只追加）
CREATE TABLE t_audit_log (
  id            BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '主键',
  operator_type TINYINT         NOT NULL COMMENT '1 后台用户 2 核销端账号 3 系统（定时任务）',
  operator_id   BIGINT UNSIGNED NOT NULL DEFAULT 0 COMMENT '操作人 id；系统为 0',
  operator_name VARCHAR(32)     NOT NULL COMMENT '操作人姓名',
  action        VARCHAR(32)     NOT NULL COMMENT '动作：freeze / extend / reissue / rebind / refund_accept / refund_audit / supplement / review / cap_confirm / regenerate / confirm / pay / param_change / account_* …',
  target_type   VARCHAR(32)     NOT NULL COMMENT '对象类型：card / order / verify_record / statement / param / account …',
  target_id     VARCHAR(64)     NOT NULL COMMENT '对象 id',
  before_json   JSON            NULL     COMMENT '变更前（敏感字段脱敏）',
  after_json    JSON            NULL     COMMENT '变更后（敏感字段脱敏）',
  summary       VARCHAR(255)    NULL     COMMENT '摘要',
  trace_id      VARCHAR(64)     NULL     COMMENT '链路追踪 id',
  ip            VARCHAR(45)     NULL     COMMENT '操作 IP',
  create_time   DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  KEY idx_time (create_time),
  KEY idx_target (target_type, target_id),
  KEY idx_operator (operator_id, create_time)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='审计日志';


-- ---------------------------------------------------------------------
-- 2. 文档 6.4 初始化数据（样例，正式值以合同为准）
-- ---------------------------------------------------------------------

-- 替身商品（卡产品 goods_id 指向这里）
INSERT INTO t_goods (id, product_type, name, price, status)
VALUES (1001, 2, '阳泉文旅权益年卡 2027', 98.00, 1);

-- 卡产品（goods_id 以现有商品表实际 id 为准）
INSERT INTO t_card_product (goods_id, product_name, valid_days, realname_limit_days, status, sort)
VALUES (1001, '阳泉文旅权益年卡 2027', 365, 90, 1, 1);

-- 价格规则
INSERT INTO t_price_rule (product_id, channel_type, price, min_qty, max_qty, stock_limit, status) VALUES
 (1, 2,  98.00,     1,      0,     0, 1),     -- 市民
 (1, 1,  93.00,     1,  99999,     0, 1),     -- 工会：不足 1 万张
 (1, 1,  88.00, 10000,      0,     0, 1),     -- 工会：1 万张及以上
 (1, 3,  49.00,     1,      0,  3000, 1);     -- 学生（限量 3000）

-- 景区与权益（结算单价为样例，以合同为准）
INSERT INTO t_merchant (id, merchant_name, merchant_type, tier, region_name, status, sort) VALUES
 (1, '娘子关景区', 1, 'A', '平定县', 1, 1),
 (2, '藏山景区',   1, 'A', '盂县',   1, 2),
 (3, '冠山景区',   1, 'B', '平定县', 1, 3),
 (4, '固关长城',   1, 'B', '平定县', 1, 4),
 (5, '翠枫山',     1, 'B', '郊区',   1, 5),
 (6, '大汖温泉',   1, 'D', '盂县',   1, 6);

INSERT INTO t_benefit (merchant_id, product_id, benefit_type, limit_per_day, limit_per_year, exclude_dates, settle_price, status) VALUES
 (1, 1, 1, 1, 0, '["10-01~10-07"]', 25.00, 1),
 (2, 1, 1, 1, 0, '["10-01~10-07"]', 25.00, 1),
 (3, 1, 1, 1, 0, NULL,              18.00, 1),
 (4, 1, 1, 1, 0, NULL,              18.00, 1),
 (5, 1, 1, 1, 0, NULL,              18.00, 1),
 (6, 1, 2, 1, 0, NULL,              30.00, 1);   -- D 档：持卡享 8 折，按合同约定金额 / 次结算

-- ---------------------------------------------------------------------
-- 3. 全局参数（文档附录 C）
-- ---------------------------------------------------------------------
INSERT INTO t_sys_param
  (param_key, param_name, param_value, value_type, min_value, max_value, description)
VALUES
  ('card.cap_amount', '单卡年度封顶', '33.30', 1, '0.00', '9999.00', '结算时按此计算超封顶清单与建议核减额（合同约定，慎改）'),
  ('card.per_id_limit', '一证持卡上限', '2', 1, '1', '5', '实名与批量开卡时的名额校验；不追溯'),
  ('card.realname_limit_days', '待实名期限', '90', 1, '1', '365', '开卡 / 领取日起算；个人卡到期退款、兑换码卡到期作废；不追溯'),
  ('card.unrealname_remind_days', '未实名提醒日', '30', 1, '1', '90', '第 30 天提醒，另在第 80 天再提醒一次'),
  ('code.ttl_seconds', '动态码周期', '30', 1, '15', '120', '与前端倒计时、H5 解码超时联动'),
  ('code.accept_slices', '动态码容差片数', '1', 1, '0', '2', '接受前后各 N 个时间片'),
  ('verify.cancel_minutes', '撤销时限', '10', 1, '1', '60', '仅核销员本人、核销后 N 分钟内'),
  ('verify.alert_per_minute', '刷单告警阈值', '20', 1, '5', '200', '同账号 1 分钟内核销超过 N 笔告警'),
  ('verify.supplement_max_days', '补录最远天数', '30', 1, '1', '90', '补录的实际核销时间不得早于 N 天前'),
  ('settle.generate_day', '结算出单日', '2', 1, '1', '5', '每月 N 日 02:00 出上月结算单（草稿）'),
  ('settle.finance_confirm_day', '财务确认核减截止日', '3', 1, '1', '8', '财务须在该日前确认封顶核减（提醒用）'),
  ('settle.confirm_deadline_day', '景区确认截止日', '10', 1, '5', '20', '结算月份次月 N 日 24:00 前确认或提异议，逾期默认确认（合同条款）'),
  ('settle.remind_day', '确认提醒日', '8', 1, '1', '15', '该日 10:00 短信提醒未确认的景区'),
  ('settle.reissue_confirm_days', '重出单确认期', '5', 1, '1', '15', '重出单后景区的确认天数'),
  ('settle.max_review_rounds', '最多复核轮次', '2', 1, '1', '5', '超过后转线下协商，结算单挂起'),
  ('settle.objection_handle_days', '异议复核时限', '3', 1, '1', '10', '运营复核的承诺工作日（通知文案用）'),
  ('student.decide_days', '学生证驳回处理期', '7', 1, '1', '30', '驳回后 N 天内二选一，逾期自动全额退款；不追溯'),
  ('redeem.expire_default', '兑换码默认截止', 'next-year-03-31', 2, NULL, NULL, '生成兑换码时的默认兑换截止日，可在生成时单独指定'),
  ('redeem.length', '兑换码长度', '12', 1, '8', '16', '改动只影响新生成的码'),
  ('renew.before_days', '续费入口提前开放', '30', 1, '0', '90', '到期前 N 天显示续费入口'),
  ('account.pwd_min_len', '核销端密码最小长度', '8', 1, '6', '32', '须同时含字母和数字'),
  ('account.pwd_max_len', '核销端密码最大长度', '20', 1, '6', '32', '须同时含字母和数字'),
  ('account.lock_fail_count', '登录锁定失败次数', '5', 1, '3', '10', '连续失败 N 次锁定'),
  ('account.lock_minutes', '登录锁定分钟数', '15', 1, '5', '60', '锁定 M 分钟'),
  ('target.cards.union', '工作台渠道目标·工会', '20000', 1, '0', '99999999', '工作台「渠道进度」的目标值'),
  ('target.cards.citizen', '工作台渠道目标·市民', '7000', 1, '0', '99999999', '工作台「渠道进度」的目标值'),
  ('target.cards.student', '工作台渠道目标·学生', '3000', 1, '0', '99999999', '工作台「渠道进度」的目标值'),
  ('pay.company_account', '对公收款账户', '{"name":"阳泉文旅卡运营有限公司","bank":"中国工商银行阳泉分行营业室","account":"0409 0000 0000 0000"}', 4, NULL, NULL, '户名 / 开户行 / 账号，G2 收款信息展示');

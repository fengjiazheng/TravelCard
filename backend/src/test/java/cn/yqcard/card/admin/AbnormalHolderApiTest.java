package cn.yqcard.card.admin;

import cn.yqcard.card.CardStatus;
import cn.yqcard.card.entity.CardEntity;
import cn.yqcard.card.mapper.CardHolderMapper;
import cn.yqcard.card.service.HolderService;
import cn.yqcard.common.ErrorCode;
import cn.yqcard.framework.spi.SpiModels.CardBrief;
import cn.yqcard.platform.notify.NotifyService;
import cn.yqcard.trade.TradeCardTestBase;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 后台「异常实名」（第五轮契约 A）：撤回授权 / 删除申请中的持卡人列表（脱敏、kind 筛选），
 * 办结删除 = 先短信通知 → 实名信息匿名化 → 审计；卡不动且核销仍被 3014 拦截；工作台待办减 1。
 */
class AbnormalHolderApiTest extends TradeCardTestBase {
    private static final String BASE = "/api/v1/admin/holders";
    private static final String NAME = "张三丰";
    /** 每个持卡人一个手机号；短信发码按「尾号 + 场景」限 1 次 / 分钟，尾号必须不同。 */
    private static final AtomicLong MOBILE_SEQ = new AtomicLong(46000000);

    @Autowired
    private CardHolderMapper holderMapper;

    private record Holder(String user, long userId, String token, long cardId, long holderId, String idCard,
                          String mobile) {
    }

    private static String mobile() {
        return "139" + String.format("%08d", MOBILE_SEQ.incrementAndGet() % 100000000);
    }

    /** 实名一张有效卡（姓名「张三丰」），返回用户 / 卡 / 实名行。 */
    private Holder realnamed(String tag, int holderType) throws Exception {
        String user = "ab-" + tag;
        String token = userToken(user);
        long userId = userId(user);
        String idCard = newIdCard();
        String mobile = mobile();
        long cardId = newActiveCard(userId, CardStatus.CHANNEL_CITIZEN, NAME, idCard, mobile);
        long holderId = card(cardId).getHolderId();
        if (holderType != CardStatus.HOLDER_ADULT) {
            jdbc.update("UPDATE t_card_holder SET holder_type = ? WHERE id = ?", holderType, holderId);
        }
        return new Holder(user, userId, token, cardId, holderId, idCard, mobile);
    }

    /** 走 #21 撤回授权 → auth_status = 0。 */
    private Holder revoked(String tag) throws Exception {
        Holder h = realnamed(tag, CardStatus.HOLDER_ADULT);
        data(post("/api/v1/holder/privacy/revoke", Map.of("requestId", "rk-" + tag()), h.token()));
        assertThat(holderField(h, "auth_status")).isEqualTo(CardStatus.AUTH_REVOKED);
        return h;
    }

    /** 走发码 + #22 申请删除 → delete_status = 1。 */
    private Holder deleting(String tag, int holderType) throws Exception {
        Holder h = realnamed(tag, holderType);
        data(post("/api/v1/holder/privacy/sms", Map.of("requestId", "sms-" + tag()), h.token()));
        data(post("/api/v1/holder/privacy/delete-apply",
                Map.of("smsCode", "123456", "requestId", "del-" + tag()), h.token()));
        assertThat(holderField(h, "delete_status")).isEqualTo(CardStatus.DELETE_APPLYING);
        return h;
    }

    private Object holderField(Holder h, String column) {
        return holderRow(h.holderId()).get(column);
    }

    private Map<String, Object> holderRow(long holderId) {
        return jdbc.queryForMap("SELECT * FROM t_card_holder WHERE id = ?", holderId);
    }

    private static JsonNode item(JsonNode page, Holder h) {
        for (JsonNode node : page.get("list")) {
            if (node.get("holderId").asLong() == h.holderId()) {
                return node;
            }
        }
        throw new AssertionError("列表里没有持卡人 " + h.holderId() + "：" + page);
    }

    private long todoCount(String admin, String type) throws Exception {
        for (JsonNode todo : data(get("/api/v1/admin/dashboard", admin)).get("todos")) {
            if (type.equals(todo.get("type").asText())) {
                return todo.get("count").asLong();
            }
        }
        throw new AssertionError("工作台待办里没有 " + type);
    }

    private void assertMasks(JsonNode node, Holder h) {
        assertThat(node.get("realNameMask").asText()).isEqualTo("张 *");
        assertThat(node.get("idCardMask").asText())
                .isEqualTo(h.idCard().substring(0, 4) + " ********** " + h.idCard().substring(14));
        assertThat(node.get("mobileMask").asText())
                .isEqualTo(h.mobile().substring(0, 3) + " **** " + h.mobile().substring(7));
        assertThat(node.get("cards")).hasSize(1);
        JsonNode c = node.get("cards").get(0);
        assertThat(c.get("cardId").asLong()).isEqualTo(h.cardId());
        assertThat(c.get("cardNoTail").asText()).isEqualTo(card(h.cardId()).getCardNo().substring(8));
        assertThat(c.get("status").asInt()).isEqualTo(CardStatus.ACTIVE);
        assertThat(c.get("statusName").asText()).isEqualTo("有效");
    }

    @Test
    void listReturnsRevokedAndDeletingHoldersWithMasks() throws Exception {
        Holder revoked = revoked("rv");
        Holder deleting = deleting("dl", CardStatus.HOLDER_STUDENT);
        // 同时撤回授权又在删除申请中：kind 记为「删除申请」，revoked = true
        Holder both = deleting("both", CardStatus.HOLDER_CHILD);
        data(post("/api/v1/holder/privacy/revoke", Map.of("requestId", "rk-" + tag()), both.token()));
        // 正常持卡人不出现
        realnamed("normal", CardStatus.HOLDER_ADULT);
        // 按 update_time 倒序：revoked 最新，deleting 其次，both 最早
        LocalDateTime base = LocalDateTime.now().withNano(0);
        jdbc.update("UPDATE t_card_holder SET update_time = ? WHERE id = ?", base.minusHours(1), revoked.holderId());
        jdbc.update("UPDATE t_card_holder SET update_time = ? WHERE id = ?", base.minusHours(2), deleting.holderId());
        jdbc.update("UPDATE t_card_holder SET update_time = ? WHERE id = ?", base.minusHours(3), both.holderId());
        String ops = adminLogin("ops01");

        JsonNode all = data(get(BASE + "/abnormal", ops));
        assertThat(all.get("total").asLong()).isEqualTo(3);
        assertThat(all.get("list").findValuesAsText("holderId")).containsExactly(
                String.valueOf(revoked.holderId()), String.valueOf(deleting.holderId()), String.valueOf(both.holderId()));

        JsonNode rv = item(all, revoked);
        assertMasks(rv, revoked);
        assertThat(rv.get("kind").asInt()).isEqualTo(AbnormalHolderService.KIND_REVOKED);
        assertThat(rv.get("kindName").asText()).isEqualTo("撤回授权");
        assertThat(rv.get("revoked").asBoolean()).isTrue();
        assertThat(rv.get("holderType").asInt()).isEqualTo(CardStatus.HOLDER_ADULT);
        assertThat(rv.get("holderTypeName").asText()).isEqualTo("成人");
        assertThat(rv.get("changeTime").asText()).isEqualTo(base.minusHours(1).format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")));

        JsonNode dl = item(all, deleting);
        assertMasks(dl, deleting);
        assertThat(dl.get("kind").asInt()).isEqualTo(AbnormalHolderService.KIND_DELETE_APPLY);
        assertThat(dl.get("kindName").asText()).isEqualTo("删除申请");
        assertThat(dl.get("revoked").asBoolean()).isFalse();
        assertThat(dl.get("holderType").asInt()).isEqualTo(CardStatus.HOLDER_STUDENT);
        assertThat(dl.get("holderTypeName").asText()).isEqualTo("学生");

        JsonNode bothNode = item(all, both);
        assertThat(bothNode.get("kind").asInt()).isEqualTo(AbnormalHolderService.KIND_DELETE_APPLY);
        assertThat(bothNode.get("kindName").asText()).isEqualTo("删除申请");
        assertThat(bothNode.get("revoked").asBoolean()).isTrue();
        assertThat(bothNode.get("holderTypeName").asText()).isEqualTo("儿童");

        // 响应里没有完整姓名 / 证件号 / 手机号
        String body = all.toString();
        assertThat(body).doesNotContain(NAME);
        for (Holder h : List.of(revoked, deleting, both)) {
            assertThat(body).doesNotContain(h.idCard()).doesNotContain(h.mobile());
        }

        // kind 筛选：1 只看撤回授权（同时删除申请中的不算）；2 只看删除申请
        JsonNode onlyRevoked = data(get(BASE + "/abnormal?kind=1", ops));
        assertThat(onlyRevoked.get("total").asLong()).isEqualTo(1);
        assertThat(onlyRevoked.get("list").get(0).get("holderId").asLong()).isEqualTo(revoked.holderId());
        JsonNode onlyDeleting = data(get(BASE + "/abnormal?kind=2", ops));
        assertThat(onlyDeleting.get("total").asLong()).isEqualTo(2);
        assertThat(onlyDeleting.get("list").findValuesAsText("holderId"))
                .containsExactly(String.valueOf(deleting.holderId()), String.valueOf(both.holderId()));
        assertThat(msg(get(BASE + "/abnormal?kind=3", ops))).isEqualTo("kind 只能是 1（撤回授权）或 2（删除申请）");

        // 分页
        JsonNode first = data(get(BASE + "/abnormal?pageSize=2", ops));
        assertThat(first.get("list")).hasSize(2);
        assertThat(first.get("total").asLong()).isEqualTo(3);
        assertThat(first.get("pageNo").asLong()).isEqualTo(1);
        assertThat(data(get(BASE + "/abnormal?pageNo=2&pageSize=2", ops)).get("list")).hasSize(1);

        // 角色：运营；财务 2002；未登录 / 持卡人 token 2001
        assertCode(get(BASE + "/abnormal", adminLogin("fin01")), ErrorCode.FORBIDDEN);
        assertCode(get(BASE + "/abnormal", null), ErrorCode.UNAUTHORIZED);
        assertCode(get(BASE + "/abnormal", revoked.token()), ErrorCode.UNAUTHORIZED);
    }

    @Test
    void deleteCompleteAnonymizesNotifiesAndAudits() throws Exception {
        Holder deleting = deleting("dc", CardStatus.HOLDER_ADULT);
        Holder revokedOnly = revoked("rv2");
        String ops = adminLogin("ops01");
        jdbc.update("UPDATE t_card_holder SET verify_img = '/files/student-a.jpg,/files/student-b.jpg' WHERE id = ?",
                deleting.holderId());
        Map<String, Object> before = holderRow(deleting.holderId());
        String hashBefore = (String) before.get("id_card_hash");
        assertThat(before.get("openid")).isEqualTo("mock_mockab-dc");
        String cardNo = card(deleting.cardId()).getCardNo();
        LocalDate expireBefore = card(deleting.cardId()).getExpireDate();
        long abnormalBefore = todoCount(ops, "abnormal_holder");
        assertThat(abnormalBefore).isGreaterThanOrEqualTo(2);

        JsonNode d = data(post(BASE + "/" + deleting.holderId() + "/delete-complete", Map.of("remark", "本人电话确认"), ops));
        assertThat(d.get("ok").asBoolean()).isTrue();
        assertThat(d.get("holderId").asLong()).isEqualTo(deleting.holderId());

        // 匿名化后的实名行
        Map<String, Object> row = holderRow(deleting.holderId());
        assertThat(row.get("delete_status")).isEqualTo(CardStatus.DELETE_DONE);
        assertThat(crypto.decrypt((String) row.get("real_name"))).isEqualTo("已注销");
        assertThat(crypto.decrypt((String) row.get("id_card_enc"))).isEmpty();
        assertThat(crypto.decrypt((String) row.get("mobile"))).isEmpty();
        assertThat(row.get("id_card_head")).isEqualTo("****");
        assertThat(row.get("id_card_tail")).isEqualTo("****");
        assertThat(row.get("mobile_tail")).isEqualTo("****");
        assertThat(row.get("openid")).isNull();
        assertThat(row.get("verify_img")).isNull();
        String hash = (String) row.get("id_card_hash");
        assertThat(hash).hasSize(64).isNotEqualTo(hashBefore);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM t_card_holder WHERE id_card_hash = ?", Integer.class, hash))
                .isEqualTo(1);

        // 短信：先于匿名化发出，收件人是手机尾号，场景 / 业务对象按契约
        Map<String, Object> sms = jdbc.queryForMap("SELECT * FROM t_notify_log WHERE scene = 'privacy_delete_done' "
                + "AND biz_id = ?", String.valueOf(deleting.holderId()));
        assertThat(sms.get("channel")).isEqualTo("sms");
        assertThat(sms.get("biz_type")).isEqualTo("card_holder");
        assertThat(sms.get("receiver")).isEqualTo(deleting.mobile().substring(7));
        assertThat(sms.get("content")).isEqualTo("您的个人信息删除申请已处理完成");

        // 审计：运营操作，before 只有脱敏字段与卡号后 4 位，after 为 deleteStatus 2，备注带上 remark
        Map<String, Object> audit = jdbc.queryForMap("SELECT * FROM t_audit_log WHERE action = 'privacy_delete_done' "
                + "AND target_type = 'card_holder' AND target_id = ?", String.valueOf(deleting.holderId()));
        assertThat(audit.get("operator_name")).isEqualTo("运营专员");
        assertThat(json(audit.get("after_json"))).contains("\"deleteStatus\": 2");
        // MySQL JSON 列回读是 "key": value（冒号后带空格）
        String beforeJson = json(audit.get("before_json"));
        assertThat(beforeJson).contains("\"realNameMask\": \"张 *\"").contains("\"cardNoTail\": \""
                + cardNo.substring(8) + "\"").contains("\"deleteStatus\": 1").contains("\"mobileMask\": \"139 **** "
                + deleting.mobile().substring(7) + "\"");
        assertThat(beforeJson).doesNotContain(NAME).doesNotContain(deleting.idCard()).doesNotContain(deleting.mobile());
        assertThat(audit.get("summary").toString()).isEqualTo("办结删除：实名信息已匿名化；备注：本人电话确认");

        // 卡不动：状态 / 有效期 / 实名行关联都不变；核销仍被 3014 拦住
        CardEntity c = card(deleting.cardId());
        assertThat(c.getStatus()).isEqualTo(CardStatus.ACTIVE);
        assertThat(c.getExpireDate()).isEqualTo(expireBefore);
        assertThat(c.getHolderId()).isEqualTo(deleting.holderId());
        CardBrief brief = cardSpi.findById(deleting.cardId()).orElseThrow();
        assertThat(brief.holderDeleteStatus()).isEqualTo(CardStatus.DELETE_DONE);
        assertThat(brief.holderMask()).isEqualTo("已 *");
        long accountId = jdbc.queryForObject("SELECT id FROM t_verify_account WHERE account = ?", Long.class,
                insertVerifyAccount());
        assertCode(post("/api/v1/verify", Map.of("cardNo", cardNo, "requestId", "vr-" + tag(), "verifyType", 2),
                verifyToken(accountId, 1L, 1)), ErrorCode.CARD_SUSPENDED);

        // 持卡人侧：这条实名行不再指向任何微信用户
        assertThat(data(get("/api/v1/holder/privacy", deleting.token())).size()).isZero();
        assertThat(data(get("/api/v1/cards", deleting.token())).findValuesAsText("cardId"))
                .doesNotContain(String.valueOf(deleting.cardId()));
        assertThat(msg(post("/api/v1/holder/privacy/sms", Map.of("requestId", "x"), deleting.token())))
                .isEqualTo("请先完成实名认证");

        // 工作台「异常实名待处理」减 1（撤回授权的那位仍在）
        assertThat(todoCount(ops, "abnormal_holder")).isEqualTo(abnormalBefore - 1);

        // 同一证件之后再次实名：摘要已换掉，不会撞唯一索引，得到一条新的实名行
        String again = "ab-again-" + tag();
        long againUserId = userId(again);
        long againCard = newPendingCard(againUserId, CardStatus.CHANNEL_CITIZEN);
        holderService.realname(againCard, againUserId, jdbc.queryForObject("SELECT openid FROM t_user WHERE id = ?",
                String.class, againUserId), new HolderService.RealnameCmd(NAME, deleting.idCard(), "13917000001"));
        long newHolder = card(againCard).getHolderId();
        assertThat(newHolder).isNotEqualTo(deleting.holderId());
        assertThat(crypto.decrypt((String) holderRow(newHolder).get("real_name"))).isEqualTo(NAME);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM t_card_holder WHERE id_card_hash = ?", Integer.class, hashBefore))
                .isEqualTo(1);

        // 再办结一次 / 撤回授权的没有待处理申请 / 不存在 → 1001，且不再发短信
        JsonNode againRes = post(BASE + "/" + deleting.holderId() + "/delete-complete", Map.of(), ops);
        assertCode(againRes, ErrorCode.PARAM);
        assertThat(msg(againRes)).isEqualTo("这位持卡人没有待处理的删除申请");
        JsonNode revokedRes = post(BASE + "/" + revokedOnly.holderId() + "/delete-complete", Map.of(), ops);
        assertCode(revokedRes, ErrorCode.PARAM);
        assertThat(msg(revokedRes)).isEqualTo("这位持卡人没有待处理的删除申请");
        assertThat(msg(post(BASE + "/99999999/delete-complete", Map.of(), ops))).isEqualTo("持卡人不存在");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM t_notify_log WHERE scene = 'privacy_delete_done'",
                Integer.class)).isEqualTo(1);
        // 撤回授权的行运营只看不改：原样保留
        Map<String, Object> revokedRow = holderRow(revokedOnly.holderId());
        assertThat(revokedRow.get("auth_status")).isEqualTo(CardStatus.AUTH_REVOKED);
        assertThat(revokedRow.get("delete_status")).isEqualTo(CardStatus.DELETE_NONE);
        assertThat(crypto.decrypt((String) revokedRow.get("real_name"))).isEqualTo(NAME);

        // 角色：财务 2002；未登录 2001
        assertCode(post(BASE + "/" + revokedOnly.holderId() + "/delete-complete", Map.of(), adminLogin("fin01")),
                ErrorCode.FORBIDDEN);
        assertCode(post(BASE + "/" + revokedOnly.holderId() + "/delete-complete", Map.of(), null),
                ErrorCode.UNAUTHORIZED);
    }

    @Test
    void deleteCompleteWorksWithoutBodyAndWhenSmsFails() throws Exception {
        String ops = adminLogin("ops01");
        // 请求体可空（不带 Content-Type 的空请求）
        Holder noBody = deleting("nobody", CardStatus.HOLDER_ADULT);
        JsonNode d = data(call(MockMvcRequestBuilders.post(BASE + "/" + noBody.holderId() + "/delete-complete"), ops));
        assertThat(d.get("ok").asBoolean()).isTrue();
        assertThat(holderField(noBody, "delete_status")).isEqualTo(CardStatus.DELETE_DONE);
        assertThat(jdbc.queryForObject("SELECT summary FROM t_audit_log WHERE action = 'privacy_delete_done' AND target_id = ?",
                String.class, String.valueOf(noBody.holderId()))).isEqualTo("办结删除：实名信息已匿名化");

        // 短信通道失败：只记 warn，匿名化与审计照常完成
        Holder smsDown = deleting("smsdown", CardStatus.HOLDER_ADULT);
        NotifyService failingNotify = new NotifyService(null) {
            @Override
            public void sms(String scene, String receiver, String content, String bizType, String bizId) {
                throw new IllegalStateException("sms channel down");
            }
        };
        AbnormalHolderService service = new AbnormalHolderService(jdbc, holderMapper, crypto, failingNotify, auditLog);
        assertThat(service.deleteComplete(smsDown.holderId(), null).ok()).isTrue();
        assertThat(holderField(smsDown, "delete_status")).isEqualTo(CardStatus.DELETE_DONE);
        assertThat(crypto.decrypt((String) holderField(smsDown, "real_name"))).isEqualTo("已注销");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM t_notify_log WHERE scene = 'privacy_delete_done' AND biz_id = ?",
                Integer.class, String.valueOf(smsDown.holderId()))).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM t_audit_log WHERE action = 'privacy_delete_done' AND target_id = ?",
                Integer.class, String.valueOf(smsDown.holderId()))).isEqualTo(1);
    }

    /** 检票员账号（已改初始密码、景区 1 启用），只用来发起核销请求验证 3014；返回账号名。 */
    private String insertVerifyAccount() {
        String account = "ab" + Math.floorMod(System.nanoTime(), 1000000) + MOBILE_SEQ.get();
        jdbc.update("INSERT INTO t_verify_account (account, pwd_hash, real_name, merchant_id, role, status, pwd_changed, "
                + "token_version, fail_count) VALUES (?, 'x', '核销员', 1, 1, 1, 1, 0, 0)", account);
        return account;
    }
}

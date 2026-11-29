package cn.yqcard.card.controller;

import cn.yqcard.card.CardStatus;
import cn.yqcard.card.service.StudentVerifyService;
import cn.yqcard.common.ErrorCode;
import cn.yqcard.trade.TradeCardTestBase;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** #12 卡包、#13 卡详情：只看本人的卡、他人卡 2002、canRenew / needRealname / benefits、「审核不通过」文案。 */
class CardListApiTest extends TradeCardTestBase {
    @Autowired
    StudentVerifyService studentVerifyService;

    @Test
    void listShowsOnlyOwnCardsActiveFirst() throws Exception {
        String me = "cl-me-" + tag();
        String token = userToken(me);
        long myUserId = userId(me);
        long pending = newPendingCard(myUserId, CardStatus.CHANNEL_CITIZEN);
        String id = newIdCard();
        long active = newActiveCard(myUserId, CardStatus.CHANNEL_CITIZEN, "王五", id, "13902000001");
        // 别人的卡
        String other = "cl-other-" + tag();
        long otherPending = newPendingCard(userId(other), CardStatus.CHANNEL_CITIZEN);

        JsonNode list = data(get("/api/v1/cards", token));
        assertThat(list).hasSize(2);
        assertThat(list.get(0).get("cardId").asLong()).isEqualTo(active); // 有效优先
        assertThat(list.get(0).get("status").asInt()).isEqualTo(CardStatus.ACTIVE);
        assertThat(list.get(0).get("statusName").asText()).isEqualTo("有效");
        assertThat(list.get(0).get("holderMask").asText()).isEqualTo("王 *");
        assertThat(list.get(0).get("productName").asText()).isEqualTo("阳泉文旅权益年卡 2027");
        assertThat(list.get(0).get("channelName").asText()).isEqualTo("市民");
        assertThat(list.get(0).get("sourceType").asInt()).isEqualTo(CardStatus.SOURCE_SELF);
        assertThat(list.get(0).get("cardNo").asText()).startsWith("YQ");
        assertThat(list.get(0).get("expireDate").asText()).isEqualTo(cn.yqcard.common.Yq.today().plusDays(364).toString());
        assertThat(list.get(0).get("verifyCount").asInt()).isZero();
        assertThat(list.get(1).get("cardId").asLong()).isEqualTo(pending);
        assertThat(list.get(1).get("statusName").asText()).isEqualTo("待实名");
        assertThat(list.get(1).get("holderMask")).isNull();
        assertThat(list.get(1).get("realnameDeadline").asText())
                .isEqualTo(cn.yqcard.common.Yq.today().plusDays(90).toString());
        String body = list.toString();
        assertThat(body).doesNotContain(id).doesNotContain("13902000001").doesNotContain("王五");
        // 别人的卡：列表里没有，详情 2002
        assertThat(list.findValuesAsText("cardId")).doesNotContain(String.valueOf(otherPending));
        assertCode(get("/api/v1/cards/" + otherPending, token), ErrorCode.FORBIDDEN);
        assertCode(get("/api/v1/cards/99999999", token), ErrorCode.CARD_NOT_FOUND);
        assertCode(get("/api/v1/cards", null), ErrorCode.UNAUTHORIZED);
    }

    @Test
    void detailFlagsAndBenefits() throws Exception {
        String me = "cl-detail-" + tag();
        String token = userToken(me);
        long userId = userId(me);
        long pending = newPendingCard(userId, CardStatus.CHANNEL_CITIZEN);
        long active = newActiveCard(userId, CardStatus.CHANNEL_CITIZEN, "赵六", newIdCard(), "13902000002");
        long renewSoon = newActiveCard(userId, CardStatus.CHANNEL_CITIZEN, "赵六", newIdCard(), "13902000003");
        long expired = newActiveCard(userId, CardStatus.CHANNEL_CITIZEN, "赵六", newIdCard(), "13902000004");

        JsonNode p = data(get("/api/v1/cards/" + pending, token));
        assertThat(p.get("needRealname").asBoolean()).isTrue();
        assertThat(p.get("canRenew").asBoolean()).isFalse();
        assertThat(p.get("authSuspended").asBoolean()).isFalse();
        assertThat(p.get("benefits")).hasSize(6);
        assertThat(p.get("benefits").get(0).get("merchantName").asText()).isEqualTo("娘子关景区");
        assertThat(p.get("benefits").get(0).get("merchantId").asLong()).isEqualTo(1L);
        assertThat(p.get("benefits").get(0).get("limitPerDay").asInt()).isEqualTo(1);
        assertThat(p.get("benefits").get(0).get("limitPerYear").asInt()).isZero();
        assertThat(p.get("benefits").get(0).get("usedThisYear").asInt()).isZero();

        // canRenew：到期前 30 天内（renew.before_days）或已过期
        jdbc.update("UPDATE t_card SET expire_date = ? WHERE id = ?", cn.yqcard.common.Yq.today().plusDays(60), active);
        jdbc.update("UPDATE t_card SET expire_date = ? WHERE id = ?", cn.yqcard.common.Yq.today().plusDays(10), renewSoon);
        jdbc.update("UPDATE t_card SET status = 2, expire_date = ? WHERE id = ?", cn.yqcard.common.Yq.today().minusDays(1), expired);
        assertThat(data(get("/api/v1/cards/" + active, token)).get("canRenew").asBoolean()).isFalse();
        assertThat(data(get("/api/v1/cards/" + renewSoon, token)).get("canRenew").asBoolean()).isTrue();
        JsonNode e = data(get("/api/v1/cards/" + expired, token));
        assertThat(e.get("canRenew").asBoolean()).isTrue();
        assertThat(e.get("statusName").asText()).isEqualTo("已过期");
        assertThat(e.get("needRealname").asBoolean()).isFalse();

        // usedThisYear 只读统计 t_verify_record（verify 模块的表）
        jdbc.update("INSERT INTO t_verify_record (card_id, card_no, merchant_id, merchant_name, verify_time, verify_date, "
                + "verify_type, request_id, status, active_date) VALUES (?, ?, 1, '娘子关景区', NOW(), ?, 1, ?, 1, ?)",
                active, card(active).getCardNo(), cn.yqcard.common.Yq.today(), "req-" + tag(), cn.yqcard.common.Yq.today());
        assertThat(data(get("/api/v1/cards/" + active, token)).get("benefits").get(0).get("usedThisYear").asInt()).isEqualTo(1);
    }

    @Test
    void rejectedStudentCardShowsAsAuditFailed() throws Exception {
        String me = "cl-stu-" + tag();
        String token = userToken(me);
        long userId = userId(me);
        long cardId = newPendingCard(userId, CardStatus.CHANNEL_STUDENT);
        String openid = jdbc.queryForObject("SELECT openid FROM t_user WHERE id = ?", String.class, userId);
        holderService.realname(cardId, userId, openid, new cn.yqcard.card.service.HolderService.RealnameCmd(
                "学生", newIdCard(), "13902000009"));
        assertThat(data(get("/api/v1/cards/" + cardId, token)).get("statusName").asText()).isEqualTo("审核中");
        long holderId = card(cardId).getHolderId();
        studentVerifyService.reject(List.of(holderId), "模糊不清");
        JsonNode d = data(get("/api/v1/cards/" + cardId, token));
        assertThat(d.get("status").asInt()).isEqualTo(CardStatus.VERIFYING);
        assertThat(d.get("statusName").asText()).isEqualTo("审核不通过");
        assertThat(d.get("needRealname").asBoolean()).isFalse();
        assertThat(d.get("canRenew").asBoolean()).isFalse();
        assertThat(d.get("channelName").asText()).isEqualTo("学生");
        assertThat(data(get("/api/v1/cards", token)).get(0).get("statusName").asText()).isEqualTo("审核不通过");
    }
}

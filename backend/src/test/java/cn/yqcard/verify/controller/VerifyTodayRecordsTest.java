package cn.yqcard.verify.controller;

import cn.yqcard.common.ErrorCode;
import cn.yqcard.common.Yq;
import cn.yqcard.verify.VerifyFixtures;
import cn.yqcard.verify.VerifyTestBase;
import cn.yqcard.verify.VerifyTypes;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** 当日记录 #29（文档 4.2 V5）：检票员只看本人、管理员可看全部、canCancel 计算、核销员姓名、排序。 */
class VerifyTodayRecordsTest extends VerifyTestBase {
    private static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private record Actor(long accountId, String token) {
    }

    private record Rec(long id, String cardNo) {
    }

    private long holderId;

    private Actor ticket(long merchantId) {
        long id = insertVerifyAccount(uniqueAccount(), merchantId, VerifyTypes.ROLE_TICKET, true);
        return new Actor(id, verifyToken(id, merchantId, VerifyTypes.ROLE_TICKET));
    }

    private Actor manager(long merchantId) {
        long id = insertVerifyAccount(uniqueAccount(), merchantId, VerifyTypes.ROLE_MANAGER, true);
        return new Actor(id, verifyToken(id, merchantId, VerifyTypes.ROLE_MANAGER));
    }

    /** 本景区一条记录，一卡一条（同卡同景区同日只能有一条有效记录）。 */
    private Rec record(Actor actor, LocalDateTime at, int type, int status) {
        String cardNo = uniqueCardNo();
        long cardId = insertCard(cardNo, holderId, 1);
        long id = VerifyFixtures.insertRecord(jdbc, cardId, cardNo, 1, "娘子关景区", actor.accountId(), at, type,
                status, status == VerifyTypes.RECORD_ACTIVE ? at.toLocalDate() : null, "25.00");
        return new Rec(id, cardNo);
    }

    private void setUpHolder() {
        holderId = insertHolder("mock_today_" + System.nanoTime());
    }

    private static List<Long> recordIds(JsonNode list) {
        List<Long> ids = new ArrayList<>();
        list.forEach(n -> ids.add(n.get("recordId").asLong()));
        return ids;
    }

    private static JsonNode find(JsonNode list, long recordId) {
        for (JsonNode n : list) {
            if (n.get("recordId").asLong() == recordId) {
                return n;
            }
        }
        throw new AssertionError("record " + recordId + " not in list: " + list);
    }

    @Test
    void ticketSeesOnlyOwnRecordsOfTodaySortedDesc() throws Exception {
        setUpHolder();
        Actor a = ticket(1L);
        Actor b = ticket(1L);
        Rec mine1 = record(a, Yq.today().atTime(10, 0), 1, VerifyTypes.RECORD_ACTIVE);
        Rec mineCancelled = record(a, Yq.today().atTime(9, 0), 2, VerifyTypes.RECORD_CANCELLED);
        record(b, Yq.today().atTime(11, 0), 1, VerifyTypes.RECORD_ACTIVE);
        Rec yesterday = record(a, Yq.today().minusDays(1).atTime(10, 0), 1, VerifyTypes.RECORD_ACTIVE);
        Actor otherMerchant = ticket(2L);
        Rec elsewhere = record(otherMerchant, Yq.today().atTime(12, 0), 1, VerifyTypes.RECORD_ACTIVE);
        // 别人的记录其实记在别的景区：上面 otherMerchant 的记录 merchant 仍是 1，这里只验证「本人」过滤
        jdbc.update("UPDATE t_verify_record SET merchant_id = 2, merchant_name = '藏山景区' WHERE id = ?", elsewhere.id());

        JsonNode list = data(get("/api/v1/verify/records", a.token()));
        assertThat(recordIds(list)).containsExactly(mine1.id(), mineCancelled.id());

        JsonNode first = find(list, mine1.id());
        assertThat(first.get("verifyTime").asText()).isEqualTo(Yq.today().atTime(10, 0).format(DATE_TIME));
        assertThat(first.get("holderMask").asText()).isEqualTo("张 *");
        assertThat(first.get("cardNoTail").asText()).isEqualTo(mine1.cardNo().substring(8));
        assertThat(first.get("verifyType").asInt()).isEqualTo(1);
        assertThat(first.get("verifyTypeName").asText()).isEqualTo("扫码");
        assertThat(first.get("status").asInt()).isEqualTo(1);
        assertThat(first.get("statusName").asText()).isEqualTo("有效");
        assertThat(first.get("operatorName").asText()).isEqualTo("核销员" + account(a.accountId()));
        assertThat(first.get("operatorId").asLong()).isEqualTo(a.accountId());
        assertThat(first.has("cancelTime")).isFalse();
        assertThat(find(list, mineCancelled.id()).get("statusName").asText()).isEqualTo("已撤销");
        assertThat(list.toString()).doesNotContain("amount").doesNotContain("Price").doesNotContain("settlePrice");

        // 指定日期：昨天
        assertThat(recordIds(data(get("/api/v1/verify/records?date=" + Yq.today().minusDays(1), a.token()))))
                .containsExactly(yesterday.id());
        // 别的景区的检票员只看到自己景区的
        assertThat(recordIds(data(get("/api/v1/verify/records", otherMerchant.token())))).containsExactly(elsewhere.id());
    }

    @Test
    void managerSeesWholeMerchantOnlyWithAllFlag() throws Exception {
        setUpHolder();
        Actor a = ticket(1L);
        Actor m = manager(1L);
        Rec r1 = record(a, Yq.today().atTime(10, 0), 1, VerifyTypes.RECORD_ACTIVE);
        Rec r2 = record(m, Yq.today().atTime(11, 0), 2, VerifyTypes.RECORD_ACTIVE);

        // 管理员默认也只看本人
        assertThat(recordIds(data(get("/api/v1/verify/records", m.token())))).containsExactly(r2.id());
        assertThat(recordIds(data(get("/api/v1/verify/records?all=true", m.token())))).containsExactly(r2.id(), r1.id());
        assertThat(recordIds(data(get("/api/v1/verify/records?all=false", m.token())))).containsExactly(r2.id());

        // 检票员 all=true → 1001
        JsonNode res = get("/api/v1/verify/records?all=true", a.token());
        assertCode(res, ErrorCode.PARAM);
        assertThat(msg(res)).isEqualTo("仅景区管理员可查看本景区全部记录");

        // 日期格式不对 → 1001
        assertCode(get("/api/v1/verify/records?date=2026-13-40", m.token()), ErrorCode.PARAM);
        assertCode(get("/api/v1/verify/records?date=today", m.token()), ErrorCode.PARAM);
    }

    @Test
    void canCancelIsTrueOnlyForOwnActiveRecordWithinWindow() throws Exception {
        setUpHolder();
        Actor a = ticket(1L);
        Actor m = manager(1L);
        Rec fresh = record(a, Yq.now().minusMinutes(5), 1, VerifyTypes.RECORD_ACTIVE);
        Rec stale = record(a, Yq.now().minusMinutes(11), 1, VerifyTypes.RECORD_ACTIVE);
        Rec cancelled = record(a, Yq.now().minusMinutes(1), 1, VerifyTypes.RECORD_CANCELLED);
        Rec manual = record(a, Yq.now().minusMinutes(1), 2, VerifyTypes.RECORD_ACTIVE);
        Rec supplement = record(new Actor(0, null), Yq.now().minusMinutes(1), 3, VerifyTypes.RECORD_ACTIVE);

        // 检票员默认视图：只有本人的 4 条
        JsonNode mine = data(get("/api/v1/verify/records", a.token()));
        assertThat(mine.size()).isEqualTo(4);
        assertThat(find(mine, fresh.id()).get("canCancel").asBoolean()).isTrue();
        assertThat(find(mine, manual.id()).get("canCancel").asBoolean()).isTrue();
        assertThat(find(mine, stale.id()).get("canCancel").asBoolean()).isFalse();
        assertThat(find(mine, cancelled.id()).get("canCancel").asBoolean()).isFalse();

        // 管理员看全部：检票员的记录不能撤销（不是本人），但能看到核销员姓名；补录记录不可撤销
        JsonNode all = data(get("/api/v1/verify/records?all=true", m.token()));
        assertThat(all.size()).isEqualTo(5);
        assertThat(find(all, fresh.id()).get("canCancel").asBoolean()).isFalse();
        assertThat(find(all, fresh.id()).get("operatorName").asText()).isEqualTo("核销员" + account(a.accountId()));
        assertThat(find(all, cancelled.id()).get("statusName").asText()).isEqualTo("已撤销");
        JsonNode supp = find(all, supplement.id());
        assertThat(supp.get("canCancel").asBoolean()).isFalse();
        assertThat(supp.get("operatorName").asText()).isEqualTo("后台补录");
        assertThat(supp.get("operatorId").asLong()).isZero();
        assertThat(supp.get("verifyTypeName").asText()).isEqualTo("后台补录");
    }

    private String account(long accountId) {
        return jdbc.queryForObject("SELECT account FROM t_verify_account WHERE id = ?", String.class, accountId);
    }

    @Test
    void requiresVerifyToken() throws Exception {
        assertCode(get("/api/v1/verify/records", null), ErrorCode.UNAUTHORIZED);
        assertCode(get("/api/v1/verify/records", userToken("today")), ErrorCode.UNAUTHORIZED);
        assertThat(data(get("/api/v1/verify/records", ticket(1L).token())).isArray()).isTrue();
    }
}

package cn.yqcard.card.service;

import cn.yqcard.card.CardStatus;
import cn.yqcard.common.ErrorCode;
import cn.yqcard.trade.TradeCardTestBase;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.LocalDate;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 实名（文档 5.4.2 / 9.3 用例 1、5、39）：激活、一证两卡、格式校验、卡状态、学生卡、并发。 */
class HolderServiceImplTest extends TradeCardTestBase {
    @Autowired
    HolderServiceImpl holderServiceImpl;

    private record User(long id, String openid) {
    }

    private User user(String name) throws Exception {
        long id = userId(name);
        return new User(id, jdbc.queryForObject("SELECT openid FROM t_user WHERE id = ?", String.class, id));
    }

    @Test
    void realnameActivatesCitizenCard() throws Exception {
        User u = user("holder-ok");
        long cardId = newPendingCard(u.id(), CardStatus.CHANNEL_CITIZEN);
        LocalDate today = cn.yqcard.common.Yq.today();

        HolderService.RealnameResult r = holderServiceImpl.realname(cardId, u.id(), u.openid(),
                new HolderService.RealnameCmd("张三", ID_CARDS[0], "13900010001"));

        assertThat(r.status()).isEqualTo(CardStatus.ACTIVE);
        assertThat(r.startDate()).isEqualTo(today);
        assertThat(r.expireDate()).isEqualTo(today.plusDays(364));
        assertThat(r.needStudentVerify()).isFalse();
        Map<String, Object> card = jdbc.queryForMap("SELECT * FROM t_card WHERE id = ?", cardId);
        assertThat(card.get("status")).isEqualTo(1);
        assertThat(((java.sql.Date) card.get("start_date")).toLocalDate()).isEqualTo(today);
        assertThat(((java.sql.Date) card.get("expire_date")).toLocalDate()).isEqualTo(today.plusDays(364));
        assertThat(card.get("activate_time")).isNotNull();
        assertThat(card.get("version")).isEqualTo(1);
        // 实名行：密文可解密、openid 绑定、已授权
        Map<String, Object> holder = jdbc.queryForMap("SELECT * FROM t_card_holder WHERE id = ?", card.get("holder_id"));
        assertThat(crypto.decrypt((String) holder.get("real_name"))).isEqualTo("张三");
        assertThat(crypto.decrypt((String) holder.get("id_card_enc"))).isEqualTo(ID_CARDS[0]);
        assertThat(crypto.decrypt((String) holder.get("mobile"))).isEqualTo("13900010001");
        assertThat(holder.get("id_card_head")).isEqualTo("1101");
        assertThat(holder.get("id_card_tail")).isEqualTo("002X");
        assertThat(holder.get("mobile_tail")).isEqualTo("0001");
        assertThat(holder.get("openid")).isEqualTo(u.openid());
        assertThat(holder.get("auth_status")).isEqualTo(1);
        assertThat(holder.get("auth_time")).isNotNull();
        assertThat(holder.get("verify_status")).isEqualTo(1);
        assertThat(holder.get("holder_type")).isEqualTo(1);
        assertThat(holder.get("delete_status")).isEqualTo(0);
        assertThat(holder.get("real_name").toString()).doesNotContain("张三");
        // 通知
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM t_notify_log WHERE scene = 'card_activated' AND channel = 'subscribe' "
                + "AND receiver = ? AND biz_id = ?", Integer.class, u.openid(), String.valueOf(cardId))).isEqualTo(1);
        // 再次实名 → 1001
        assertThatThrownBy(() -> holderServiceImpl.realname(cardId, u.id(), u.openid(),
                new HolderService.RealnameCmd("张三", ID_CARDS[0], "13900010001")))
                .isInstanceOfSatisfying(cn.yqcard.common.BizException.class,
                        e -> assertThat(e.code()).isEqualTo(ErrorCode.PARAM.code()));
        // findHolder / listByOpenid
        assertThat(holderService.findHolder(((Number) holder.get("id")).longValue()).getId()).isEqualTo(((Number) holder.get("id")).longValue());
        assertThat(holderService.listByOpenid(u.openid())).extracting(cn.yqcard.card.entity.CardHolderEntity::getId)
                .containsExactly(((Number) holder.get("id")).longValue());
    }

    @Test
    void thirdCardForSameIdIsRejectedAndOnlyQuotaStatusesCount() throws Exception {
        User u = user("holder-limit");
        String id = ID_CARDS[1];
        long first = newActiveCard(u.id(), CardStatus.CHANNEL_CITIZEN, "李四", id, "13900020001");
        long second = newActiveCard(u.id(), CardStatus.CHANNEL_CITIZEN, "李四", id, "13900020002");
        long third = newPendingCard(u.id(), CardStatus.CHANNEL_CITIZEN);
        assertThatThrownBy(() -> holderServiceImpl.realname(third, u.id(), u.openid(),
                new HolderService.RealnameCmd("李四", id, "13900020003")))
                .isInstanceOfSatisfying(cn.yqcard.common.BizException.class,
                        e -> assertThat(e.code()).isEqualTo(ErrorCode.REALNAME_LIMIT.code()));
        assertThat(card(third).getStatus()).isEqualTo(CardStatus.PENDING_REALNAME);

        // 已退款 / 已过期 / 已作废的卡不占名额：把第二张置为已退款后第三张可以实名
        jdbc.update("UPDATE t_card SET status = 4 WHERE id = ?", second);
        jdbc.update("UPDATE t_card SET status = 2 WHERE id = ?", first);
        HolderService.RealnameResult r = holderServiceImpl.realname(third, u.id(), u.openid(),
                new HolderService.RealnameCmd("李四", id, "13900020003"));
        assertThat(r.status()).isEqualTo(CardStatus.ACTIVE);
    }

    @Test
    void formatAndStateErrors() throws Exception {
        User u = user("holder-err");
        long cardId = newPendingCard(u.id(), CardStatus.CHANNEL_CITIZEN);
        cn.yqcard.common.BizException name = (cn.yqcard.common.BizException) catchCode(() -> holderServiceImpl.realname(cardId, u.id(), u.openid(),
                new HolderService.RealnameCmd("张", ID_CARDS[0], "13900010001")), ErrorCode.ID_FORMAT);
        assertThat(name.getMessage()).isEqualTo("身份证或姓名格式有误（姓名格式有误）");
        cn.yqcard.common.BizException id = (cn.yqcard.common.BizException) catchCode(() -> holderServiceImpl.realname(cardId, u.id(), u.openid(),
                new HolderService.RealnameCmd("张三", "140303199001010011", "13900010001")), ErrorCode.ID_FORMAT);
        assertThat(id.getMessage()).contains("身份证号格式或校验位错误");
        cn.yqcard.common.BizException mobile = (cn.yqcard.common.BizException) catchCode(() -> holderServiceImpl.realname(cardId, u.id(), u.openid(),
                new HolderService.RealnameCmd("张三", ID_CARDS[0], "1390001000")), ErrorCode.PARAM);
        assertThat(mobile.getMessage()).isEqualTo("手机号格式有误");
        // 卡已退款 → 3013；已作废 → 3012
        jdbc.update("UPDATE t_card SET status = 4 WHERE id = ?", cardId);
        catchCode(() -> holderServiceImpl.realname(cardId, u.id(), u.openid(),
                new HolderService.RealnameCmd("张三", ID_CARDS[0], "13900010001")), ErrorCode.CARD_REFUNDED);
        jdbc.update("UPDATE t_card SET status = 6 WHERE id = ?", cardId);
        catchCode(() -> holderServiceImpl.realname(cardId, u.id(), u.openid(),
                new HolderService.RealnameCmd("张三", ID_CARDS[0], "13900010001")), ErrorCode.CARD_VOID);
        // 非本人 → 2002；不存在 → 3001
        User other = user("holder-err-other");
        long others = newPendingCard(other.id(), CardStatus.CHANNEL_CITIZEN);
        catchCode(() -> holderServiceImpl.realname(others, u.id(), u.openid(),
                new HolderService.RealnameCmd("张三", ID_CARDS[0], "13900010001")), ErrorCode.FORBIDDEN);
        catchCode(() -> holderServiceImpl.realname(99999999L, u.id(), u.openid(),
                new HolderService.RealnameCmd("张三", ID_CARDS[0], "13900010001")), ErrorCode.CARD_NOT_FOUND);
        assertThat(card(others).getHolderId()).isNull();
    }

    private Throwable catchCode(java.util.concurrent.Callable<Object> c, ErrorCode expected) {
        try {
            c.call();
        } catch (Throwable t) {
            assertThat(t).isInstanceOf(cn.yqcard.common.BizException.class);
            assertThat(((cn.yqcard.common.BizException) t).code()).as("错误码：%s", t.getMessage()).isEqualTo(expected.code());
            return t;
        }
        throw new AssertionError("期望抛出 " + expected);
    }

    @Test
    void studentCardGoesToVerifyingAndOnlyOnePerId() throws Exception {
        User u = user("holder-stu");
        long cardId = newPendingCard(u.id(), CardStatus.CHANNEL_STUDENT);
        HolderService.RealnameResult r = holderServiceImpl.realname(cardId, u.id(), u.openid(),
                new HolderService.RealnameCmd("学生甲", ID_CARDS[4], "13900030001"));
        assertThat(r.status()).isEqualTo(CardStatus.VERIFYING);
        assertThat(r.needStudentVerify()).isTrue();
        assertThat(r.startDate()).isNull();
        assertThat(r.expireDate()).isNull();
        Map<String, Object> card = jdbc.queryForMap("SELECT * FROM t_card WHERE id = ?", cardId);
        assertThat(card.get("status")).isEqualTo(5);
        assertThat(card.get("start_date")).isNull();
        assertThat(card.get("expire_date")).isNull();
        assertThat(card.get("activate_time")).isNotNull();
        assertThat(jdbc.queryForObject("SELECT verify_status FROM t_card_holder WHERE id = ?", Integer.class,
                card.get("holder_id"))).isEqualTo(CardStatus.VERIFY_PENDING);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM t_notify_log WHERE scene = 'student_verify_required' AND biz_id = ?",
                Integer.class, String.valueOf(cardId))).isEqualTo(1);
        // 同一证件第 2 张学生卡 → 1001
        long second = newPendingCard(u.id(), CardStatus.CHANNEL_STUDENT);
        cn.yqcard.common.BizException e = (cn.yqcard.common.BizException) catchCode(
                () -> holderServiceImpl.realname(second, u.id(), u.openid(),
                        new HolderService.RealnameCmd("学生甲", ID_CARDS[4], "13900030001")), ErrorCode.PARAM);
        assertThat(e.getMessage()).isEqualTo("同一证件限 1 张学生卡");
        // 同一证件可以再实名一张市民卡（占名额：审核中 1 + 有效 1 = 2）
        long citizen = newPendingCard(u.id(), CardStatus.CHANNEL_CITIZEN);
        assertThat(holderServiceImpl.realname(citizen, u.id(), u.openid(),
                new HolderService.RealnameCmd("学生甲", ID_CARDS[4], "13900030001")).status()).isEqualTo(CardStatus.ACTIVE);
    }

    @Test
    void concurrentRealnameForLastSlotOnlyOneWins() throws Exception {
        record Scenario(User u, long cardA, long cardB, String id) {
        }
        Scenario s = inNewTransaction(() -> {
            User u = user("holder-conc-" + tag());
            String id = newIdCard();
            newActiveCard(u.id(), CardStatus.CHANNEL_CITIZEN, "并发", id, "13900090001");
            return new Scenario(u, newPendingCard(u.id(), CardStatus.CHANNEL_CITIZEN),
                    newPendingCard(u.id(), CardStatus.CHANNEL_CITIZEN), id);
        });
        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch start = new CountDownLatch(1);
        java.util.List<Future<Boolean>> futures = new java.util.ArrayList<>();
        for (long cardId : new long[]{s.cardA(), s.cardB()}) {
            futures.add(pool.submit(() -> {
                start.await(10, TimeUnit.SECONDS);
                try {
                    holderServiceImpl.realname(cardId, s.u().id(), s.u().openid(),
                            new HolderService.RealnameCmd("并发", s.id(), "13900090002"));
                    return true;
                } catch (cn.yqcard.common.BizException e) {
                    assertThat(e.code()).isEqualTo(ErrorCode.REALNAME_LIMIT.code());
                    return false;
                }
            }));
        }
        start.countDown();
        int successes = 0;
        for (Future<Boolean> f : futures) {
            if (f.get(30, TimeUnit.SECONDS)) {
                successes++;
            }
        }
        pool.shutdown();
        assertThat(successes).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM t_card c JOIN t_card_holder h ON h.id = c.holder_id "
                + "WHERE h.id_card_tail = ? AND c.status IN (1, 3, 5)", Integer.class, s.id().substring(14))).isEqualTo(2);
    }
}

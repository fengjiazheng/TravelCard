package cn.yqcard.card.service;

import cn.yqcard.card.CardStatus;
import cn.yqcard.card.entity.CardEntity;
import cn.yqcard.common.BizException;
import cn.yqcard.common.ErrorCode;
import cn.yqcard.framework.spi.ChannelSpi;
import cn.yqcard.framework.spi.SpiModels.ChannelBrief;
import cn.yqcard.trade.TradeCardTestBase;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 卡状态变更（文档 5.12 / 9.3 用例 39）：冻结 / 解冻 / 延期 / 补发 / 换绑、乐观锁、审计、通知、到期、作废。 */
@Import(CardServiceImplTest.RecordingChannelSpi.class)
class CardServiceImplTest extends TradeCardTestBase {

    /** 测试桩：记录 CardService 对工会 SPI 的调用（替代 JDBC 替身）。 */
    @Primary
    @Component
    static class RecordingChannelSpi implements ChannelSpi {
        final List<Long> voided = new CopyOnWriteArrayList<>();

        @Override
        public void voidRedeemCodeByCard(long cardId, String reason) {
            voided.add(cardId);
        }

        @Override
        public Optional<ChannelBrief> findChannel(long channelId) {
            return Optional.empty();
        }
    }

    @Autowired
    CardService cardService;
    @Autowired
    RecordingChannelSpi channelSpi;

    private Map<String, Object> audit(String action, String targetId) {
        return jdbc.queryForMap("SELECT * FROM t_audit_log WHERE action = ? AND target_type = 'card' AND target_id = ?",
                action, targetId);
    }

    private int notifies(String channel, String cardId) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM t_notify_log WHERE scene = 'card_status_changed' AND channel = ? "
                + "AND biz_id = ?", Integer.class, channel, cardId);
    }

    @Test
    void freezeAndUnfreeze() throws Exception {
        long userId = userId("cardsvc-freeze");
        long cardId = newActiveCard(userId, CardStatus.CHANNEL_CITIZEN, "冻结测试", newIdCard(), "13900110001");
        LocalDate expire = card(cardId).getExpireDate();

        cardService.freeze(cardId, 1, "风险");
        CardEntity frozen = card(cardId);
        assertThat(frozen.getStatus()).isEqualTo(CardStatus.FROZEN);
        assertThat(frozen.getFreezeReason()).isEqualTo("风险");
        assertThat(frozen.getExpireDate()).isEqualTo(expire); // 冻结不暂停有效期
        assertThat(frozen.getVersion()).isEqualTo(2);
        assertThat(json(audit("freeze", String.valueOf(cardId)).get("before_json"))).contains("\"status\": 1");
        assertThat(json(audit("freeze", String.valueOf(cardId)).get("after_json"))).contains("\"status\": 3").contains("风险");
        assertThat(audit("freeze", String.valueOf(cardId)).get("operator_type")).isEqualTo(3);
        assertThat(notifies("subscribe", String.valueOf(cardId))).isEqualTo(1);
        assertThat(notifies("sms", String.valueOf(cardId))).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT content FROM t_notify_log WHERE scene = 'card_status_changed' AND channel = 'sms' "
                + "AND biz_id = ?", String.class, String.valueOf(cardId))).contains("已冻结").contains("0353");

        // 解冻：未过期 → 1
        cardService.unfreeze(cardId, 2, "核实无风险");
        assertThat(card(cardId).getStatus()).isEqualTo(CardStatus.ACTIVE);
        assertThat(audit("unfreeze", String.valueOf(cardId))).isNotNull();
        // 再次冻结后把到期日改到过去，解冻 → 2（解冻时重算是否已过期）
        cardService.freeze(cardId, 3, "投诉");
        jdbc.update("UPDATE t_card SET expire_date = ? WHERE id = ?", cn.yqcard.common.Yq.today().minusDays(1), cardId);
        cardService.unfreeze(cardId, 4, "处理完毕");
        assertThat(card(cardId).getStatus()).isEqualTo(CardStatus.EXPIRED);
    }

    @Test
    void optimisticLockAndStateChecks() throws Exception {
        long userId = userId("cardsvc-lock");
        long active = newActiveCard(userId, CardStatus.CHANNEL_CITIZEN, "乐观锁", newIdCard(), "13900120001");
        long pending = newPendingCard(userId, CardStatus.CHANNEL_CITIZEN);
        // 版本不符 → 1001「数据已变更，请刷新后重试」，且卡未被改动
        assertThatThrownBy(() -> cardService.freeze(active, 99, "风险")).isInstanceOf(BizException.class)
                .satisfies(e -> {
                    assertThat(((BizException) e).code()).isEqualTo(ErrorCode.PARAM.code());
                    assertThat(e.getMessage()).isEqualTo("数据已变更，请刷新后重试");
                });
        assertThat(card(active).getStatus()).isEqualTo(CardStatus.ACTIVE);
        // 状态不符 → 1001 并说明当前状态
        assertThatThrownBy(() -> cardService.freeze(pending, 0, "风险")).isInstanceOf(BizException.class)
                .hasMessageContaining("待实名");
        assertThatThrownBy(() -> cardService.unfreeze(active, 1, "x")).isInstanceOf(BizException.class).hasMessageContaining("有效");
        assertThatThrownBy(() -> cardService.extend(pending, 0, 30, "x")).isInstanceOf(BizException.class).hasMessageContaining("待实名");
        // 原因必填
        assertThatThrownBy(() -> cardService.freeze(active, 1, " ")).isInstanceOf(BizException.class).hasMessageContaining("原因");
        assertThatThrownBy(() -> cardService.freeze(active, 1, null)).isInstanceOf(BizException.class);
        // 不存在 → 3001
        assertThatThrownBy(() -> cardService.freeze(99999999L, 0, "x")).isInstanceOf(BizException.class)
                .satisfies(e -> assertThat(((BizException) e).code()).isEqualTo(ErrorCode.CARD_NOT_FOUND.code()));
        // requireOwned：本人订单下的待实名卡可见，别人不可见 → 2002
        String openid = jdbc.queryForObject("SELECT openid FROM t_user WHERE id = ?", String.class, userId);
        assertThat(cardService.requireOwned(pending, userId, openid).getId()).isEqualTo(pending);
        assertThatThrownBy(() -> cardService.requireOwned(pending, userId + 1, openid)).isInstanceOf(BizException.class)
                .satisfies(e -> assertThat(((BizException) e).code()).isEqualTo(ErrorCode.FORBIDDEN.code()));
    }

    @Test
    void extendAddsDays() throws Exception {
        long userId = userId("cardsvc-extend");
        long cardId = newActiveCard(userId, CardStatus.CHANNEL_CITIZEN, "延期", newIdCard(), "13900130001");
        LocalDate before = card(cardId).getExpireDate();
        cardService.extend(cardId, 1, 30, "疫情闭园");
        assertThat(card(cardId).getExpireDate()).isEqualTo(before.plusDays(30));
        assertThat(json(audit("extend", String.valueOf(cardId)).get("before_json"))).contains(before.toString());
        assertThat(json(audit("extend", String.valueOf(cardId)).get("after_json"))).contains(before.plusDays(30).toString());
        assertThat(notifies("subscribe", String.valueOf(cardId))).isEqualTo(1);
        // 冻结的卡也能延期
        cardService.freeze(cardId, 2, "风险");
        cardService.extend(cardId, 3, 365, "补偿");
        assertThat(card(cardId).getStatus()).isEqualTo(CardStatus.FROZEN);
        assertThat(card(cardId).getExpireDate()).isEqualTo(before.plusDays(395));
        assertThatThrownBy(() -> cardService.extend(cardId, 4, 0, "x")).isInstanceOf(BizException.class).hasMessageContaining("1~365");
        assertThatThrownBy(() -> cardService.extend(cardId, 4, 366, "x")).isInstanceOf(BizException.class).hasMessageContaining("1~365");
        assertThatThrownBy(() -> cardService.extend(cardId, 3, 10, "x")).isInstanceOf(BizException.class)
                .hasMessage("数据已变更，请刷新后重试");
    }

    @Test
    void reissueVoidsOldAndCreatesFreshCard() throws Exception {
        long userId = userId("cardsvc-reissue");
        String id = newIdCard();
        long old = newActiveCard(userId, CardStatus.CHANNEL_CITIZEN, "补发", id, "13900140001");
        cardSpi.onVerifySuccess(old);
        cardSpi.onVerifySuccess(old);
        long holderId = card(old).getHolderId();
        Long orderId = card(old).getOrderId();

        CardEntity fresh = cardService.reissue(old, card(old).getVersion(), "手机丢失");
        assertThat(card(old).getStatus()).isEqualTo(CardStatus.VOID);
        assertThat(fresh.getStatus()).isEqualTo(CardStatus.ACTIVE);
        assertThat(fresh.getHolderId()).isEqualTo(holderId);
        assertThat(fresh.getProductId()).isEqualTo(1L);
        assertThat(fresh.getExpireDate()).isEqualTo(card(old).getExpireDate());
        assertThat(fresh.getStartDate()).isEqualTo(card(old).getStartDate());
        assertThat(fresh.getVerifyCount()).isZero();
        assertThat(fresh.getCardNo()).isNotEqualTo(card(old).getCardNo()).matches("^YQ\\d{2}\\d{8}$");
        assertThat(fresh.getOrderId()).isEqualTo(orderId);
        assertThat(fresh.getSeqNo()).isEqualTo(2);
        assertThat(card(fresh.getId()).getCardNo()).isEqualTo(fresh.getCardNo());
        Map<String, Object> audit = audit("reissue", String.valueOf(old));
        assertThat(json(audit.get("after_json"))).contains("\"status\": 6").contains(String.valueOf(fresh.getId()));
        assertThat(audit.get("summary").toString()).contains(card(old).getCardNo().substring(8)).contains(card(fresh.getId()).getCardNo().substring(8));
        assertThat(cardSpi.listByOrder(orderId)).hasSize(2);
        // 新卡可以继续核销；旧卡不行
        cardSpi.onVerifySuccess(fresh.getId());
        assertThatThrownBy(() -> cardSpi.onVerifySuccess(old)).isInstanceOf(BizException.class);
        // 已作废的旧卡不能再补发
        assertThatThrownBy(() -> cardService.reissue(old, card(old).getVersion(), "x")).isInstanceOf(BizException.class)
                .hasMessageContaining("已作废");
    }

    @Test
    void rebindToNewHolderRespectsQuotaAndHidesCardFromOldHolder() throws Exception {
        long userId = userId("cardsvc-rebind");
        long otherUserId = userId("cardsvc-rebind-other");
        String oldId = newIdCard();
        String newId = newIdCard();
        long cardId = newActiveCard(userId, CardStatus.CHANNEL_CITIZEN, "旧主", oldId, "13900150001");
        Long oldHolder = card(cardId).getHolderId();
        LocalDate expire = card(cardId).getExpireDate();
        String otherOpenid = jdbc.queryForObject("SELECT openid FROM t_user WHERE id = ?", String.class, otherUserId);

        // 新持卡人已有 2 张 → 4001
        newActiveCard(otherUserId, CardStatus.CHANNEL_CITIZEN, "新主", newId, "13900150002");
        newActiveCard(otherUserId, CardStatus.CHANNEL_CITIZEN, "新主", newId, "13900150003");
        assertThatThrownBy(() -> cardService.rebind(cardId, card(cardId).getVersion(), "新主", newId, "13900150009"))
                .isInstanceOf(BizException.class)
                .satisfies(e -> assertThat(((BizException) e).code()).isEqualTo(ErrorCode.REALNAME_LIMIT.code()));
        // 格式：姓名 / 证件 → 4002，手机 → 1001
        assertThatThrownBy(() -> cardService.rebind(cardId, 1, "新", newId, "13900150009")).isInstanceOf(BizException.class)
                .satisfies(e -> assertThat(((BizException) e).code()).isEqualTo(ErrorCode.ID_FORMAT.code()));
        assertThatThrownBy(() -> cardService.rebind(cardId, 1, "新主", "140303199001010011", "13900150009")).isInstanceOf(BizException.class)
                .satisfies(e -> assertThat(((BizException) e).code()).isEqualTo(ErrorCode.ID_FORMAT.code()));
        assertThatThrownBy(() -> cardService.rebind(cardId, 1, "新主", newId, "139")).isInstanceOf(BizException.class)
                .satisfies(e -> assertThat(((BizException) e).code()).isEqualTo(ErrorCode.PARAM.code()));

        // 换给第三个人：成功，有效期不变，旧持卡人看不到卡
        String thirdId = newIdCard();
        long thirdUser = userId("cardsvc-rebind-third");
        newPendingCard(thirdUser, CardStatus.CHANNEL_CITIZEN); // 让第三个用户有 t_user 以外的东西也无所谓
        cardService.rebind(cardId, card(cardId).getVersion(), "第三人", thirdId, "13900150007");
        CardEntity bound = card(cardId);
        assertThat(bound.getHolderId()).isNotEqualTo(oldHolder).isNotNull();
        assertThat(bound.getExpireDate()).isEqualTo(expire);
        assertThat(bound.getStatus()).isEqualTo(CardStatus.ACTIVE);
        String oldOpenid = jdbc.queryForObject("SELECT openid FROM t_user WHERE id = ?", String.class, userId);
        assertThat(cardService.listVisible(userId, oldOpenid)).extracting(CardEntity::getId).doesNotContain(cardId);
        assertThat(cardService.listVisible(otherUserId, otherOpenid)).extracting(CardEntity::getId).doesNotContain(cardId);
        // 审计只含卡号后 4 位与持卡人 id，不含姓名 / 证件 / 手机
        Map<String, Object> audit = audit("rebind", String.valueOf(cardId));
        assertThat(json(audit.get("before_json")) + json(audit.get("after_json")))
                .doesNotContain(thirdId).doesNotContain("13900150007").doesNotContain("第三人").contains("cardNoTail");
        // 旧持卡人收到换绑通知
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM t_notify_log WHERE scene = 'card_status_changed' AND receiver = ? "
                + "AND biz_id = ?", Integer.class, oldOpenid, String.valueOf(cardId))).isEqualTo(1);
        // 版本不符 → 1001
        assertThatThrownBy(() -> cardService.rebind(cardId, 1, "第三人", thirdId, "13900150007")).isInstanceOf(BizException.class)
                .hasMessage("数据已变更，请刷新后重试");
    }

    @Test
    void markExpiredOnlyTouchesActiveExpiredCards() throws Exception {
        long userId = userId("cardsvc-expire");
        long expired1 = newActiveCard(userId, CardStatus.CHANNEL_CITIZEN, "到期", newIdCard(), "13900160001");
        long expiredFrozen = newActiveCard(userId, CardStatus.CHANNEL_CITIZEN, "到期", newIdCard(), "13900160002");
        long future = newActiveCard(userId, CardStatus.CHANNEL_CITIZEN, "到期", newIdCard(), "13900160003");
        long pending = newPendingCard(userId, CardStatus.CHANNEL_CITIZEN);
        LocalDate today = cn.yqcard.common.Yq.today();
        jdbc.update("UPDATE t_card SET expire_date = ? WHERE id = ?", today.minusDays(1), expired1);
        jdbc.update("UPDATE t_card SET expire_date = ? WHERE id = ?", today.minusDays(10), expiredFrozen);
        jdbc.update("UPDATE t_card SET expire_date = ? WHERE id = ?", today.plusDays(1), future);
        jdbc.update("UPDATE t_card SET status = 3 WHERE id = ?", expiredFrozen);
        jdbc.update("UPDATE t_card SET expire_date = ? WHERE id = ?", today.minusDays(1), pending);

        int before = countActiveExpired(today); // 已含 expired1；冻结的、未到期的、待实名的不计
        int n = cardService.markExpired(today);
        assertThat(n).isEqualTo(before);
        assertThat(card(expired1).getStatus()).isEqualTo(CardStatus.EXPIRED);
        assertThat(card(expiredFrozen).getStatus()).isEqualTo(CardStatus.FROZEN);
        assertThat(card(future).getStatus()).isEqualTo(CardStatus.ACTIVE);
        assertThat(card(pending).getStatus()).isEqualTo(CardStatus.PENDING_REALNAME);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM t_audit_log WHERE action = 'card_expired' AND operator_type = 3",
                Integer.class)).isEqualTo(1);
        // 可重跑：第二次不再处理
        assertThat(cardService.markExpired(today)).isZero();
    }

    private int countActiveExpired(LocalDate today) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM t_card WHERE status = 1 AND expire_date < ?", Integer.class, today);
    }

    @Test
    void voidForUnrealnameOnlyForRedeemCards() throws Exception {
        long cardId = cardSpi.createPendingCardFromRedeem(9901L, 1);
        long selfCard = newPendingCard(userId("cardsvc-void"), CardStatus.CHANNEL_CITIZEN);
        cardService.voidForUnrealname(selfCard, "领取后超 90 天未实名");
        assertThat(card(selfCard).getStatus()).isEqualTo(CardStatus.PENDING_REALNAME);
        assertThat(channelSpi.voided).isEmpty();

        cardService.voidForUnrealname(cardId, "领取后超 90 天未实名");
        assertThat(card(cardId).getStatus()).isEqualTo(CardStatus.VOID);
        assertThat(channelSpi.voided).containsExactly(cardId);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM t_audit_log WHERE action = 'card_void_unrealname' "
                + "AND target_type = 'card' AND target_id = ?", Integer.class, String.valueOf(cardId))).isEqualTo(1);
        // 幂等
        cardService.voidForUnrealname(cardId, "再来一次");
        assertThat(channelSpi.voided).hasSize(1);
    }
}

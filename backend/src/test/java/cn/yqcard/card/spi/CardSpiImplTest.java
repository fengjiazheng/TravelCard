package cn.yqcard.card.spi;

import cn.yqcard.card.CardStatus;
import cn.yqcard.card.entity.CardEntity;
import cn.yqcard.common.ErrorCode;
import cn.yqcard.framework.spi.SpiModels.BatchOpenCmd;
import cn.yqcard.framework.spi.SpiModels.CardBrief;
import cn.yqcard.mall.order.OrderEntity;
import cn.yqcard.trade.TradeCardTestBase;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** {@link CardSpiImpl}：开卡（自购 / 兑换码 / 批量）、续费、补差价激活、退款置态、核销计数、CardBrief 组装。 */
class CardSpiImplTest extends TradeCardTestBase {
    @Autowired
    CardSpiImpl cardSpi;

    @Test
    void createPendingCardsForOrderIsIdempotent() throws Exception {
        OrderEntity order = newOrder(userId("spi-buy"), 1, "196.00");
        List<Long> created = cardSpi.createPendingCardsForOrder(order.getId(), 1, CardStatus.CHANNEL_CITIZEN, 2);
        assertThat(created).hasSize(2);

        List<CardBrief> cards = cardSpi.listByOrder(order.getId());
        assertThat(cards).extracting(CardBrief::status).containsOnly(CardStatus.PENDING_REALNAME);
        assertThat(cards).extracting(CardBrief::sourceType).containsOnly(CardStatus.SOURCE_SELF);
        assertThat(cards).extracting(CardBrief::channelType).containsOnly(CardStatus.CHANNEL_CITIZEN);
        assertThat(cards.get(0).realnameDeadline()).isEqualTo(cn.yqcard.common.Yq.today().plusDays(90));
        assertThat(cards.get(0).startDate()).isNull();
        assertThat(cards.get(0).expireDate()).isNull();
        assertThat(cards.get(0).holderId()).isNull();
        assertThat(cards.get(0).cardNo()).matches("^YQ\\d{2}\\d{8}$");
        assertThat(cards).extracting(CardBrief::cardNo).doesNotHaveDuplicates();
        assertThat(jdbc.queryForObject("SELECT card_no FROM t_card WHERE id = ?", String.class, created.get(0)))
                .doesNotStartWith("T");

        // 重复调用返回空；缺一张时只补缺的那张
        assertThat(cardSpi.createPendingCardsForOrder(order.getId(), 1, CardStatus.CHANNEL_CITIZEN, 2)).isEmpty();
        jdbc.update("DELETE FROM t_card WHERE id = ?", created.get(1));
        List<Long> again = cardSpi.createPendingCardsForOrder(order.getId(), 1, CardStatus.CHANNEL_CITIZEN, 2);
        assertThat(again).hasSize(1);
        assertThat(jdbc.queryForObject("SELECT seq_no FROM t_card WHERE id = ?", Integer.class, again.get(0)))
                .isEqualTo(2);
    }

    @Test
    void createPendingCardFromRedeemHasDatesFromToday() throws Exception {
        long cardId = cardSpi.createPendingCardFromRedeem(7701L, 1);
        CardBrief c = cardSpi.findById(cardId).orElseThrow();
        LocalDate today = cn.yqcard.common.Yq.today();
        assertThat(c.sourceType()).isEqualTo(CardStatus.SOURCE_REDEEM);
        assertThat(c.channelType()).isEqualTo(CardStatus.CHANNEL_UNION);
        assertThat(c.channelOrderId()).isEqualTo(7701L);
        assertThat(c.orderId()).isNull();
        assertThat(c.status()).isEqualTo(CardStatus.PENDING_REALNAME);
        assertThat(c.startDate()).isEqualTo(today);
        assertThat(c.expireDate()).isEqualTo(today.plusDays(364));
        assertThat(c.realnameDeadline()).isEqualTo(today.plusDays(90));
        assertThat(c.cardNo()).matches("^YQ\\d{2}\\d{8}$");
    }

    @Test
    void batchOpenCreatesActiveCardAndRejectsBadRows() throws Exception {
        String id = newIdCard();
        long cardId = cardSpi.createActiveCardForBatch(new BatchOpenCmd(8801L, 1, "张三丰", id, "13900010001"));
        CardBrief c = cardSpi.findById(cardId).orElseThrow();
        LocalDate today = cn.yqcard.common.Yq.today();
        assertThat(c.status()).isEqualTo(CardStatus.ACTIVE);
        assertThat(c.sourceType()).isEqualTo(CardStatus.SOURCE_BATCH);
        assertThat(c.channelType()).isEqualTo(CardStatus.CHANNEL_UNION);
        assertThat(c.channelOrderId()).isEqualTo(8801L);
        assertThat(c.orderId()).isNull();
        assertThat(c.startDate()).isEqualTo(today);
        assertThat(c.expireDate()).isEqualTo(today.plusDays(364));
        assertThat(c.holderMask()).isEqualTo("张 *");
        assertThat(c.idCardTail()).isEqualTo(id.substring(14));
        assertThat(c.holderVerifyStatus()).isEqualTo(CardStatus.VERIFY_PASSED);
        assertThat(c.holderAuthStatus()).isEqualTo(CardStatus.AUTH_AGREED);
        assertThat(c.holderDeleteStatus()).isEqualTo(CardStatus.DELETE_NONE);
        Map<String, Object> holder = jdbc.queryForMap("SELECT * FROM t_card_holder WHERE id = ?", c.holderId());
        assertThat(crypto.decrypt((String) holder.get("id_card_enc"))).isEqualTo(id);
        assertThat(holder.get("mobile_tail")).isEqualTo("0001");
        assertThat(holder.get("holder_type")).isEqualTo(1);

        assertThatThrownBy(() -> cardSpi.createActiveCardForBatch(new BatchOpenCmd(8802L, 1, "张", id, "13900010001")))
                .isInstanceOf(cn.yqcard.common.BizException.class).hasMessage("姓名为空或长度不符");
        assertThatThrownBy(() -> cardSpi.createActiveCardForBatch(new BatchOpenCmd(8802L, 1, "李四", id, "1390001")))
                .hasMessage("手机号格式错误");
        assertThatThrownBy(() -> cardSpi.createActiveCardForBatch(new BatchOpenCmd(8802L, 1, "李四", "140303199001010011", "13900010001")))
                .hasMessage("身份证号格式或校验位错误");
        // 同一团购单内该证件已开卡
        assertThatThrownBy(() -> cardSpi.createActiveCardForBatch(new BatchOpenCmd(8801L, 1, "张三丰", id, "13900010001")))
                .hasMessage("本单已为该证件开卡");
        // 别的单可以再开一张；第三张超限
        cardSpi.createActiveCardForBatch(new BatchOpenCmd(8802L, 1, "张三丰", id, "13900010001"));
        assertThatThrownBy(() -> cardSpi.createActiveCardForBatch(new BatchOpenCmd(8803L, 1, "张三丰", id, "13900010001")))
                .hasMessage("该身份证已持有 2 张卡");
    }

    @Test
    void batchOpenKeepsExistingHoldersVerifyStatus() throws Exception {
        // 同一证件已有一张审核中的学生卡（verify_status=0）：批量开卡复用实名行时不能把它改成「通过」
        long userId = userId("spi-batch-stu");
        String id = newIdCard();
        long studentCard = newPendingCard(userId, CardStatus.CHANNEL_STUDENT);
        String openid = jdbc.queryForObject("SELECT openid FROM t_user WHERE id = ?", String.class, userId);
        holderService.realname(studentCard, userId, openid,
                new cn.yqcard.card.service.HolderService.RealnameCmd("在职学生", id, "13900070001"));
        long holderId = card(studentCard).getHolderId();
        assertThat(jdbc.queryForObject("SELECT verify_status FROM t_card_holder WHERE id = ?", Integer.class, holderId))
                .isEqualTo(CardStatus.VERIFY_PENDING);

        cardSpi.createActiveCardForBatch(new BatchOpenCmd(8805L, 1, "在职学生", id, "13900070001"));

        assertThat(jdbc.queryForObject("SELECT verify_status FROM t_card_holder WHERE id = ?", Integer.class, holderId))
                .isEqualTo(CardStatus.VERIFY_PENDING);
        assertThat(card(studentCard).getStatus()).isEqualTo(CardStatus.VERIFYING);
        assertThat(jdbc.queryForObject("SELECT mobile_tail FROM t_card_holder WHERE id = ?", String.class, holderId))
                .isEqualTo("0001");
    }

    @Test
    void renewExtendsFromOldExpiryOrFromPayDate() throws Exception {
        long cardId = newActiveCard(userId("spi-renew"), 2, "王五", ID_CARDS[0], "13900020001");
        jdbc.update("UPDATE t_card SET expire_date = ? WHERE id = ?", LocalDate.of(2027, 11, 9), cardId);
        // 未过期续费：原到期日 + 365
        cardSpi.renew(cardId, LocalDate.of(2027, 10, 20));
        assertThat(card(cardId).getExpireDate()).isEqualTo(LocalDate.of(2028, 11, 8));
        assertThat(card(cardId).getStatus()).isEqualTo(CardStatus.ACTIVE);
        // 已过期续费（到期任务尚未把状态改成 2 也可以）：支付日 + 364
        jdbc.update("UPDATE t_card SET expire_date = ? WHERE id = ?", LocalDate.of(2027, 11, 9), cardId);
        cardSpi.renew(cardId, LocalDate.of(2028, 1, 15));
        assertThat(card(cardId).getExpireDate()).isEqualTo(LocalDate.of(2029, 1, 13));
        // 实名 +1、两次续费各 +1
        assertThat(card(cardId).getVersion()).isEqualTo(3);
        // 已过期状态（2）也能续费
        jdbc.update("UPDATE t_card SET status = 2, expire_date = ? WHERE id = ?", LocalDate.of(2027, 11, 9), cardId);
        cardSpi.renew(cardId, LocalDate.of(2028, 3, 1));
        assertThat(card(cardId).getStatus()).isEqualTo(CardStatus.ACTIVE);
        assertThat(card(cardId).getExpireDate()).isEqualTo(LocalDate.of(2029, 2, 28));
    }

    @Test
    void renewRejectsFrozenOrInvalidCard() throws Exception {
        long cardId = newActiveCard(userId("spi-renew-2"), 2, "王五", ID_CARDS[0], "13900020001");
        jdbc.update("UPDATE t_card SET status = 3 WHERE id = ?", cardId);
        assertThatThrownBy(() -> cardSpi.renew(cardId, cn.yqcard.common.Yq.today()))
                .isInstanceOfSatisfying(cn.yqcard.common.BizException.class,
                        e -> assertThat(e.code()).isEqualTo(ErrorCode.STATE_NOT_ALLOWED.code()));
        assertThatThrownBy(() -> cardSpi.renew(99999999L, cn.yqcard.common.Yq.today()))
                .isInstanceOf(cn.yqcard.common.BizException.class);
    }

    @Test
    void activateAfterDiffPay() throws Exception {
        long userId = userId("spi-diff");
        long cardId = newPendingCard(userId, CardStatus.CHANNEL_STUDENT);
        String openid = jdbc.queryForObject("SELECT openid FROM t_user WHERE id = ?", String.class, userId);
        holderService.realname(cardId, userId, openid, new cn.yqcard.card.service.HolderService.RealnameCmd(
                "赵六", ID_CARDS[1], "13900030001"));
        assertThat(card(cardId).getStatus()).isEqualTo(CardStatus.VERIFYING);
        // 模拟驳回
        jdbc.update("UPDATE t_card_holder SET verify_status = 2 WHERE id = (SELECT holder_id FROM t_card WHERE id = ?)", cardId);

        LocalDate payDate = cn.yqcard.common.Yq.today().plusDays(1);
        cardSpi.activateAfterDiffPay(cardId, payDate);
        CardEntity c = card(cardId);
        assertThat(c.getStatus()).isEqualTo(CardStatus.ACTIVE);
        assertThat(c.getChannelType()).isEqualTo(CardStatus.CHANNEL_CITIZEN);
        assertThat(c.getStartDate()).isEqualTo(payDate);
        assertThat(c.getExpireDate()).isEqualTo(payDate.plusDays(364));
        CardBrief brief = cardSpi.findById(cardId).orElseThrow();
        assertThat(brief.holderVerifyStatus()).isEqualTo(CardStatus.VERIFY_PASSED);

        // 非审核中的卡不能激活
        assertThatThrownBy(() -> cardSpi.activateAfterDiffPay(cardId, payDate))
                .isInstanceOfSatisfying(cn.yqcard.common.BizException.class,
                        e -> assertThat(e.code()).isEqualTo(ErrorCode.STATE_NOT_ALLOWED.code()));
    }

    @Test
    void markRefundedOnlyForRefundableStatuses() throws Exception {
        long userId = userId("spi-refund");
        for (int status : new int[]{0, 1, 3, 5}) {
            long cardId = status == 0 ? newPendingCard(userId, 2)
                    : newActiveCard(userId, 2, "钱七", newIdCard(), "13900040001");
            jdbc.update("UPDATE t_card SET status = ? WHERE id = ?", status, cardId);
            cardSpi.markRefunded(cardId);
            assertThat(card(cardId).getStatus()).isEqualTo(CardStatus.REFUNDED);
            cardSpi.markRefunded(cardId); // 幂等
            assertThat(card(cardId).getStatus()).isEqualTo(CardStatus.REFUNDED);
        }
        long expired = newActiveCard(userId, 2, "钱七", newIdCard(), "13900040002");
        jdbc.update("UPDATE t_card SET status = 2 WHERE id = ?", expired);
        cardSpi.markRefunded(expired);
        assertThat(card(expired).getStatus()).isEqualTo(2);
        long voided = newActiveCard(userId, 2, "钱七", newIdCard(), "13900040003");
        jdbc.update("UPDATE t_card SET status = 6 WHERE id = ?", voided);
        cardSpi.markRefunded(voided);
        assertThat(card(voided).getStatus()).isEqualTo(6);
        cardSpi.markRefunded(99999999L); // 不存在的卡：静默
    }

    @Test
    void verifyCounters() throws Exception {
        long cardId = newActiveCard(userId("spi-verify"), 2, "孙八", ID_CARDS[2], "13900050001");
        cardSpi.onVerifySuccess(cardId);
        cardSpi.onVerifySuccess(cardId);
        CardEntity c = card(cardId);
        assertThat(c.getVerifyCount()).isEqualTo(2);
        assertThat(c.getActivateTime()).isNotNull();
        assertThat(jdbc.queryForObject("SELECT last_verify_time FROM t_card WHERE id = ?", java.time.LocalDateTime.class, cardId))
                .isNotNull();
        // 计数不走乐观锁（version 仍是实名时的 1）
        assertThat(c.getVersion()).isEqualTo(1);
        cardSpi.onVerifyCancelled(cardId);
        cardSpi.onVerifyCancelled(cardId);
        cardSpi.onVerifyCancelled(cardId);
        assertThat(card(cardId).getVerifyCount()).isZero();
        // 非有效卡不能核销
        jdbc.update("UPDATE t_card SET status = 3 WHERE id = ?", cardId);
        assertThatThrownBy(() -> cardSpi.onVerifySuccess(cardId))
                .isInstanceOfSatisfying(cn.yqcard.common.BizException.class,
                        e -> assertThat(e.code()).isEqualTo(ErrorCode.STATE_NOT_ALLOWED.code()));
    }

    @Test
    void briefCarriesMaskedHolderInfo() throws Exception {
        long userId = userId("spi-brief");
        long pending = newPendingCard(userId, 2);
        CardBrief none = cardSpi.findById(pending).orElseThrow();
        assertThat(none.holderMask()).isNull();
        assertThat(none.idCardTail()).isNull();
        assertThat(none.holderVerifyStatus()).isNull();
        assertThat(cardSpi.findByCardNo(none.cardNo())).isPresent();
        assertThat(cardSpi.findByCardNo("YQ0000000000")).isEmpty();

        String id = ID_CARDS[3];
        long active = newActiveCard(userId, 2, "欧阳锋", id, "13900060001");
        jdbc.update("UPDATE t_card_holder SET auth_status = 0, delete_status = 1 WHERE id = (SELECT holder_id FROM t_card WHERE id = ?)", active);
        CardBrief b = cardSpi.findById(active).orElseThrow();
        assertThat(b.holderMask()).isEqualTo("欧阳 *");
        assertThat(b.idCardTail()).isEqualTo(id.substring(14));
        assertThat(b.holderVerifyStatus()).isEqualTo(CardStatus.VERIFY_PASSED);
        assertThat(b.holderAuthStatus()).isEqualTo(CardStatus.AUTH_REVOKED);
        assertThat(b.holderDeleteStatus()).isEqualTo(CardStatus.DELETE_APPLYING);
        assertThat(b.isUsableForVerify()).isTrue();
    }
}

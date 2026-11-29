package cn.yqcard.card.service;

import cn.yqcard.card.CardStatus;
import cn.yqcard.card.service.StudentVerifyService.BatchVerifyResult;
import cn.yqcard.common.BizException;
import cn.yqcard.common.ErrorCode;
import cn.yqcard.trade.TradeCardTestBase;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 学生证审核（文档 5.4.3）：上传、批量通过 / 驳回、每持卡人独立事务。 */
class StudentVerifyServiceImplTest extends TradeCardTestBase {
    @Autowired
    StudentVerifyServiceImpl service;

    /** 造一张「已实名、审核中」的学生卡，返回 holderId。 */
    private long verifyingHolder(String user) throws Exception {
        long userId = userId(user);
        long cardId = newPendingCard(userId, CardStatus.CHANNEL_STUDENT);
        String openid = jdbc.queryForObject("SELECT openid FROM t_user WHERE id = ?", String.class, userId);
        holderService.realname(cardId, userId, openid, new HolderService.RealnameCmd("学生", newIdCard(), "13900200001"));
        return card(cardId).getHolderId();
    }

    @Test
    void submitImages() throws Exception {
        long userId = userId("stu-submit");
        long cardId = newPendingCard(userId, CardStatus.CHANNEL_STUDENT);
        String openid = jdbc.queryForObject("SELECT openid FROM t_user WHERE id = ?", String.class, userId);
        // 未实名 / 待实名状态 → 1001
        assertThatThrownBy(() -> service.submitImages(cardId, userId, openid, List.of("/files/a.jpg")))
                .isInstanceOf(BizException.class).hasMessageContaining("非学生卡或卡状态");
        holderService.realname(cardId, userId, openid, new HolderService.RealnameCmd("学生", newIdCard(), "13900200002"));
        long holderId = card(cardId).getHolderId();

        service.submitImages(cardId, userId, openid, List.of("/files/a.jpg", "/files/b.jpg"));
        Map<String, Object> holder = jdbc.queryForMap("SELECT verify_status, verify_img FROM t_card_holder WHERE id = ?", holderId);
        assertThat(holder.get("verify_status")).isEqualTo(CardStatus.VERIFY_PENDING);
        assertThat(holder.get("verify_img")).isEqualTo("/files/a.jpg,/files/b.jpg");
        assertThat(card(cardId).getStatus()).isEqualTo(CardStatus.VERIFYING);
        // 数量限制
        assertThatThrownBy(() -> service.submitImages(cardId, userId, openid, List.of()))
                .isInstanceOf(BizException.class).hasMessageContaining("1~2");
        assertThatThrownBy(() -> service.submitImages(cardId, userId, openid, List.of("a", "b", "c")))
                .isInstanceOf(BizException.class).hasMessageContaining("1~2");
        // 非本人 → 2002；不存在 → 3001
        assertThatThrownBy(() -> service.submitImages(cardId, userId + 1000, "mock_other", List.of("a")))
                .isInstanceOf(BizException.class)
                .satisfies(e -> assertThat(((BizException) e).code()).isEqualTo(ErrorCode.FORBIDDEN.code()));
        assertThatThrownBy(() -> service.submitImages(99999999L, userId, openid, List.of("a")))
                .isInstanceOf(BizException.class)
                .satisfies(e -> assertThat(((BizException) e).code()).isEqualTo(ErrorCode.CARD_NOT_FOUND.code()));
        // 已驳回 → 1001
        jdbc.update("UPDATE t_card_holder SET verify_status = 2 WHERE id = ?", holderId);
        assertThatThrownBy(() -> service.submitImages(cardId, userId, openid, List.of("a")))
                .isInstanceOf(BizException.class).hasMessage("学生证已驳回，请在订单页选择补差价或退款");
    }

    @Test
    void passActivatesCardAndNotifies() throws Exception {
        long holderId = verifyingHolder("stu-pass");
        long cardId = jdbc.queryForObject("SELECT id FROM t_card WHERE holder_id = ?", Long.class, holderId);
        LocalDate today = cn.yqcard.common.Yq.today();

        BatchVerifyResult result = service.pass(List.of(holderId));
        assertThat(result.success()).isEqualTo(1);
        assertThat(result.failed()).isEmpty();
        assertThat(card(cardId).getStatus()).isEqualTo(CardStatus.ACTIVE);
        assertThat(card(cardId).getStartDate()).isEqualTo(today);
        assertThat(card(cardId).getExpireDate()).isEqualTo(today.plusDays(364));
        Map<String, Object> holder = jdbc.queryForMap("SELECT * FROM t_card_holder WHERE id = ?", holderId);
        assertThat(holder.get("verify_status")).isEqualTo(CardStatus.VERIFY_PASSED);
        assertThat(holder.get("verify_time")).isNotNull();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM t_audit_log WHERE action = 'student_verify_pass' AND target_type = 'card_holder' "
                + "AND target_id = ?", Integer.class, String.valueOf(holderId))).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT summary FROM t_audit_log WHERE action = 'student_verify_pass' AND target_id = ?",
                String.class, String.valueOf(holderId))).contains(card(cardId).getCardNo().substring(8));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM t_notify_log WHERE scene = 'student_verify_result' AND biz_id = ?",
                Integer.class, String.valueOf(cardId))).isEqualTo(2); // 订阅 + 短信
        assertThat(jdbc.queryForObject("SELECT receiver FROM t_notify_log WHERE scene = 'student_verify_result' AND channel = 'sms' "
                + "AND biz_id = ?", String.class, String.valueOf(cardId))).hasSize(4);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM t_audit_log WHERE action = 'student_verify_batch'", Integer.class))
                .isGreaterThanOrEqualTo(1);
        // 重复通过 → failed「已处理」
        BatchVerifyResult again = service.pass(List.of(holderId));
        assertThat(again.success()).isZero();
        assertThat(again.failed()).hasSize(1);
        assertThat(again.failed().get(0).holderId()).isEqualTo(holderId);
        assertThat(again.failed().get(0).reason()).isEqualTo("该申请已处理");
    }

    @Test
    void rejectKeepsCardVerifyingAndTellsDeadline() throws Exception {
        long holderId = verifyingHolder("stu-reject");
        long cardId = jdbc.queryForObject("SELECT id FROM t_card WHERE holder_id = ?", Long.class, holderId);
        assertThatThrownBy(() -> service.reject(List.of(holderId), " "))
                .isInstanceOf(BizException.class).hasMessage("驳回原因必填");
        assertThatThrownBy(() -> service.reject(List.of(holderId), "x".repeat(101)))
                .isInstanceOf(BizException.class).hasMessageContaining("100");

        BatchVerifyResult result = service.reject(List.of(holderId), "模糊不清");
        assertThat(result.success()).isEqualTo(1);
        Map<String, Object> holder = jdbc.queryForMap("SELECT * FROM t_card_holder WHERE id = ?", holderId);
        assertThat(holder.get("verify_status")).isEqualTo(CardStatus.VERIFY_REJECTED);
        assertThat(holder.get("verify_reject_reason")).isEqualTo("模糊不清");
        assertThat(holder.get("verify_time")).isNotNull();
        assertThat(card(cardId).getStatus()).isEqualTo(CardStatus.VERIFYING);
        assertThat(card(cardId).getStartDate()).isNull();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM t_audit_log WHERE action = 'student_verify_reject' AND target_id = ?",
                Integer.class, String.valueOf(holderId))).isEqualTo(1);
        String sms = jdbc.queryForObject("SELECT content FROM t_notify_log WHERE scene = 'student_verify_result' AND channel = 'sms' "
                + "AND biz_id = ?", String.class, String.valueOf(cardId));
        String deadline = cn.yqcard.common.Yq.now().plusDays(7).format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"))
                .substring(0, 10);
        assertThat(sms).contains("学生证审核未通过").contains(deadline).contains("补差价").contains("自动全额退款");
        assertThat(jdbc.queryForObject("SELECT content FROM t_notify_log WHERE scene = 'student_verify_result' AND channel = 'subscribe' "
                + "AND biz_id = ?", String.class, String.valueOf(cardId))).contains("deadline=" + deadline);
        // 重复驳回 → failed
        assertThat(service.reject(List.of(holderId), "再驳").failed()).hasSize(1);
    }

    @Test
    void batchPartialFailure() throws Exception {
        long okHolder = verifyingHolder("stu-batch");
        long okCard = jdbc.queryForObject("SELECT id FROM t_card WHERE holder_id = ?", Long.class, okHolder);
        BatchVerifyResult result = service.pass(List.of(99999999L, okHolder, 88888888L));
        assertThat(result.success()).isEqualTo(1);
        assertThat(result.failed()).extracting(StudentVerifyService.FailedHolder::holderId).containsExactlyInAnyOrder(99999999L, 88888888L);
        assertThat(result.failed().get(0).reason()).isEqualTo("持卡人不存在");
        assertThat(card(okCard).getStatus()).isEqualTo(CardStatus.ACTIVE);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM t_audit_log WHERE action = 'student_verify_batch' AND summary LIKE '%success=1 failed=2%'",
                Integer.class)).isGreaterThanOrEqualTo(1);
    }

    /**
     * 每个持卡人独立事务：测试方法自身不开事务，失败项回滚、成功项真实提交
     * （生产环境里批量审核就是逐条独立事务）。
     */
    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void eachHolderCommitsIndependently() throws Exception {
        String user = "stu-notx-" + tag();
        long userId = userId(user);
        long cardId = newPendingCard(userId, CardStatus.CHANNEL_STUDENT);
        String openid = jdbc.queryForObject("SELECT openid FROM t_user WHERE id = ?", String.class, userId);
        holderService.realname(cardId, userId, openid, new HolderService.RealnameCmd("学生", newIdCard(), "13900210001"));
        long holderId = card(cardId).getHolderId();
        try {
            BatchVerifyResult result = service.pass(List.of(holderId, 4242424242L));
            assertThat(result.success()).isEqualTo(1);
            assertThat(result.failed()).hasSize(1);
            // 独立连接读：已提交
            Integer status = jdbc.queryForObject("SELECT status FROM t_card WHERE id = ?", Integer.class, cardId);
            assertThat(status).isEqualTo(CardStatus.ACTIVE);
            Integer committed = jdbc.queryForObject("SELECT COUNT(*) FROM t_card c JOIN t_card_holder h ON h.id = c.holder_id "
                    + "WHERE c.id = ? AND h.verify_status = 1", Integer.class, cardId);
            assertThat(committed).isEqualTo(1);
        } finally {
            cleanupCommitted(userId, cardId, holderId);
        }
    }

    private void cleanupCommitted(long userId, long cardId, long holderId) {
        Long orderId = jdbc.queryForObject("SELECT order_id FROM t_card WHERE id = ?", Long.class, cardId);
        jdbc.update("DELETE FROM t_notify_log WHERE biz_id IN (?, ?)", String.valueOf(cardId), String.valueOf(holderId));
        jdbc.update("DELETE FROM t_audit_log WHERE target_id IN (?, ?)", String.valueOf(holderId), String.valueOf(cardId));
        jdbc.update("DELETE FROM t_card WHERE id = ?", cardId);
        jdbc.update("DELETE FROM t_card_holder WHERE id = ?", holderId);
        if (orderId != null) {
            jdbc.update("DELETE FROM t_order_ext WHERE order_id = ?", orderId);
            jdbc.update("DELETE FROM t_order WHERE id = ?", orderId);
        }
        jdbc.update("DELETE FROM t_user WHERE id = ?", userId);
    }
}

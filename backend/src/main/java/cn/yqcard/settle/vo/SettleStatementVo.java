package cn.yqcard.settle.vo;

import cn.yqcard.settle.entity.SettleStatementEntity;
import cn.yqcard.settle.SettleConsts;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 结算单（后台 #79 预览与景区端 #31 / #32 共用）。金额为 BigDecimal，序列化为两位小数字符串。
 *
 * @param cancelledCount 已撤销笔数（景区端详情单列；列表里为 null）
 */
public record SettleStatementVo(Long id, Long merchantId, String merchantName, String settleMonth, Integer version,
                                Integer verifyCount, BigDecimal unitPrice, BigDecimal countAmount,
                                BigDecimal adjustAmount, BigDecimal capDeduction, BigDecimal payableAmount,
                                Integer status, String statusName, Integer confirmType, String confirmTypeName,
                                LocalDateTime confirmTime, LocalDate confirmDeadline, String objectionReason,
                                LocalDateTime objectionTime, List<Long> objectionRecordIds, Integer reviewRounds,
                                LocalDateTime payTime, String payVoucher, String remark, Integer cancelledCount) {

    public static SettleStatementVo of(SettleStatementEntity e, ObjectMapper objectMapper) {
        return of(e, objectMapper, null);
    }

    public static SettleStatementVo of(SettleStatementEntity e, ObjectMapper objectMapper, Integer cancelledCount) {
        return new SettleStatementVo(e.getId(), e.getMerchantId(), e.getMerchantName(), e.getSettleMonth(),
                e.getVersion(), e.getVerifyCount(), e.getUnitPrice(), e.getCountAmount(), e.getAdjustAmount(),
                e.getCapDeduction(), e.getPayableAmount(), e.getStatus(), SettleConsts.statusName(e.getStatus()),
                e.getConfirmType(), SettleConsts.confirmTypeName(e.getConfirmType()), e.getConfirmTime(),
                e.getConfirmDeadline(), e.getObjectionReason(), e.getObjectionTime(),
                parseIds(e.getObjectionRecordIds(), objectMapper), e.getReviewRounds(), e.getPayTime(),
                e.getPayVoucher(), e.getRemark(), cancelledCount);
    }

    private static List<Long> parseIds(String json, ObjectMapper objectMapper) {
        if (json == null || json.isBlank()) {
            return null;
        }
        try {
            return objectMapper.readValue(json, new TypeReference<List<Long>>() {
            });
        } catch (Exception e) {
            return null;
        }
    }
}

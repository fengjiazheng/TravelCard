package cn.yqcard.framework.spi;

import cn.yqcard.common.BizException;
import cn.yqcard.common.ErrorCode;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

/**
 * 跨模块调用契约（SPI）。接口由脚手架定义并冻结，各业务模块提供实现（@Service，命名 XxxSpiImpl）。
 *
 * <p>规则：
 * <ul>
 *   <li>调用方只依赖本包的接口，不直接依赖其他模块的 Service / Mapper / Entity；</li>
 *   <li>实现方法如果写库，必须加入调用方的事务（默认传播级别 REQUIRED 即可）；</li>
 *   <li>需要新增方法时不要改本包，向主控报告；</li>
 *   <li>可能出现循环依赖的注入点加 {@code @Lazy}。</li>
 * </ul>
 */
public final class SpiModels {
    private SpiModels() {
    }

    /** 从 SPI 实现里抛出的业务拒绝原因（例如名单导入某一行失败）。 */
    public static BizException reject(String reason) {
        return BizException.param(reason);
    }

    /** 卡产品（trade 模块提供数据）。 */
    public record ProductBrief(long id, String productName, int validDays, int realnameLimitDays,
                               String benefitDesc, String usageRules, String refundRuleText, int status) {
    }

    /** 价格规则（trade 模块提供数据）。 */
    public record PriceRuleBrief(long id, long productId, int channelType, BigDecimal price, int minQty,
                                 int maxQty, int stockLimit, int soldCount, int status) {
    }

    /** 卡实例概要（card 模块提供数据）。holderMask 等持卡人字段未实名时为 null。 */
    public record CardBrief(long id, String cardNo, long productId, Long orderId, Long channelOrderId,
                            int channelType, int sourceType, Long holderId, int status,
                            LocalDate realnameDeadline, LocalDate startDate, LocalDate expireDate,
                            int verifyCount, String holderMask, String idCardTail, Integer holderVerifyStatus,
                            Integer holderAuthStatus, Integer holderDeleteStatus) {
        public boolean isUsableForVerify() {
            return status == 1;
        }
    }

    /** 名单批量开卡指令（channel 模块 → card 模块）。持卡人明文只在本对象里一次性传递，不得落日志。 */
    public record BatchOpenCmd(long channelOrderId, long productId, String realName, String idCardNo,
                               String mobile) {
        @Override
        public String toString() {
            // 禁止把证件号打进日志
            return "BatchOpenCmd[channelOrderId=" + channelOrderId + ", productId=" + productId + "]";
        }
    }

    /** 可结算的核销记录（verify 模块提供数据，settle 模块使用）。 */
    public record BillableRecord(long recordId, long cardId, String cardNo, String holderMask, long merchantId,
                                String merchantName, LocalDateTime verifyTime, int verifyType,
                                BigDecimal settlePrice) {
    }

    /** 商户（verify 模块拥有商户与权益配置）。 */
    public record MerchantBrief(long id, String merchantName, int merchantType, String tier, String regionName,
                                String address, Double lng, Double lat, String openTime, String phone,
                                String coverImgs, String intro, int sort, int status) {
    }

    /** 权益配置（verify 模块拥有）。 */
    public record BenefitBrief(long id, long merchantId, long productId, int benefitType, BigDecimal discountRate,
                               int limitPerDay, int limitPerYear, List<String> excludeDates, BigDecimal settlePrice,
                               LocalDate validFrom, LocalDate validTo, String benefitDesc, int status) {
    }

    /** 工会单位（channel 模块提供数据）。 */
    public record ChannelBrief(long id, String channelName, int unitType, String contactName,
                              String contactMobileMask, String inviteCode, int status) {
    }

    /** 统一把「找不到」表达成对应的业务错误码。 */
    public static <T> T orElseThrow(Optional<T> optional, ErrorCode errorCode) {
        return optional.orElseThrow(() -> new BizException(errorCode));
    }
}

package cn.yqcard.framework.spi;

import cn.yqcard.framework.spi.SpiModels.BatchOpenCmd;
import cn.yqcard.framework.spi.SpiModels.CardBrief;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

/**
 * 卡实例生命周期（card 模块实现）。被 trade / verify / channel / settle 模块调用。
 *
 * <p>状态流转见开发文档 5.12 卡状态机。
 */
public interface CardSpi {
    Optional<CardBrief> findByCardNo(String cardNo);

    Optional<CardBrief> findById(long cardId);

    List<CardBrief> listByOrder(long orderId);

    /**
     * 购卡支付成功开卡（自购，source_type=1）：生成 qty 张待实名卡（status=0），
     * realname_deadline = 今天 + 90 天；start_date / expire_date 留空待实名时写入。
     * 幂等：同一 orderId + seqNo 不会重复生成。
     *
     * @return 本次实际新生成的卡 id（重复调用返回空列表）
     */
    List<Long> createPendingCardsForOrder(long orderId, long productId, int channelType, int qty);

    /**
     * 兑换码兑换成功（source_type=2）：生成 1 张待实名卡；start_date = 今天，
     * expire_date = 今天 + 364 天，realname_deadline = 今天 + 90 天。
     */
    long createPendingCardFromRedeem(long channelOrderId, long productId);

    /**
     * 名单批量开卡（source_type=3）：开卡即实名、直接有效（status=1），起算日 = 今天。
     * 持卡人信息由卡模块落库并做一证 2 张校验；失败抛 BizException，message 即错误原因文案
     * （例如「该身份证已持有 2 张卡」「身份证号格式或校验位错误」）。
     */
    long createActiveCardForBatch(BatchOpenCmd cmd);

    /** 续费支付成功：未过期在原到期日上顺延 365 天；已过期自支付日重新起算（文档 5.7）。 */
    void renew(long cardId, LocalDate payDate);

    /** 学生证驳回后补差价支付成功：卡由审核中置有效、渠道改市民、起算日 = 支付日。 */
    void activateAfterDiffPay(long cardId, LocalDate payDate);

    /** 退款完成：卡置为已退款（status=4）。 */
    void markRefunded(long cardId);

    /** 核销成功：verify_count + 1、更新最后核销时间（由核销模块在核销事务内调用）。 */
    void onVerifySuccess(long cardId);

    /** 核销撤销：verify_count − 1（不低于 0）。 */
    void onVerifyCancelled(long cardId);
}

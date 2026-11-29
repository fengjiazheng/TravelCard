package cn.yqcard.channel;

import cn.yqcard.channel.redeem.RedeemCodeEntity;
import cn.yqcard.channel.redeem.RedeemCodeMapper;
import cn.yqcard.channel.registry.ChannelService;
import cn.yqcard.common.Yq;
import cn.yqcard.framework.spi.ChannelSpi;
import cn.yqcard.framework.spi.SpiModels.ChannelBrief;
import cn.yqcard.platform.audit.AuditLogService;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;

/**
 * {@link ChannelSpi} 实现：给 card 模块的定时任务与通知用。
 *
 * <p>{@link #voidRedeemCodeByCard} 写库，加入调用方（card 定时任务）的事务；幂等：没匹配到行不抛异常。
 */
@Slf4j
@Service
public class ChannelSpiImpl implements ChannelSpi {
    /** invalid_reason 列长 100。 */
    private static final int REASON_MAX = 100;

    private final ChannelService channelService;
    private final RedeemCodeMapper redeemCodeMapper;
    private final AuditLogService auditLog;

    public ChannelSpiImpl(ChannelService channelService, RedeemCodeMapper redeemCodeMapper, AuditLogService auditLog) {
        this.channelService = channelService;
        this.redeemCodeMapper = redeemCodeMapper;
        this.auditLog = auditLog;
    }

    @Override
    public Optional<ChannelBrief> findChannel(long channelId) {
        return channelService.findById(channelId).map(channelService::toBrief);
    }

    /** 兑换码卡超 90 天未实名：把该卡对应的「已使用」兑换码置为已作废。 */
    @Override
    @Transactional
    public void voidRedeemCodeByCard(long cardId, String reason) {
        String r = truncate(reason);
        RedeemCodeEntity code = redeemCodeMapper.selectOne(new LambdaQueryWrapper<RedeemCodeEntity>()
                .eq(RedeemCodeEntity::getCardId, cardId)
                .eq(RedeemCodeEntity::getStatus, ChannelStatus.CODE_USED)
                .last("LIMIT 1"));
        if (code == null) {
            // 没有匹配的码（不是兑换码开的卡、或已经作废过）：幂等，直接返回
            return;
        }
        redeemCodeMapper.update(null, new LambdaUpdateWrapper<RedeemCodeEntity>()
                .eq(RedeemCodeEntity::getId, code.getId())
                .eq(RedeemCodeEntity::getStatus, ChannelStatus.CODE_USED)
                .set(RedeemCodeEntity::getStatus, ChannelStatus.CODE_VOID)
                .set(RedeemCodeEntity::getInvalidTime, Yq.now())
                .set(RedeemCodeEntity::getInvalidReason, r));
        auditLog.logSystem("redeem_void_by_card", "redeem_code", code.getId(),
                "兑换码作废（卡 " + cardId + "）：" + r);
        log.info("兑换码因卡未实名作废 codeId={} cardId={} reason={}", code.getId(), cardId, r);
    }

    private static String truncate(String reason) {
        if (reason == null || reason.isBlank()) {
            return ChannelStatus.INVALID_REASON_UNREALNAME;
        }
        String r = reason.trim();
        return r.length() > REASON_MAX ? r.substring(0, REASON_MAX) : r;
    }
}

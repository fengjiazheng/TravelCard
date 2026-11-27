package cn.yqcard.framework.spi;

import cn.yqcard.framework.spi.SpiModels.ChannelBrief;

import java.util.Optional;

/** 工会渠道域能力（channel 模块实现）。被 card 模块的定时任务与通知调用。 */
public interface ChannelSpi {
    /** 兑换码卡因领取后超 90 天未实名作废时，把对应兑换码置为已作废（status=2）。 */
    void voidRedeemCodeByCard(long cardId, String reason);

    Optional<ChannelBrief> findChannel(long channelId);
}

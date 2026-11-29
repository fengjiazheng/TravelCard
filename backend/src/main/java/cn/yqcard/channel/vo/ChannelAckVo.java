package cn.yqcard.channel.vo;

/** 只需要回「已受理」的写接口的统一返回：{@code {ok:true}}。 */
public record ChannelAckVo(boolean ok) {

    public static ChannelAckVo accepted() {
        return new ChannelAckVo(true);
    }
}

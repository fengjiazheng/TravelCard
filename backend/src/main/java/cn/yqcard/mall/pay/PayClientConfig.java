package cn.yqcard.mall.pay;

import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** 支付通道装配：默认使用 mock；接入真实微信支付时提供另一个 WechatPayClient bean 即可替换。 */
@Configuration
public class PayClientConfig {

    @Bean
    @ConditionalOnMissingBean(WechatPayClient.class)
    public WechatPayClient wechatPayClient() {
        return new WechatPayClient.Mock();
    }
}

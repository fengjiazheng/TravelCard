package cn.yqcard;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * 阳泉文旅卡后端入口。
 *
 * <p>模块划分（包即模块，详见 SPEC.md）：
 * <ul>
 *   <li>cn.yqcard.common / framework / platform / mall —— 脚手架（主控持有）</li>
 *   <li>cn.yqcard.trade —— 产品价格、订单扩展、支付事件、退款</li>
 *   <li>cn.yqcard.card —— 卡实例、实名、学生证、隐私</li>
 *   <li>cn.yqcard.verify —— 动态码、核销、撤销、补录、复核、商户与权益</li>
 *   <li>cn.yqcard.channel —— 工会建档、团购单、兑换码、名单导入</li>
 *   <li>cn.yqcard.settle —— 结算、封顶核减、异议处理</li>
 * </ul>
 * Mapper 接口一律加 {@code @Mapper} 注解，由 MyBatis-Plus 自动扫描，不需要 MapperScan。
 */
@SpringBootApplication
@ConfigurationPropertiesScan
@EnableScheduling
@EnableAsync
public class YqCardApplication {
    public static void main(String[] args) {
        SpringApplication.run(YqCardApplication.class, args);
    }
}

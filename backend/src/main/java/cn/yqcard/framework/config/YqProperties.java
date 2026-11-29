package cn.yqcard.framework.config;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 配置项（application.yml 的 yq 节）。含义见各字段注释。
 */
@Getter
@Setter
@ConfigurationProperties(prefix = "yq")
public class YqProperties {
    private Jwt jwt = new Jwt();
    private Crypto crypto = new Crypto();
    private Code code = new Code();
    private Sms sms = new Sms();
    private Notify notify = new Notify();
    private Admin admin = new Admin();
    private Upload upload = new Upload();
    private Channel channel = new Channel();

    @Getter
    @Setter
    public static class Jwt {
        /** 签名密钥（HS256），生产必须从环境变量注入。 */
        private String secret;
        private long userTtlHours = 720;
        private long verifyTtlHours = 12;
        private long channelTtlHours = 168;
        private long adminTtlHours = 12;

        public long ttlHours(String audience) {
            return switch (audience) {
                case "verify" -> verifyTtlHours;
                case "channel" -> channelTtlHours;
                case "admin" -> adminTtlHours;
                default -> userTtlHours;
            };
        }
    }

    @Getter
    @Setter
    public static class Crypto {
        /** 实名信息加密口令，代码内取 SHA-256 得到 AES-256 密钥。 */
        private String secret;
    }

    @Getter
    @Setter
    public static class Code {
        /** 动态码 HMAC 密钥，逗号分隔；第一把用于签发，全部用于校验（轮换期新旧并行）。 */
        private String hmacKeys;
    }

    @Getter
    @Setter
    public static class Sms {
        /** true = 不真实发送，固定验证码 mockFixedCode，仍写 t_sms_code。 */
        private boolean mock = true;
        private String mockFixedCode = "123456";
    }

    @Getter
    @Setter
    public static class Notify {
        /** true = 订阅消息 / 短信 / 告警只写 t_notify_log，不真实发送。 */
        private boolean mock = true;
    }

    @Getter
    @Setter
    public static class Admin {
        /** 首次启动自动创建 admin / ops01 / fin01 三个后台账号（仅建议在 dev/test 开启）。 */
        private boolean bootstrapEnabled = true;
        private String bootstrapPassword = "yqcard123";
    }

    @Getter
    @Setter
    public static class Upload {
        /** 上传文件落盘目录。 */
        private String dir = "./var/uploads";
    }

    @Getter
    @Setter
    public static class Channel {
        /**
         * 工会 H5 入口链接的协议 + 主机（如 https://card.xxx.com），后台建档时拼成 {entryBase}/gh/{邀请码}。
         * 为空时按当前请求的地址拼（生产走反向代理、前端与接口同源时适用）；
         * 开发环境工会 H5 跑在另一个端口（5175），由 scripts/backend.sh run 注入 http://localhost:5175。
         */
        private String entryBase = "";
    }
}

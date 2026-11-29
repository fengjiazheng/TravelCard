package cn.yqcard.platform.auditlog;

import org.springframework.stereotype.Component;

import java.util.regex.Pattern;

/**
 * 审计日志返回前的兜底脱敏（文档 6.5：身份证、手机号禁止明文出现在接口返回值中）。
 * 写入方已负责脱敏；这里对 before / after JSON 再做一遍按模式的脱敏，防止某模块漏掉。
 */
@Component
public class AuditLogMasker {

    /** 18 位身份证：前 4 位 + 10 个 * + 后 4 位 */
    private static final Pattern ID_CARD = Pattern.compile("(?<![\\dXx])(\\d{4})\\d{10}(\\d{3}[\\dXx])(?![\\dXx])");
    /** 11 位手机号：前 3 位 + **** + 后 4 位 */
    private static final Pattern MOBILE = Pattern.compile("(?<!\\d)(1\\d{2})\\d{4}(\\d{4})(?!\\d)");

    public String mask(String json) {
        if (json == null || json.isBlank()) {
            return json;
        }
        String masked = ID_CARD.matcher(json).replaceAll("$1**********$2");
        return MOBILE.matcher(masked).replaceAll("$1****$2");
    }
}

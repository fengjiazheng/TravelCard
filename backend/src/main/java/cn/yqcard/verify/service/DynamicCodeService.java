package cn.yqcard.verify.service;

import cn.yqcard.common.BizException;
import cn.yqcard.common.ErrorCode;
import cn.yqcard.common.Yq;
import cn.yqcard.framework.config.YqProperties;
import cn.yqcard.platform.param.ParamService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.List;
import java.util.regex.Pattern;

/**
 * 动态码（开发文档 5.5.1）：
 * <pre>
 * slice = floor(unix秒 / ttl)；msg = cardNo + "|" + slice；mac = HMAC-SHA256(key, msg)；
 * code = Base32(mac)[0:12]（RFC 4648，A-Z2-7，无填充），展示与接口里用 4-4-4 分组。
 * </pre>
 * 密钥来自 yq.code.hmac-keys（逗号分隔）：第一把用于签发，全部用于校验（轮换期新旧并行）。
 * 周期 code.ttl_seconds、容差 code.accept_slices 读全局参数。
 *
 * <p>校验：归一化（去空白、转大写、去掉分组横线）后用每把密钥对 [当前 − accept, 当前 + accept] 的时间片重算，
 * 恒定时间比较；都不命中再回看约 10 分钟内的旧片，命中判为 3006（已过期），否则 3005（无效）。
 */
@Service
public class DynamicCodeService {
    /** 接受窗口之外再往回看的片数：30 秒周期下约 10 分钟，能在这里匹配上的说明码只是过期了。 */
    static final int EXPIRED_LOOKBACK_SLICES = 20;
    private static final Pattern CODE = Pattern.compile("^[A-Z2-7]{12}$");
    private static final String ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567";
    private static final String HMAC = "HmacSHA256";

    private final List<SecretKeySpec> keys;
    private final ParamService paramService;

    @Autowired
    public DynamicCodeService(YqProperties properties, ParamService paramService) {
        this(splitKeys(properties.getCode().getHmacKeys()), paramService);
    }

    /** 显式传入密钥列表（第一把签发、全部校验），供密钥轮换测试使用。 */
    public DynamicCodeService(List<String> keys, ParamService paramService) {
        if (keys == null || keys.isEmpty()) {
            throw new IllegalStateException("yq.code.hmac-keys 未配置");
        }
        this.keys = keys.stream().map(k -> new SecretKeySpec(k.getBytes(StandardCharsets.UTF_8), HMAC)).toList();
        this.paramService = paramService;
    }

    /** 签发结果。code 为分组形式（XXXX-XXXX-XXXX），raw 为无分组的 12 位。 */
    public record Issued(String cardNo, String code, String raw, long slice, long expireAt, long ttlSeconds) {
    }

    private static List<String> splitKeys(String hmacKeys) {
        if (hmacKeys == null || hmacKeys.isBlank()) {
            throw new IllegalStateException("yq.code.hmac-keys 未配置");
        }
        return Arrays.stream(hmacKeys.split(",")).map(String::trim).filter(s -> !s.isEmpty()).toList();
    }

    /** 当前时间片的码。 */
    public Issued issue(String cardNo) {
        long ttl = ttl();
        String no = normalizeCardNo(cardNo);
        long slice = Yq.epochSecond() / ttl;
        String raw = compute(keys.get(0), no, slice);
        return new Issued(no, group(raw), raw, slice, (slice + 1) * ttl, ttl);
    }

    /** 指定时间片的码（无分组），供测试与追溯。 */
    public String codeFor(String cardNo, long slice) {
        return compute(keys.get(0), normalizeCardNo(cardNo), slice);
    }

    /**
     * 校验动态码，返回命中的时间片。
     *
     * @throws BizException 3005 格式不对 / 无效；3006 已过期
     */
    public long verify(String cardNo, String dynamicCode) {
        String input = normalize(dynamicCode);
        if (!CODE.matcher(input).matches()) {
            throw new BizException(ErrorCode.CODE_INVALID);
        }
        String no = normalizeCardNo(cardNo);
        long current = Yq.epochSecond() / ttl();
        int accept = paramService.getInt("code.accept_slices");
        byte[] expected = input.getBytes(StandardCharsets.UTF_8);

        // 离当前片越近越优先：0, −1, +1, −2, +2 …
        for (int offset = 0; offset <= accept; offset++) {
            if (offset == 0) {
                if (matchesAnyKey(no, current, expected)) {
                    return current;
                }
            } else {
                if (matchesAnyKey(no, current - offset, expected)) {
                    return current - offset;
                }
                if (matchesAnyKey(no, current + offset, expected)) {
                    return current + offset;
                }
            }
        }
        for (long slice = current - accept - 1; slice >= current - accept - EXPIRED_LOOKBACK_SLICES; slice--) {
            if (matchesAnyKey(no, slice, expected)) {
                throw new BizException(ErrorCode.CODE_EXPIRED);
            }
        }
        throw new BizException(ErrorCode.CODE_INVALID);
    }

    private boolean matchesAnyKey(String cardNo, long slice, byte[] expected) {
        for (SecretKeySpec key : keys) {
            byte[] actual = compute(key, cardNo, slice).getBytes(StandardCharsets.UTF_8);
            if (MessageDigest.isEqual(actual, expected)) {
                return true;
            }
        }
        return false;
    }

    private int ttl() {
        int ttl = paramService.getInt("code.ttl_seconds");
        if (ttl <= 0) {
            throw new IllegalStateException("code.ttl_seconds 必须大于 0");
        }
        return ttl;
    }

    private static String normalizeCardNo(String cardNo) {
        if (cardNo == null || cardNo.isBlank()) {
            throw BizException.param("卡号不能为空");
        }
        return cardNo.trim().toUpperCase();
    }

    /** 去空白、转大写、去掉分组横线。 */
    private static String normalize(String dynamicCode) {
        if (dynamicCode == null) {
            throw new BizException(ErrorCode.CODE_INVALID);
        }
        return dynamicCode.replaceAll("[\\s\\-－]", "").toUpperCase();
    }

    static String group(String raw) {
        return raw.substring(0, 4) + "-" + raw.substring(4, 8) + "-" + raw.substring(8, 12);
    }

    private static String compute(SecretKeySpec key, String cardNo, long slice) {
        try {
            Mac mac = Mac.getInstance(HMAC);
            mac.init(key);
            return base32(mac.doFinal((cardNo + "|" + slice).getBytes(StandardCharsets.UTF_8))).substring(0, 12);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("动态码计算失败", e);
        }
    }

    /** RFC 4648 Base32（字母表 A-Z2-7，无填充）。 */
    static String base32(byte[] data) {
        StringBuilder sb = new StringBuilder((data.length * 8 + 4) / 5);
        int buffer = 0;
        int bits = 0;
        for (byte b : data) {
            buffer = (buffer << 8) | (b & 0xFF);
            bits += 8;
            while (bits >= 5) {
                sb.append(ALPHABET.charAt((buffer >>> (bits - 5)) & 0x1F));
                bits -= 5;
            }
        }
        if (bits > 0) {
            sb.append(ALPHABET.charAt((buffer << (5 - bits)) & 0x1F));
        }
        return sb.toString();
    }
}

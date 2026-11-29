package cn.yqcard.platform.upload;

import cn.yqcard.common.BizException;
import cn.yqcard.common.Yq;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * 上传文件的 bizType 规则（文档 8.2 / #98）：扩展名与大小上限。
 *
 * <ul>
 *   <li>student_verify 学生证照片：jpg / png，单张 ≤ 5MB；</li>
 *   <li>contract 合同扫描件：pdf / jpg / png，≤ 20MB；</li>
 *   <li>voucher 付款回单：pdf / jpg / png，≤ 20MB；</li>
 *   <li>merchant 景区图片：jpg / png，≤ 5MB。</li>
 * </ul>
 */
public final class UploadRules {

    public static final String BIZ_STUDENT_VERIFY = "student_verify";
    public static final String BIZ_CONTRACT = "contract";
    public static final String BIZ_VOUCHER = "voucher";
    public static final String BIZ_MERCHANT = "merchant";

    private static final long MB = 1024L * 1024;
    private static final Map<String, Rule> RULES = Map.of(
            BIZ_STUDENT_VERIFY, new Rule(List.of("jpg", "jpeg", "png"), 5 * MB),
            BIZ_CONTRACT, new Rule(List.of("pdf", "jpg", "jpeg", "png"), 20 * MB),
            BIZ_VOUCHER, new Rule(List.of("pdf", "jpg", "jpeg", "png"), 20 * MB),
            BIZ_MERCHANT, new Rule(List.of("jpg", "jpeg", "png"), 5 * MB));

    /** 展示用的顺序（Map.of 无序）。 */
    private static final List<String> ORDERED_TYPES = List.of(BIZ_STUDENT_VERIFY, BIZ_CONTRACT, BIZ_VOUCHER, BIZ_MERCHANT);

    private UploadRules() {
    }

    /** bizType 是否合法。 */
    public static boolean known(String bizType) {
        return bizType != null && RULES.containsKey(bizType);
    }

    public static List<String> knownTypes() {
        return ORDERED_TYPES;
    }

    /** 校验文件；不满足抛 1001。返回落盘用的扩展名。 */
    public static String check(String bizType, String originalFilename, long size) {
        Rule rule = RULES.get(bizType);
        if (rule == null) {
            throw BizException.param("bizType 只能是 " + String.join(" / ", ORDERED_TYPES));
        }
        int dot = originalFilename == null ? -1 : originalFilename.lastIndexOf('.');
        if (dot < 0 || dot == originalFilename.length() - 1) {
            throw BizException.param("文件缺少扩展名");
        }
        String ext = originalFilename.substring(dot + 1).toLowerCase(Locale.ROOT);
        if (!rule.extensions().contains(ext)) {
            throw BizException.param("文件格式不符：" + bizType + " 只接受 " + String.join(" / ", rule.extensions()));
        }
        if (size <= 0) {
            throw BizException.param("文件为空");
        }
        if (size > rule.maxBytes()) {
            throw BizException.param("文件过大：" + bizType + " 单文件上限 " + (rule.maxBytes() / MB) + "MB");
        }
        return ext;
    }

    /** 文件名：<bizType>/<yyyy>/<MM>/<随机串>.<ext>（按月分目录，文件名随机不可猜测）。 */
    public static String objectKey(String bizType, String ext) {
        return bizType + "/" + Yq.today().getYear() + "/" + String.format("%02d", Yq.today().getMonthValue()) + "/"
                + UUID.randomUUID().toString().replace("-", "") + "." + ext;
    }

    /**
     * 按文件头识别真实类型（jpg / png / gif / pdf / webp），识别不出返回 null。
     * 只认扩展名会把可执行文件当图片存下来，所以落盘前再对一次文件头。
     */
    public static String sniff(byte[] head) {
        if (head == null) {
            return null;
        }
        if (head.length >= 3 && (head[0] & 0xFF) == 0xFF && (head[1] & 0xFF) == 0xD8 && (head[2] & 0xFF) == 0xFF) {
            return "jpg";
        }
        if (head.length >= 8 && (head[0] & 0xFF) == 0x89 && head[1] == 'P' && head[2] == 'N' && head[3] == 'G') {
            return "png";
        }
        if (head.length >= 5 && head[0] == '%' && head[1] == 'P' && head[2] == 'D' && head[3] == 'F' && head[4] == '-') {
            return "pdf";
        }
        if (head.length >= 4 && head[0] == 'G' && head[1] == 'I' && head[2] == 'F' && head[3] == '8') {
            return "gif";
        }
        if (head.length >= 12 && head[0] == 'R' && head[1] == 'I' && head[2] == 'F' && head[3] == 'F'
                && head[8] == 'W' && head[9] == 'E' && head[10] == 'B' && head[11] == 'P') {
            return "webp";
        }
        return null;
    }

    /** 文件头与扩展名是否相符（jpeg 与 jpg 视为同一种）；识别不出文件头的一律拒绝。 */
    public static boolean contentMatches(String ext, byte[] head) {
        String detected = sniff(head);
        if (detected == null) {
            return false;
        }
        String normalized = "jpeg".equals(ext) ? "jpg" : ext;
        return detected.equals(normalized);
    }

    private record Rule(List<String> extensions, long maxBytes) {
    }
}

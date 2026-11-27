package cn.yqcard.common;

import java.math.BigDecimal;
import java.security.SecureRandom;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 项目级小工具集合。全部是静态方法，无状态（OrderNos 除外）。
 *
 * <p>时间一律按 Asia/Shanghai 计算（文档 3.4：所有服务器与数据库时区统一）。
 */
public final class Yq {
    public static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");

    /** 有效期 365 个自然日、含起算当日，到期日 = 起算日 + 364 天（文档 1.4）。 */
    public static final int VALID_DAYS = 365;

    private Yq() {
    }

    /** 当天日期（Asia/Shanghai）。 */
    public static LocalDate today() {
        return LocalDate.now(ZONE);
    }

    /** 当前时间（Asia/Shanghai）。 */
    public static LocalDateTime now() {
        return LocalDateTime.now(ZONE);
    }

    /** 有效期到期日 = 起算日 + 364 天。 */
    public static LocalDate expireDateOf(LocalDate startDate) {
        return startDate.plusDays(VALID_DAYS - 1);
    }

    /** 金额按两位小数、千分位展示，负数用 −：¥1,760,000.00、−¥3,860.00。 */
    public static String money(BigDecimal amount) {
        if (amount == null) {
            return "¥0.00";
        }
        boolean negative = amount.signum() < 0;
        String s = new java.text.DecimalFormat("#,##0.00").format(amount.abs());
        return (negative ? "−¥" : "¥") + s;
    }

    /** 脱敏规则（文档 4.5.6）。 */
    public static final class Masks {
        private static final List<String> COMPOUND_SURNAMES = List.of(
                "欧阳", "司马", "上官", "诸葛", "东方", "皇甫", "尉迟", "公孙", "慕容", "长孙", "宇文", "司徒");

        private Masks() {
        }

        /** 姓名保留姓氏（复姓保留两字），其余以 * 代替：张 *、欧阳 *。 */
        public static String name(String realName) {
            if (realName == null || realName.isBlank()) {
                return "";
            }
            String n = realName.trim();
            for (String compound : COMPOUND_SURNAMES) {
                if (n.startsWith(compound) && n.length() > compound.length()) {
                    return compound + " *";
                }
            }
            return n.charAt(0) + " *";
        }

        /** 身份证：前 4 位 + 10 个 * + 后 4 位。 */
        public static String idCard(String idCard) {
            if (idCard == null || idCard.length() < 8) {
                return "****";
            }
            return idCard(idCard.substring(0, 4), idCard.substring(idCard.length() - 4));
        }

        public static String idCard(String head, String tail) {
            return head + " " + "*".repeat(10) + " " + tail;
        }

        /** 手机号：前 3 位 + **** + 后 4 位。 */
        public static String mobile(String mobile) {
            if (mobile == null || mobile.length() < 7) {
                return "****";
            }
            return mobile.substring(0, 3) + " **** " + mobile.substring(mobile.length() - 4);
        }

        public static String tail(String value, int n) {
            if (value == null) {
                return "";
            }
            return value.length() <= n ? value : value.substring(value.length() - n);
        }
    }

    /** 证件与手机号格式校验（文档 5.4.1、5.3.2）。 */
    public static final class IdCards {
        private static final int[] WEIGHTS = {7, 9, 10, 5, 8, 4, 2, 1, 6, 3, 7, 9, 10, 5, 8, 4, 2};
        private static final String CHECK_CODES = "10X98765432";

        private IdCards() {
        }

        /** 18 位身份证（末位可为 X），ISO 7064 MOD 11-2 校验位。 */
        public static boolean isValidIdCard(String idCard) {
            if (idCard == null || !idCard.matches("^\\d{17}[\\dXx]$")) {
                return false;
            }
            int sum = 0;
            for (int i = 0; i < 17; i++) {
                sum += (idCard.charAt(i) - '0') * WEIGHTS[i];
            }
            char expected = CHECK_CODES.charAt(sum % 11);
            return Character.toUpperCase(idCard.charAt(17)) == expected;
        }

        /** 姓名：2~20 个字符；允许汉字、字母、空格与「·」。 */
        public static boolean isValidName(String name) {
            return name != null && name.matches("^[一-龥A-Za-z·\\s]{2,20}$") && !name.isBlank();
        }

        public static boolean isValidMobile(String mobile) {
            return mobile != null && mobile.matches("^1\\d{10}$");
        }
    }

    /** 单号生成：前缀 + yyyyMMdd + 5 位序号（文档样例：DD2026112600031、GH20261126001）。 */
    public static final class OrderNos {
        private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("yyyyMMdd");
        private static final AtomicLong SEQ = new AtomicLong(new SecureRandom().nextInt(90000) + 1000);

        private OrderNos() {
        }

        /**
         * 生成单号。序号在进程内递增，重启或并发极低概率重复；调用方依赖 order_no 唯一索引，
         * 捕获 DuplicateKeyException 后重试一次即可。
         */
        public static String next(String prefix) {
            return prefix + today().format(DAY) + String.format("%05d", Math.floorMod(SEQ.incrementAndGet(), 100000));
        }
    }

    /** 当前 unix 秒（动态码时间片用）。 */
    public static long epochSecond() {
        return Instant.now().getEpochSecond();
    }
}

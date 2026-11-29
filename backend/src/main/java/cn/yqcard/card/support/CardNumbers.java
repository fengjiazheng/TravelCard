package cn.yqcard.card.support;

import cn.yqcard.common.Yq;

/**
 * 卡号生成（文档 5.1.2）：card_no = 'YQ' + 开卡年份后两位 + 8 位序列（卡表自增 id 左补零）。
 *
 * <p>写法：同一事务内先 INSERT（card_no 写临时值），取得 id 后 UPDATE 为正式卡号。
 */
public final class CardNumbers {
    /** INSERT 时的临时卡号前缀（≤20 字符、不与正式卡号混淆：正式卡号以 YQ 开头）。 */
    public static final String TEMP_PREFIX = "T";

    private CardNumbers() {
    }

    /** 临时卡号：'T' + 唯一串（总长 ≤ 20）。 */
    public static String temp() {
        String unique = java.util.UUID.randomUUID().toString().replace("-", "").substring(0, 19);
        return TEMP_PREFIX + unique;
    }

    /** 正式卡号：YQ + 年份后两位 + id 左补零到 8 位。 */
    public static String of(long cardId, int year) {
        return "YQ" + (year % 100) + String.format("%08d", cardId);
    }

    /** 当年开卡年份后两位。 */
    public static int yearNow() {
        return Yq.today().getYear();
    }
}

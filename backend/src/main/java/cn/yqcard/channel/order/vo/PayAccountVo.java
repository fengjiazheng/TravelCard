package cn.yqcard.channel.order.vo;

/** 对公收款账户（系统参数 pay.company_account，文档附录 C）。 */
public record PayAccountVo(String name, String bank, String account) {
}

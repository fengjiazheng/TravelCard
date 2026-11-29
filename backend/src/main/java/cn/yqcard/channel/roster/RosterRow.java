package cn.yqcard.channel.roster;

/**
 * 名单里的一行。
 *
 * @param rowNo  Excel 行号（从 2 起）
 * @param error  解析阶段就能确定的失败原因（如身份证填成了数值单元格），非空时该行直接计入失败
 */
public record RosterRow(int rowNo, String name, String mobile, String idCard, String error) {

    public RosterRow(int rowNo, String name, String mobile, String idCard) {
        this(rowNo, name, mobile, idCard, null);
    }
}

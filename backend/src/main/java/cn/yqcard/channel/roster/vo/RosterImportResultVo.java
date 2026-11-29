package cn.yqcard.channel.roster.vo;

import java.util.List;

/**
 * 名单导入结果（接口 #46 / #92）。
 *
 * @param total        有效数据行数
 * @param success      成功开卡数
 * @param failed       失败行数
 * @param existing     本单已有该证件的卡、跳过未重复开卡的行数
 * @param errors       失败明细，最多 100 条
 * @param errorFileUrl 错误文件（含失败原因列，职工修正后重传用），没有失败行时为空
 */
public record RosterImportResultVo(int total, int success, int failed, int existing, List<RosterErrorVo> errors,
                                   String errorFileUrl) {
}

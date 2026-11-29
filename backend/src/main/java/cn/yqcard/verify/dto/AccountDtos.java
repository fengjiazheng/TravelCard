package cn.yqcard.verify.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** 核销员账号相关入参（文档 7.2.2 #23 #24、7.2.4 #74 #75）。 */
public final class AccountDtos {
    private AccountDtos() {
    }

    /** #23 核销端登录。 */
    public record LoginDto(
            @NotBlank(message = "不能为空") String account,
            @NotBlank(message = "不能为空") String password) {
    }

    /** #24 修改密码：newPassword 必填；confirmPassword 非空时须一致。 */
    public record ChangePwdDto(
            @NotBlank(message = "不能为空") String newPassword,
            String confirmPassword) {
    }

    /** #74 新增核销员：account 4~20 位字母数字（唯一）；role 1 检票员 / 2 景区管理员。 */
    public record AccountCreateDto(
            @NotBlank(message = "不能为空") String account,
            @NotBlank(message = "不能为空") @Size(max = 32, message = "不能超过 32 字") String realName,
            @NotNull(message = "不能为空") Long merchantId,
            @NotNull(message = "不能为空") Integer role) {
    }

    /** #75 账号操作：reset_pwd / enable / disable。 */
    public record AccountActionDto(
            @NotBlank(message = "不能为空") String action) {
    }
}

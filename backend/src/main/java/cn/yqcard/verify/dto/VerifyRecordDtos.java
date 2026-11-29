package cn.yqcard.verify.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** 核销记录相关入参（文档 7.2.2 #28、7.2.4 #77）。 */
public final class VerifyRecordDtos {
    private VerifyRecordDtos() {
    }

    /** #28 撤销：reason 须为 误扫 / 未入园 / 设备故障；remark 选填（≤50）。 */
    public record CancelDto(
            @NotBlank(message = "不能为空") String reason,
            @Size(max = 50, message = "不能超过 50 字") String remark,
            @NotBlank(message = "不能为空") @Size(max = 64, message = "不能超过 64 字") String requestId) {
    }

    /** #77 逐笔复核：settleExclude 1 不计费（reason 必填）/ 0 恢复计费；statementId 可选（关联结算单）。 */
    public record ReviewDto(
            @NotNull(message = "不能为空") Integer settleExclude,
            @Size(max = 100, message = "不能超过 100 字") String reason,
            Long statementId,
            String requestId) {
    }
}

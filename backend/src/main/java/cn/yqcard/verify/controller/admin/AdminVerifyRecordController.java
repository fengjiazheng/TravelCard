package cn.yqcard.verify.controller.admin;

import cn.yqcard.common.ApiResponse;
import cn.yqcard.common.PageResult;
import cn.yqcard.framework.security.AuthContext;
import cn.yqcard.framework.security.RequireAdminRole;
import cn.yqcard.verify.dto.VerifyRecordDtos.ReviewDto;
import cn.yqcard.verify.service.VerifyRecordService;
import cn.yqcard.verify.service.VerifyRecordService.AdminRecordQuery;
import cn.yqcard.verify.vo.VerifyRecordVos.VerifyRecordAdminVo;
import jakarta.validation.Valid;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 后台 · 核销记录查询与逐笔复核（运营 / 财务 / 超管；文档 4.4 B8、7.2.4 #76 #77）。
 *
 * <ul>
 *   <li>#76 GET  /api/v1/admin/verify-records?merchantId&cardNoTail&verifyType&status&settleExclude&accountId&startTime&endTime&pageNo&pageSize</li>
 *   <li>#77 POST /api/v1/admin/verify-records/{id}/review { settleExclude, reason, statementId } → { ok: true }（仅运营 / 超管）</li>
 * </ul>
 */
@RestController
@RequestMapping("/api/v1/admin/verify-records")
@Validated
public class AdminVerifyRecordController {
    private final VerifyRecordService recordService;

    public AdminVerifyRecordController(VerifyRecordService recordService) {
        this.recordService = recordService;
    }

    /** #76 核销记录分页查询（财务也可查）。 */
    @GetMapping
    @RequireAdminRole({"OPERATOR", "FINANCE"})
    public ApiResponse<PageResult<VerifyRecordAdminVo>> page(
            @RequestParam(required = false) Long merchantId,
            @RequestParam(required = false) String cardNoTail,
            @RequestParam(required = false) Integer verifyType,
            @RequestParam(required = false) Integer status,
            @RequestParam(required = false) Integer settleExclude,
            @RequestParam(required = false) Long accountId,
            @RequestParam(required = false) String startTime,
            @RequestParam(required = false) String endTime,
            @RequestParam(required = false) Long pageNo,
            @RequestParam(required = false) Long pageSize) {
        return ApiResponse.ok(recordService.pageAdmin(new AdminRecordQuery(merchantId, cardNoTail, verifyType, status,
                settleExclude, accountId, startTime, endTime, pageNo, pageSize)));
    }

    /** #77 逐笔复核：标记不计费 / 恢复计费。 */
    @PostMapping("/{id}/review")
    @RequireAdminRole({"OPERATOR"})
    public ApiResponse<Map<String, Object>> review(@PathVariable long id, @RequestBody @Valid ReviewDto dto) {
        recordService.review(AuthContext.admin(), id, dto.settleExclude(), dto.reason(), dto.statementId(),
                dto.requestId());
        return ApiResponse.ok(Map.of("ok", true));
    }
}

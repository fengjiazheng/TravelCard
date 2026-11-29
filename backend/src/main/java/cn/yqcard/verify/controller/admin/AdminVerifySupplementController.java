package cn.yqcard.verify.controller.admin;

import cn.yqcard.common.ApiResponse;
import cn.yqcard.framework.security.RequireAdminRole;
import cn.yqcard.verify.dto.VerifyCoreDtos.SupplementDto;
import cn.yqcard.verify.service.VerifySupplementService;
import cn.yqcard.verify.service.VerifySupplementService.SupplementCommand;
import cn.yqcard.verify.service.VerifySupplementService.SupplementResult;
import jakarta.validation.Valid;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 后台 · 补录核销（接口 #78，POST /api/v1/admin/verify-records/supplement，运营 / 超管；文档 4.4 B8）。
 * 入参 cardNo、merchantId、verifyTime（不晚于昨天、不早于 verify.supplement_max_days 天前）、reason、requestId；
 * 出参 { recordId, settleMonth, crossMonth }；错误码同 #27；写审计。
 */
@RestController
@RequestMapping("/api/v1/admin/verify-records")
@Validated
public class AdminVerifySupplementController {
    private final VerifySupplementService supplementService;

    public AdminVerifySupplementController(VerifySupplementService supplementService) {
        this.supplementService = supplementService;
    }

    @PostMapping("/supplement")
    @RequireAdminRole({"OPERATOR"})
    public ApiResponse<SupplementResult> supplement(@RequestBody @Valid SupplementDto dto) {
        return ApiResponse.ok(supplementService.supplement(new SupplementCommand(
                dto.cardNo(), dto.merchantId(), dto.verifyTime(), dto.reason(), dto.requestId())));
    }
}

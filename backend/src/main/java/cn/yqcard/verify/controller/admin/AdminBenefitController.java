package cn.yqcard.verify.controller.admin;

import cn.yqcard.common.ApiResponse;
import cn.yqcard.framework.security.RequireAdminRole;
import cn.yqcard.verify.dto.MerchantDtos.BenefitDto;
import cn.yqcard.verify.service.MerchantService;
import cn.yqcard.verify.vo.MerchantVos.BenefitVo;
import jakarta.validation.Valid;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/**
 * 后台 · 权益配置（运营 / 超管；文档 4.4 B6、7.2.4 #71 #72）。
 *
 * <ul>
 *   <li>#71 GET  /api/v1/admin/benefits?merchantId&productId → 权益列表（不分页）</li>
 *   <li>#72 POST /api/v1/admin/benefits → { id }；id 有值为编辑，修改结算单价须带变更单号与生效日期</li>
 * </ul>
 */
@RestController
@RequestMapping("/api/v1/admin/benefits")
@Validated
@RequireAdminRole({"OPERATOR"})
public class AdminBenefitController {
    private final MerchantService merchantService;

    public AdminBenefitController(MerchantService merchantService) {
        this.merchantService = merchantService;
    }

    /** #71 权益列表。 */
    @GetMapping
    public ApiResponse<List<BenefitVo>> list(@RequestParam(required = false) Long merchantId,
                                             @RequestParam(required = false) Long productId) {
        return ApiResponse.ok(merchantService.listBenefits(merchantId, productId));
    }

    /** #72 新增 / 编辑权益。 */
    @PostMapping
    public ApiResponse<Map<String, Object>> save(@RequestBody @Valid BenefitDto dto) {
        long id = merchantService.saveBenefit(dto);
        return ApiResponse.ok(Map.of("id", id));
    }
}

package cn.yqcard.verify.controller.admin;

import cn.yqcard.common.ApiResponse;
import cn.yqcard.common.PageResult;
import cn.yqcard.framework.security.RequireAdminRole;
import cn.yqcard.verify.dto.MerchantDtos.MerchantDto;
import cn.yqcard.verify.service.MerchantService;
import cn.yqcard.verify.vo.MerchantVos.MerchantVo;
import jakarta.validation.Valid;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 后台 · 商户配置（运营 / 超管；文档 4.4 B6、7.2.4 #68~#70）。
 *
 * <ul>
 *   <li>#68 GET  /api/v1/admin/merchants?pageNo&pageSize&status → PageResult&lt;MerchantVo&gt;</li>
 *   <li>#69 POST /api/v1/admin/merchants → { id }</li>
 *   <li>#70 PUT  /api/v1/admin/merchants/{id} → { ok: true }</li>
 * </ul>
 */
@RestController
@RequestMapping("/api/v1/admin/merchants")
@Validated
@RequireAdminRole({"OPERATOR"})
public class AdminMerchantController {
    private final MerchantService merchantService;

    public AdminMerchantController(MerchantService merchantService) {
        this.merchantService = merchantService;
    }

    /** #68 商户分页列表。 */
    @GetMapping
    public ApiResponse<PageResult<MerchantVo>> page(@RequestParam(required = false) Long pageNo,
                                                    @RequestParam(required = false) Long pageSize,
                                                    @RequestParam(required = false) Integer status) {
        return ApiResponse.ok(merchantService.pageAdmin(pageNo, pageSize, status));
    }

    /** #69 新增商户。 */
    @PostMapping
    public ApiResponse<Map<String, Object>> create(@RequestBody @Valid MerchantDto dto) {
        long id = merchantService.create(dto);
        return ApiResponse.ok(Map.of("id", id));
    }

    /** #70 编辑商户。 */
    @PutMapping("/{id}")
    public ApiResponse<Map<String, Object>> update(@PathVariable long id, @RequestBody @Valid MerchantDto dto) {
        merchantService.update(id, dto);
        return ApiResponse.ok(Map.of("ok", true));
    }
}

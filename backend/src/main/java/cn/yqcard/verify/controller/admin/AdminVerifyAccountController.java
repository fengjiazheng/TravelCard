package cn.yqcard.verify.controller.admin;

import cn.yqcard.common.ApiResponse;
import cn.yqcard.common.PageResult;
import cn.yqcard.framework.security.AdminPrincipal;
import cn.yqcard.framework.security.AuthContext;
import cn.yqcard.framework.security.RequireAdminRole;
import cn.yqcard.verify.dto.AccountDtos.AccountActionDto;
import cn.yqcard.verify.dto.AccountDtos.AccountCreateDto;
import cn.yqcard.verify.service.AccountService;
import cn.yqcard.verify.vo.AccountVos.AccountVo;
import jakarta.validation.Valid;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 后台 · 核销员账号管理（运营 / 超管；文档 4.4 B7、7.2.4 #73~#75）。
 *
 * <ul>
 *   <li>#73 GET  /api/v1/admin/verify-accounts?merchantId&role&status&pageNo&pageSize → PageResult&lt;AccountVo&gt;</li>
 *   <li>#74 POST /api/v1/admin/verify-accounts → { id, initialPassword }（初始密码只此一次返回）</li>
 *   <li>#75 POST /api/v1/admin/verify-accounts/{id}/action { action } → { ok: true[, initialPassword] }</li>
 * </ul>
 */
@RestController
@RequestMapping("/api/v1/admin/verify-accounts")
@Validated
@RequireAdminRole({"OPERATOR"})
public class AdminVerifyAccountController {
    private final AccountService accountService;

    public AdminVerifyAccountController(AccountService accountService) {
        this.accountService = accountService;
    }

    /** #73 核销员列表。 */
    @GetMapping
    public ApiResponse<PageResult<AccountVo>> page(@RequestParam(required = false) Long merchantId,
                                                   @RequestParam(required = false) Integer role,
                                                   @RequestParam(required = false) Integer status,
                                                   @RequestParam(required = false) Long pageNo,
                                                   @RequestParam(required = false) Long pageSize) {
        return ApiResponse.ok(accountService.page(merchantId, role, status, pageNo, pageSize));
    }

    /** #74 新增核销员。 */
    @PostMapping
    public ApiResponse<Map<String, Object>> create(@RequestBody @Valid AccountCreateDto dto) {
        AdminPrincipal admin = AuthContext.admin();
        AccountService.CreatedAccount created = accountService.create(dto.account(), dto.realName(),
                dto.merchantId(), dto.role(), admin.adminId());
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("id", created.id());
        result.put("initialPassword", created.initialPassword());
        return ApiResponse.ok(result);
    }

    /** #75 重置密码 / 启用 / 停用。 */
    @PostMapping("/{id}/action")
    public ApiResponse<Map<String, Object>> action(@PathVariable long id, @RequestBody @Valid AccountActionDto dto) {
        AdminPrincipal admin = AuthContext.admin();
        String initialPassword = accountService.action(id, dto.action(), admin.adminId());
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("ok", true);
        if (initialPassword != null) {
            result.put("initialPassword", initialPassword);
        }
        return ApiResponse.ok(result);
    }
}

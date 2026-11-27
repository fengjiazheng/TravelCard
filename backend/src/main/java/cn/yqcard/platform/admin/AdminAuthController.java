package cn.yqcard.platform.admin;

import cn.yqcard.common.ApiResponse;
import cn.yqcard.common.BizException;
import cn.yqcard.framework.security.AdminPrincipal;
import cn.yqcard.framework.security.AuthContext;
import cn.yqcard.framework.security.RequireAdminRole;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.constraints.NotBlank;
import lombok.Data;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 后台登录（脚手架补充接口，文档假定复用现有后台框架）。
 *
 * <ul>
 *   <li>POST /api/v1/admin/auth/login  {account, password} → {token, expiresIn, adminId, name, account, roleCode}</li>
 *   <li>GET  /api/v1/admin/auth/me      → 当前账号</li>
 * </ul>
 * 默认账号：admin / ops01 / fin01，密码 yqcard123（见 yq.admin.bootstrap-password）。
 */
@RestController
@RequestMapping("/api/v1/admin/auth")
@Validated
public class AdminAuthController {
    private final AdminUserService adminUserService;

    public AdminAuthController(AdminUserService adminUserService) {
        this.adminUserService = adminUserService;
    }

    @PostMapping("/login")
    public ApiResponse<Map<String, Object>> login(@RequestBody @jakarta.validation.Valid LoginRequest req,
                                                 HttpServletRequest request) {
        if (req.getAccount() == null || req.getAccount().isBlank() || req.getPassword() == null) {
            throw BizException.param("账号与密码必填");
        }
        return ApiResponse.ok(adminUserService.login(req.getAccount().trim(), req.getPassword(), request.getRemoteAddr()));
    }

    @GetMapping("/me")
    @RequireAdminRole({AdminUserService.ROLE_OPERATOR})
    public ApiResponse<Map<String, Object>> me() {
        AdminPrincipal admin = AuthContext.admin();
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("adminId", admin.adminId());
        result.put("account", admin.account());
        result.put("name", admin.name());
        result.put("roleCode", admin.roleCode());
        return ApiResponse.ok(result);
    }

    @Data
    public static class LoginRequest {
        @NotBlank(message = "必填")
        private String account;
        @NotBlank(message = "必填")
        private String password;
    }
}

package cn.yqcard.platform.sysparam;

import cn.yqcard.common.ApiResponse;
import cn.yqcard.framework.security.AuthContext;
import cn.yqcard.framework.security.RequireAdminRole;
import cn.yqcard.platform.admin.AdminUserService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/**
 * 全局参数（文档 7.2.4 #93 / #94）：路径 /api/v1/admin/params。
 * #93 运营 / 财务 / 超管可读；#94 仅超管（角色注解拦截 + 超管密码二次确认）。
 */
@RestController
@RequestMapping("/api/v1/admin/params")
public class SysParamController {

    private final SysParamService sysParamService;

    public SysParamController(SysParamService sysParamService) {
        this.sysParamService = sysParamService;
    }

    /** #93 全局参数列表。 */
    @GetMapping
    @RequireAdminRole({AdminUserService.ROLE_OPERATOR, AdminUserService.ROLE_FINANCE})
    public ApiResponse<List<SysParamVo>> list() {
        return ApiResponse.ok(sysParamService.list());
    }

    /** #94 修改全局参数。 */
    @PostMapping("/{key}")
    @RequireAdminRole({AdminUserService.ROLE_SUPER_ADMIN})
    public ApiResponse<Map<String, Object>> update(@PathVariable String key, @RequestBody SysParamUpdateRequest req) {
        return ApiResponse.ok(sysParamService.update(key, req, AuthContext.admin()));
    }
}

package cn.yqcard.platform.adminuser;

import cn.yqcard.common.ApiResponse;
import cn.yqcard.common.PageResult;
import cn.yqcard.framework.security.RequireAdminRole;
import cn.yqcard.platform.admin.AdminUserService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/** 后台账号（文档 7.2.4 #96 / #97）：路径 /api/v1/admin/users，仅超管。 */
@RestController
@RequestMapping("/api/v1/admin/users")
@RequireAdminRole({AdminUserService.ROLE_SUPER_ADMIN})
public class AdminUserController {

    private final AdminUserManageService adminUsers;

    public AdminUserController(AdminUserManageService adminUsers) {
        this.adminUsers = adminUsers;
    }

    /** #96 账号列表。 */
    @GetMapping
    public ApiResponse<PageResult<AdminUserVo>> page(@RequestParam(required = false) Long pageNo,
                                                     @RequestParam(required = false) Long pageSize) {
        return ApiResponse.ok(adminUsers.page(pageNo, pageSize));
    }

    /** #97 新增 / 编辑后台账号。 */
    @PostMapping
    public ApiResponse<Map<String, Object>> save(@RequestBody AdminUserSaveRequest req) {
        return ApiResponse.ok(adminUsers.save(req));
    }

    /** 重置密码（第五轮契约 B）：初始密码仅此一次返回；旧 token 立即失效。 */
    @PostMapping("/{id}/reset-password")
    public ApiResponse<AdminUserManageService.ResetPasswordVo> resetPassword(@PathVariable("id") long id) {
        return ApiResponse.ok(adminUsers.resetPassword(id));
    }
}

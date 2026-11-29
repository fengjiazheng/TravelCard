package cn.yqcard.platform.dashboard;

import cn.yqcard.common.ApiResponse;
import cn.yqcard.framework.security.RequireAdminRole;
import cn.yqcard.platform.admin.AdminUserService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** 工作台（文档 7.2.4 #50）：GET /api/v1/admin/dashboard?month=yyyy-MM，运营 / 财务 / 超管可见。 */
@RestController
@RequestMapping("/api/v1/admin/dashboard")
public class DashboardController {

    private final DashboardService dashboardService;

    public DashboardController(DashboardService dashboardService) {
        this.dashboardService = dashboardService;
    }

    @GetMapping
    @RequireAdminRole({AdminUserService.ROLE_OPERATOR, AdminUserService.ROLE_FINANCE})
    public ApiResponse<DashboardVo> dashboard(@RequestParam(required = false) String month) {
        return ApiResponse.ok(dashboardService.dashboard(month));
    }
}

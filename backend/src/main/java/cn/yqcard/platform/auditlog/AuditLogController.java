package cn.yqcard.platform.auditlog;

import cn.yqcard.common.ApiResponse;
import cn.yqcard.common.PageResult;
import cn.yqcard.framework.security.RequireAdminRole;
import cn.yqcard.platform.admin.AdminUserService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** 审计日志查询（文档 7.2.4 #95）：路径 /api/v1/admin/audit-logs，运营 / 财务 / 超管可查。 */
@RestController
@RequestMapping("/api/v1/admin/audit-logs")
public class AuditLogController {

    private final AuditLogQueryService auditLogQueryService;

    public AuditLogController(AuditLogQueryService auditLogQueryService) {
        this.auditLogQueryService = auditLogQueryService;
    }

    @GetMapping
    @RequireAdminRole({AdminUserService.ROLE_OPERATOR, AdminUserService.ROLE_FINANCE})
    public ApiResponse<PageResult<AuditLogVo>> page(@RequestParam(required = false) String startTime,
                                                    @RequestParam(required = false) String endTime,
                                                    @RequestParam(required = false) Long operatorId,
                                                    @RequestParam(required = false) String action,
                                                    @RequestParam(required = false) String targetType,
                                                    @RequestParam(required = false) String targetId,
                                                    @RequestParam(required = false) Long pageNo,
                                                    @RequestParam(required = false) Long pageSize) {
        return ApiResponse.ok(auditLogQueryService.page(startTime, endTime, operatorId, action, targetType, targetId,
                pageNo, pageSize));
    }
}

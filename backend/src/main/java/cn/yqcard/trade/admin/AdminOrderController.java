package cn.yqcard.trade.admin;

import cn.yqcard.common.ApiResponse;
import cn.yqcard.common.BizException;
import cn.yqcard.common.PageResult;
import cn.yqcard.framework.security.RequireAdminRole;
import cn.yqcard.platform.admin.AdminUserService;
import cn.yqcard.trade.admin.dto.AdminOrderDtos.OfflinePayReq;
import cn.yqcard.trade.admin.vo.AdminOrderVos.AdminOrderDetailVo;
import cn.yqcard.trade.admin.vo.AdminOrderVos.AdminOrderVo;
import cn.yqcard.trade.admin.vo.AdminOrderVos.ManualOpenVo;
import cn.yqcard.trade.admin.vo.AdminOrderVos.OfflinePayVo;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDateTime;

/** 后台订单（B3）：#56 列表（O/F/S）、#57 详情（O/F/S）、#58 线下收款登记（O/S）、#59 手工开卡（O/S）。 */
@RestController
@RequestMapping("/api/v1/admin/orders")
public class AdminOrderController {
    private final AdminOrderService service;

    public AdminOrderController(AdminOrderService service) {
        this.service = service;
    }

    /**
     * #56 订单列表：orderNo 模糊、mobileTail、channelType、cardStatus、payType、时间范围（create_time）；
     * unopened=true 只看已支付未开卡的购卡订单（工作台待办跳转用）。
     */
    @GetMapping
    @RequireAdminRole({AdminUserService.ROLE_OPERATOR, AdminUserService.ROLE_FINANCE})
    public ApiResponse<PageResult<AdminOrderVo>> list(
            @RequestParam(required = false) String orderNo,
            @RequestParam(required = false) String mobileTail,
            @RequestParam(required = false) Integer channelType,
            @RequestParam(required = false) Integer cardStatus,
            @RequestParam(required = false) String payType,
            @RequestParam(required = false) @DateTimeFormat(pattern = "yyyy-MM-dd HH:mm:ss") LocalDateTime startTime,
            @RequestParam(required = false) @DateTimeFormat(pattern = "yyyy-MM-dd HH:mm:ss") LocalDateTime endTime,
            @RequestParam(required = false) Boolean unopened,
            @RequestParam(required = false) Long pageNo,
            @RequestParam(required = false) Long pageSize) {
        return ApiResponse.ok(service.page(orderNo, mobileTail, channelType, cardStatus, payType, startTime, endTime,
                unopened, pageNo, pageSize));
    }

    /** #57 订单详情：订单 + 扩展 + 卡（卡号掩码）+ 退款 + 发票 + 操作日志。 */
    @GetMapping("/{no}")
    @RequireAdminRole({AdminUserService.ROLE_OPERATOR, AdminUserService.ROLE_FINANCE})
    public ApiResponse<AdminOrderDetailVo> detail(@PathVariable("no") String orderNo) {
        return ApiResponse.ok(service.detail(orderNo));
    }

    /** #58 线下收款登记（工会对公订单等）：登记后走支付成功事件开卡。 */
    @PostMapping("/{no}/offline-pay")
    @RequireAdminRole({AdminUserService.ROLE_OPERATOR})
    public ApiResponse<OfflinePayVo> offlinePay(@PathVariable("no") String orderNo, @RequestBody OfflinePayReq req) {
        return ApiResponse.ok(service.offlinePay(orderNo, req));
    }

    /** #59 手工开卡：已支付未开卡的购卡订单，调用同一开卡服务（幂等）。 */
    @PostMapping("/{no}/manual-open")
    @RequireAdminRole({AdminUserService.ROLE_OPERATOR})
    public ApiResponse<ManualOpenVo> manualOpen(@PathVariable("no") String orderNo) {
        if (orderNo == null || orderNo.isBlank()) {
            throw BizException.param("订单号必填");
        }
        return ApiResponse.ok(service.manualOpen(orderNo));
    }
}

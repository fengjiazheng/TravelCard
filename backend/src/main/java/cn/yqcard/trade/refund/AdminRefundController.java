package cn.yqcard.trade.refund;

import cn.yqcard.common.ApiResponse;
import cn.yqcard.common.BizException;
import cn.yqcard.common.PageResult;
import cn.yqcard.framework.security.RequireAdminRole;
import cn.yqcard.platform.admin.AdminUserService;
import cn.yqcard.trade.refund.dto.TradeRefundDtos.AcceptRefundReq;
import cn.yqcard.trade.refund.dto.TradeRefundDtos.RejectRefundReq;
import cn.yqcard.trade.refund.vo.TradeRefundVos.AdminRefundVo;
import cn.yqcard.trade.refund.vo.TradeRefundVos.RefundStatusVo;
import cn.yqcard.trade.TradeTypes;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** 后台退款（B3 退款审核）：#60 列表、#61 受理、#62 财务审核（发起退款）、#63 驳回。 */
@RestController
@RequestMapping("/api/v1/admin/refunds")
public class AdminRefundController {
    private final TradeRefundService service;

    public AdminRefundController(TradeRefundService service) {
        this.service = service;
    }

    /** #60 退款列表：客服受理（运营）与财务审核都要看。 */
    @GetMapping
    @RequireAdminRole({AdminUserService.ROLE_OPERATOR, AdminUserService.ROLE_FINANCE})
    public ApiResponse<PageResult<AdminRefundVo>> list(@RequestParam(required = false) Integer refundStatus,
                                                       @RequestParam(required = false) Long pageNo,
                                                       @RequestParam(required = false) Long pageSize) {
        return ApiResponse.ok(service.page(refundStatus, pageNo, pageSize));
    }

    /** #61 客服受理通过 → 2 待财务审核（运营）。 */
    @PostMapping("/{id}/accept")
    @RequireAdminRole({AdminUserService.ROLE_OPERATOR})
    public ApiResponse<RefundStatusVo> accept(@PathVariable("id") long id, @RequestBody AcceptRefundReq req) {
        int status = service.accept(id, req.remark(), req.refundAmount());
        return ApiResponse.ok(new RefundStatusVo(status, TradeTypes.refundStatusName(status)));
    }

    /** #62 财务审核并发起退款 → 4 已退款（财务）；失败保持 3 并告警，返回 5003。 */
    @PostMapping("/{id}/approve")
    @RequireAdminRole({AdminUserService.ROLE_FINANCE})
    public ApiResponse<RefundStatusVo> approve(@PathVariable("id") long id) {
        int status = service.approve(id);
        return ApiResponse.ok(new RefundStatusVo(status, TradeTypes.refundStatusName(status)));
    }

    /** #63 驳回 → 5（运营或财务）。 */
    @PostMapping("/{id}/reject")
    @RequireAdminRole({AdminUserService.ROLE_OPERATOR, AdminUserService.ROLE_FINANCE})
    public ApiResponse<RefundStatusVo> reject(@PathVariable("id") long id, @RequestBody RejectRefundReq req) {
        if (req.reason() == null || req.reason().isBlank()) {
            throw BizException.param("驳回原因必填");
        }
        int status = service.reject(id, req.reason());
        return ApiResponse.ok(new RefundStatusVo(status, TradeTypes.refundStatusName(status)));
    }
}

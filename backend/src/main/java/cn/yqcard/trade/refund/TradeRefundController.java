package cn.yqcard.trade.refund;

import cn.yqcard.common.ApiResponse;
import cn.yqcard.common.BizException;
import cn.yqcard.framework.security.AuthContext;
import cn.yqcard.trade.refund.dto.TradeRefundDtos.ApplyRefundReq;
import cn.yqcard.trade.refund.vo.TradeRefundVos.ApplyRefundVo;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 用户端 #8 申请退款（持卡人 token）：进入客服受理队列，不直接退款。路径与 TradeOrderController 同在 /api/v1/orders 下。 */
@RestController
@RequestMapping("/api/v1/orders")
public class TradeRefundController {
    private final TradeRefundService service;

    public TradeRefundController(TradeRefundService service) {
        this.service = service;
    }

    /** #8 申请退款：reason 5~200 字、requestId 必填。 */
    @PostMapping("/{no}/refund-apply")
    public ApiResponse<ApplyRefundVo> apply(@PathVariable("no") String orderNo, @RequestBody ApplyRefundReq req) {
        if (req.requestId() == null || req.requestId().isBlank()) {
            throw BizException.param("requestId 必填");
        }
        var user = AuthContext.user();
        return ApiResponse.ok(service.apply(user.userId(), orderNo, req.reason()));
    }
}

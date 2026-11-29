package cn.yqcard.trade.order;

import cn.yqcard.common.ApiResponse;
import cn.yqcard.common.PageResult;
import cn.yqcard.framework.security.AuthContext;
import cn.yqcard.trade.order.dto.TradeOrderDtos.CreateOrderReq;
import cn.yqcard.trade.order.dto.TradeOrderDtos.RequestIdReq;
import cn.yqcard.trade.order.vo.TradeOrderVos.CreatedOrderVo;
import cn.yqcard.trade.order.vo.TradeOrderVos.OrderDetailVo;
import cn.yqcard.trade.order.vo.TradeOrderVos.OrderListVo;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** 用户端订单：#4 下单、#6 我的订单、#7 订单详情、#9 补差价下单、#16 续费下单（持卡人 token）。 */
@RestController
@RequestMapping("/api/v1")
public class TradeOrderController {
    private final TradeOrderService service;

    public TradeOrderController(TradeOrderService service) {
        this.service = service;
    }

    /** #4 下单。 */
    @PostMapping("/orders")
    public ApiResponse<CreatedOrderVo> create(@RequestBody CreateOrderReq req) {
        var user = AuthContext.user();
        return ApiResponse.ok(service.create(user.userId(), user.openid(), req));
    }

    /** #6 我的订单：status = all / pending_realname / pending / refunded。 */
    @GetMapping("/orders")
    public ApiResponse<PageResult<OrderListVo>> list(@RequestParam(required = false) String status,
                                                     @RequestParam(required = false) Long pageNo,
                                                     @RequestParam(required = false) Long pageSize) {
        var user = AuthContext.user();
        return ApiResponse.ok(service.list(user.userId(), status, pageNo, pageSize));
    }

    /** #7 订单详情（非本人 2002）。 */
    @GetMapping("/orders/{no}")
    public ApiResponse<OrderDetailVo> detail(@PathVariable("no") String orderNo) {
        var user = AuthContext.user();
        return ApiResponse.ok(service.detail(user.userId(), orderNo));
    }

    /** #9 学生证驳回后补差价下单。 */
    @PostMapping("/orders/{no}/diff-pay")
    public ApiResponse<CreatedOrderVo> diffPay(@PathVariable("no") String orderNo, @RequestBody RequestIdReq req) {
        var user = AuthContext.user();
        return ApiResponse.ok(service.diffPay(user.userId(), orderNo, req.requestId()));
    }

    /** #16 续费下单。 */
    @PostMapping("/cards/{id}/renew")
    public ApiResponse<CreatedOrderVo> renew(@PathVariable("id") long cardId, @RequestBody RequestIdReq req) {
        var user = AuthContext.user();
        return ApiResponse.ok(service.renew(user.userId(), user.openid(), cardId, req.requestId()));
    }
}

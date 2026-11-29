package cn.yqcard.channel.order;

import cn.yqcard.channel.order.dto.AdminCreateChannelOrderCmd;
import cn.yqcard.channel.order.dto.PayConfirmCmd;
import cn.yqcard.channel.order.vo.ChannelOrderCreatedVo;
import cn.yqcard.framework.security.AuthContext;
import cn.yqcard.platform.admin.AdminUserService;
import cn.yqcard.framework.security.RequireAdminRole;
import cn.yqcard.common.ApiResponse;
import jakarta.validation.Valid;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 后台 · 团购单代下单与收款确认（文档 7.2.4 #88、#89，权限 O/S）。
 * 同一路径前缀下的生成兑换码（#90、#91）与名单导入（#92）分别在 redeem / roster 子包的控制器里。
 */
@RestController
@RequestMapping("/api/v1/admin/channel-orders")
@Validated
@RequireAdminRole({AdminUserService.ROLE_OPERATOR})
public class ChannelOrderAdminController {
    private final ChannelOrderService orderService;

    public ChannelOrderAdminController(ChannelOrderService orderService) {
        this.orderService = orderService;
    }

    /** #88 代下单（首批线下签约订单补录），待付款。 */
    @PostMapping
    public ApiResponse<ChannelOrderCreatedVo> create(@RequestBody @Valid AdminCreateChannelOrderCmd cmd) {
        var order = orderService.createByAdmin(cmd, AuthContext.admin());
        return ApiResponse.ok(new ChannelOrderCreatedVo(order.getId(), order.getOrderNo(), order.getUnitPrice(),
                order.getTotalAmount(), order.getStatus()));
    }

    /** #89 收款确认 → 执行中；写审计。 */
    @PostMapping("/{id}/pay-confirm")
    public ApiResponse<Map<String, Object>> payConfirm(@PathVariable long id, @RequestBody @Valid PayConfirmCmd cmd) {
        var order = orderService.payConfirm(id, cmd);
        return ApiResponse.ok(Map.of("ok", true, "status", order.getStatus()));
    }
}

package cn.yqcard.channel.order;

import cn.yqcard.channel.order.dto.ChannelContractCmd;
import cn.yqcard.channel.order.dto.ChannelInvoiceCmd;
import cn.yqcard.channel.order.dto.CreateChannelOrderCmd;
import cn.yqcard.channel.order.dto.SubmitChannelOrderCmd;
import cn.yqcard.channel.order.vo.ChannelContractVo;
import cn.yqcard.channel.order.vo.ChannelOrderCreatedVo;
import cn.yqcard.channel.order.vo.ChannelOrderDetailVo;
import cn.yqcard.channel.order.vo.ChannelOrderPageVo;
import cn.yqcard.channel.order.vo.ChannelOrderProgressVo;
import cn.yqcard.channel.vo.ChannelAckVo;
import cn.yqcard.common.ApiResponse;
import cn.yqcard.framework.security.AuthContext;
import jakarta.validation.Valid;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 工会 H5 · 团购单（文档 7.2.3 #39~#45）。登录态：工会经办人 token，只能看本单位。
 */
@RestController
@RequestMapping("/api/v1/channel/orders")
@Validated
public class ChannelOrderController {
    private final ChannelOrderService orderService;

    public ChannelOrderController(ChannelOrderService orderService) {
        this.orderService = orderService;
    }

    /** #39 团购单列表（含单位卡片与可用操作）。 */
    @GetMapping
    public ApiResponse<ChannelOrderPageVo> list(@RequestParam(required = false) Long pageNo,
                                                 @RequestParam(required = false) Long pageSize) {
        return ApiResponse.ok(orderService.pageOwn(AuthContext.channel().channelId(), pageNo, pageSize));
    }

    /** #40 团购单详情。 */
    @GetMapping("/{id}")
    public ApiResponse<ChannelOrderDetailVo> detail(@PathVariable long id) {
        return ApiResponse.ok(orderService.detail(AuthContext.channel().channelId(), id));
    }

    /** #41 下单（保存草稿）。 */
    @PostMapping
    public ApiResponse<ChannelOrderCreatedVo> create(@RequestBody @Valid CreateChannelOrderCmd cmd) {
        var order = orderService.createDraft(AuthContext.channel().channelId(), cmd);
        return ApiResponse.ok(new ChannelOrderCreatedVo(order.getId(), order.getOrderNo(), order.getUnitPrice(),
                order.getTotalAmount(), order.getStatus()));
    }

    /** #42 提交（待付款）。 */
    @PostMapping("/{id}/submit")
    public ApiResponse<ChannelOrderCreatedVo> submit(@PathVariable long id,
                                                     @RequestBody @Valid SubmitChannelOrderCmd cmd) {
        var order = orderService.submit(AuthContext.channel().channelId(), id, cmd.requestId());
        return ApiResponse.ok(new ChannelOrderCreatedVo(order.getId(), order.getOrderNo(), order.getUnitPrice(),
                order.getTotalAmount(), order.getStatus()));
    }

    /** #43 上传 / 替换盖章合同。 */
    @PostMapping("/{id}/contract")
    public ApiResponse<ChannelContractVo> contract(@PathVariable long id,
                                                   @RequestBody @Valid ChannelContractCmd cmd) {
        var order = orderService.uploadContract(AuthContext.channel().channelId(), id, cmd.fileUrl());
        return ApiResponse.ok(new ChannelContractVo(order.getContractFileUrl()));
    }

    /** #44 开票信息。 */
    @PostMapping("/{id}/invoice")
    public ApiResponse<ChannelAckVo> invoice(@PathVariable long id, @RequestBody @Valid ChannelInvoiceCmd cmd) {
        orderService.saveInvoice(AuthContext.channel().channelId(), id, cmd);
        return ApiResponse.ok(ChannelAckVo.accepted());
    }

    /** #45 进度与对账指标。 */
    @GetMapping("/{id}/progress")
    public ApiResponse<ChannelOrderProgressVo> progress(@PathVariable long id) {
        return ApiResponse.ok(orderService.progress(AuthContext.channel().channelId(), id));
    }
}

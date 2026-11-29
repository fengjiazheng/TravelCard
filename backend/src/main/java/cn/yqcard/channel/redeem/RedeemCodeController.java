package cn.yqcard.channel.redeem;

import cn.yqcard.channel.excel.ExcelSupport;
import cn.yqcard.channel.redeem.vo.ChannelRedeemCodeVo;
import cn.yqcard.common.ApiResponse;
import cn.yqcard.common.PageResult;
import cn.yqcard.framework.security.AuthContext;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** 工会 H5 · 兑换码（文档 7.2.3 #47 列表、#48 导出）。 */
@RestController
@RequestMapping("/api/v1/channel/orders")
@Validated
public class RedeemCodeController {
    private final RedeemCodeService redeemCodeService;

    public RedeemCodeController(RedeemCodeService redeemCodeService) {
        this.redeemCodeService = redeemCodeService;
    }

    /** #47 兑换码列表（掩码）。 */
    @GetMapping("/{id}/codes")
    public ApiResponse<PageResult<ChannelRedeemCodeVo>> list(@PathVariable long id,
                                                             @RequestParam(required = false) Integer status,
                                                             @RequestParam(required = false) String keyword,
                                                             @RequestParam(required = false) Long pageNo,
                                                             @RequestParam(required = false) Long pageSize) {
        return ApiResponse.ok(redeemCodeService.pageChannel(AuthContext.channel().channelId(), id, status, keyword,
                pageNo, pageSize));
    }

    /** #48 导出完整兑换码 xlsx（文件流）；记导出日志并短信通知经办人。 */
    @GetMapping("/{id}/codes/export")
    public void export(@PathVariable long id, HttpServletResponse response) {
        RedeemCodeService.ExportFile file = redeemCodeService.exportChannel(AuthContext.channel().channelId(), id);
        ExcelSupport.download(response, file.filename(), file.content());
    }
}

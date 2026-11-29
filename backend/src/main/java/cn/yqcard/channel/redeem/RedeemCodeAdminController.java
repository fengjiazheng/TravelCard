package cn.yqcard.channel.redeem;

import cn.yqcard.channel.redeem.dto.GenerateCodesCmd;
import cn.yqcard.channel.redeem.vo.AdminRedeemCodeVo;
import cn.yqcard.channel.redeem.vo.GenerateCodesResultVo;
import cn.yqcard.common.ApiResponse;
import cn.yqcard.common.PageResult;
import cn.yqcard.framework.security.RequireAdminRole;
import cn.yqcard.platform.admin.AdminUserService;
import jakarta.validation.Valid;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** 后台 · 兑换码生成与查看（文档 7.2.4 #90、#91，权限 O/S）。 */
@RestController
@RequestMapping("/api/v1/admin/channel-orders")
@Validated
@RequireAdminRole({AdminUserService.ROLE_OPERATOR})
public class RedeemCodeAdminController {
    private final RedeemCodeService redeemCodeService;

    public RedeemCodeAdminController(RedeemCodeService redeemCodeService) {
        this.redeemCodeService = redeemCodeService;
    }

    /** #90 为已付款的团购单生成兑换码。 */
    @PostMapping("/{id}/codes")
    public ApiResponse<GenerateCodesResultVo> generate(@PathVariable long id, @RequestBody @Valid GenerateCodesCmd cmd) {
        return ApiResponse.ok(redeemCodeService.generate(id, cmd));
    }

    /** #91 兑换码列表（掩码）。 */
    @GetMapping("/{id}/codes")
    public ApiResponse<PageResult<AdminRedeemCodeVo>> list(@PathVariable long id,
                                                            @RequestParam(required = false) Integer status,
                                                            @RequestParam(required = false) String keyword,
                                                            @RequestParam(required = false) Long pageNo,
                                                            @RequestParam(required = false) Long pageSize) {
        return ApiResponse.ok(redeemCodeService.pageAdmin(id, status, keyword, pageNo, pageSize));
    }
}

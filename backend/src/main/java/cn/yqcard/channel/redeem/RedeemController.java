package cn.yqcard.channel.redeem;

import cn.yqcard.channel.redeem.dto.RedeemCmd;
import cn.yqcard.channel.redeem.vo.RedeemCardVo;
import cn.yqcard.channel.redeem.vo.RedeemOutcome;
import cn.yqcard.common.ApiResponse;
import cn.yqcard.common.BizException;
import cn.yqcard.framework.security.AuthContext;
import jakarta.validation.Valid;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/** 用户端小程序 · 兑换码激活（文档 7.2.1 #19）：持卡人 token，错误码 6001 / 6002 / 6003 / 6004。 */
@RestController
@RequestMapping("/api/v1")
@Validated
public class RedeemController {
    private final RedeemCodeService redeemCodeService;

    public RedeemController(RedeemCodeService redeemCodeService) {
        this.redeemCodeService = redeemCodeService;
    }

    @PostMapping("/redeem")
    public ApiResponse<Map<String, RedeemCardVo>> redeem(@RequestBody @Valid RedeemCmd cmd) {
        // 登录态由 AuthFilter 保证；这里只做一次显式校验，不信任前端传参
        AuthContext.user();
        RedeemOutcome outcome = redeemCodeService.redeem(cmd.code(), cmd.requestId());
        if (!outcome.ok()) {
            throw new BizException(outcome.error());
        }
        return ApiResponse.ok(Map.of("card", outcome.card()));
    }
}

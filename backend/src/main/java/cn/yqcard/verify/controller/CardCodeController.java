package cn.yqcard.verify.controller;

import cn.yqcard.common.ApiResponse;
import cn.yqcard.common.Yq;
import cn.yqcard.framework.security.AuthContext;
import cn.yqcard.framework.security.UserPrincipal;
import cn.yqcard.framework.spi.SpiModels.CardBrief;
import cn.yqcard.verify.service.DynamicCodeService;
import cn.yqcard.verify.service.VerifyEligibilityChecker;
import cn.yqcard.verify.service.VerifyLookupService;
import cn.yqcard.verify.support.CardAccess;
import cn.yqcard.verify.vo.VerifyCoreVos.DynamicCodeVo;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

/**
 * 持卡人端 · 获取动态码（接口 #14，GET /api/v1/cards/{id}/code，持卡人 token）。
 *
 * <p>卡非有效（未实名、审核中、过期、冻结、作废、退款、授权撤回）时返回对应错误码，不出示码。
 * 限流（文档 7.1：60 次 / 分钟 / 用户）本期不做，属网关职责。
 */
@RestController
public class CardCodeController {
    private final CardAccess cardAccess;
    private final VerifyEligibilityChecker eligibility;
    private final DynamicCodeService dynamicCodeService;

    public CardCodeController(CardAccess cardAccess, VerifyEligibilityChecker eligibility,
                              DynamicCodeService dynamicCodeService) {
        this.cardAccess = cardAccess;
        this.eligibility = eligibility;
        this.dynamicCodeService = dynamicCodeService;
    }

    @GetMapping("/api/v1/cards/{id}/code")
    public ApiResponse<DynamicCodeVo> code(@PathVariable long id) {
        UserPrincipal user = AuthContext.user();
        CardBrief card = cardAccess.requireOwnedCard(id, user);
        eligibility.checkCardUsable(card, Yq.today());
        DynamicCodeService.Issued issued = dynamicCodeService.issue(card.cardNo());
        String mask = card.holderMask() == null ? "" : card.holderMask();
        return ApiResponse.ok(new DynamicCodeVo(
                issued.cardNo(),
                issued.code(),
                issued.expireAt(),
                mask,
                mask,
                Yq.Masks.tail(issued.cardNo(), 4),
                card.expireDate(),
                card.status(),
                VerifyLookupService.cardStatusName(card.status())));
    }
}

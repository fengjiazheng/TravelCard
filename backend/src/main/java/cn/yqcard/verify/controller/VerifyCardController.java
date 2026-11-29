package cn.yqcard.verify.controller;

import cn.yqcard.common.ApiResponse;
import cn.yqcard.common.BizException;
import cn.yqcard.common.ErrorCode;
import cn.yqcard.framework.security.AuthContext;
import cn.yqcard.framework.security.VerifyPrincipal;
import cn.yqcard.verify.service.VerifyLookupService;
import cn.yqcard.verify.vo.VerifyCoreVos.VerifyCardLookupVo;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.regex.Pattern;

/**
 * 核销端 · 查卡（检票员 / 景区管理员；文档 4.2 V2 / V2a / V3、7.2.2 #25 #26）。
 *
 * <ul>
 *   <li>#25 GET /api/v1/verify/card?cardNo=&dynamicCode= → 扫码查卡（校验动态码）</li>
 *   <li>#26 GET /api/v1/verify/card/by-no?cardNo= → 手输查卡（不校验动态码；卡号须为 12 位 YQ + 10 位数字）</li>
 * </ul>
 * merchantId 一律取 JWT，不信任前端传参。
 */
@RestController
@RequestMapping("/api/v1/verify")
public class VerifyCardController {
    /** 卡号规则：YQ + 开卡年份后两位 + 8 位序列（文档 5.1.2）。 */
    private static final Pattern CARD_NO = Pattern.compile("^YQ\\d{10}$");

    private final VerifyLookupService lookupService;

    public VerifyCardController(VerifyLookupService lookupService) {
        this.lookupService = lookupService;
    }

    /** #25 扫码查卡。 */
    @GetMapping("/card")
    public ApiResponse<VerifyCardLookupVo> byCode(@RequestParam String cardNo,
                                                  @RequestParam String dynamicCode) {
        VerifyPrincipal principal = AuthContext.verify();
        if (dynamicCode == null || dynamicCode.isBlank()) {
            throw BizException.param("dynamicCode 必填");
        }
        return ApiResponse.ok(lookupService.lookup(principal.merchantId(), cardNo, dynamicCode,
                VerifyLookupService.CHECK_SCAN));
    }

    /** #26 手输查卡。 */
    @GetMapping("/card/by-no")
    public ApiResponse<VerifyCardLookupVo> byNo(@RequestParam(required = false) String cardNo) {
        VerifyPrincipal principal = AuthContext.verify();
        if (cardNo == null || cardNo.isBlank()) {
            throw BizException.param("cardNo 必填");
        }
        String no = cardNo.trim().toUpperCase();
        if (!CARD_NO.matcher(no).matches()) {
            throw new BizException(ErrorCode.CARD_NOT_FOUND);
        }
        return ApiResponse.ok(lookupService.lookup(principal.merchantId(), no, null,
                VerifyLookupService.CHECK_MANUAL));
    }
}

package cn.yqcard.verify.controller;

import cn.yqcard.common.ApiResponse;
import cn.yqcard.common.BizException;
import cn.yqcard.common.Yq;
import cn.yqcard.framework.security.AuthContext;
import cn.yqcard.framework.security.VerifyPrincipal;
import cn.yqcard.verify.VerifyTypes;
import cn.yqcard.verify.dto.VerifyCoreDtos.VerifySubmitDto;
import cn.yqcard.verify.service.VerifyService;
import cn.yqcard.verify.service.VerifyService.VerifyCommand;
import cn.yqcard.verify.support.Ips;
import cn.yqcard.verify.vo.VerifyCoreVos.VerifyResult;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * 核销端 · 提交核销（接口 #27，POST /api/v1/verify，检票员 / 景区管理员；文档 5.5、7.3.1）。
 *
 * <p>merchantId / accountId 一律取 JWT；响应不含任何金额。错误码：3001、3003~3010、4003；
 * 2002 / 2004（停用 / 未改初始密码）由账号守卫拦截器处理。
 */
@RestController
public class VerifyController {
    private final VerifyService verifyService;

    public VerifyController(VerifyService verifyService) {
        this.verifyService = verifyService;
    }

    /** 提交核销（检票员 / 景区管理员）。 */
    @PostMapping("/api/v1/verify")
    public ApiResponse<VerifyResult> verify(@RequestBody @Valid VerifySubmitDto dto) {
        int type = dto.verifyType();
        if (type == VerifyTypes.TYPE_SUPPLEMENT) {
            throw BizException.param("后台补录请走补录接口");
        }
        if (type != VerifyTypes.TYPE_SCAN && type != VerifyTypes.TYPE_MANUAL) {
            throw BizException.param("verifyType 只能是 1（扫码）或 2（手输）");
        }
        if (type == VerifyTypes.TYPE_SCAN && (dto.dynamicCode() == null || dto.dynamicCode().isBlank())) {
            throw BizException.param("扫码核销须提供动态码");
        }
        VerifyPrincipal principal = AuthContext.verify();
        VerifyResult result = verifyService.verify(new VerifyCommand(
                dto.cardNo(),
                dto.dynamicCode(),
                principal.accountId(),
                principal.account(),
                principal.merchantId(),
                type,
                Yq.now(),
                dto.requestId(),
                Ips.current(),
                null));
        return ApiResponse.ok(result);
    }
}

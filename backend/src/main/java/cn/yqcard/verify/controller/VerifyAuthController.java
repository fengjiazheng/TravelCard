package cn.yqcard.verify.controller;

import cn.yqcard.common.ApiResponse;
import cn.yqcard.framework.security.AuthContext;
import cn.yqcard.verify.dto.AccountDtos.ChangePwdDto;
import cn.yqcard.verify.dto.AccountDtos.LoginDto;
import cn.yqcard.verify.service.AccountService;
import cn.yqcard.verify.support.Ips;
import cn.yqcard.verify.vo.AccountVos.AccountLoginVo;
import jakarta.validation.Valid;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 核销端 · 登录与改密（文档 4.2 V1 / V1a、7.2.2 #23 #24）。
 *
 * <ul>
 *   <li>#23 POST /api/v1/verify/login（公开，已在 AuthFilter 白名单）{account, password} → 登录结果</li>
 *   <li>#24 POST /api/v1/verify/password（T/M）{newPassword, confirmPassword} → { ok: true }；旧 token 立即失效</li>
 * </ul>
 */
@RestController
@RequestMapping("/api/v1/verify")
@Validated
public class VerifyAuthController {
    private final AccountService accountService;

    public VerifyAuthController(AccountService accountService) {
        this.accountService = accountService;
    }

    /** #23 登录。 */
    @PostMapping("/login")
    public ApiResponse<AccountLoginVo> login(@RequestBody @Valid LoginDto dto) {
        return ApiResponse.ok(accountService.login(dto.account(), dto.password(), Ips.current()));
    }

    /** #24 修改密码（首次登录强制改密也走这里）。 */
    @PostMapping("/password")
    public ApiResponse<Map<String, Object>> changePassword(@RequestBody @Valid ChangePwdDto dto) {
        accountService.changePassword(AuthContext.verify(), dto.newPassword(), dto.confirmPassword());
        return ApiResponse.ok(Map.of("ok", true));
    }
}

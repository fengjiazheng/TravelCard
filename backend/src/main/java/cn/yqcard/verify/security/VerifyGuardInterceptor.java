package cn.yqcard.verify.security;

import cn.yqcard.framework.security.AuthContext;
import cn.yqcard.framework.security.VerifyPrincipal;
import cn.yqcard.verify.service.AccountService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;

/**
 * 核销端守卫拦截器（文档 4.2 V1）：未改初始密码的 token 只放行登录与改密接口，其余核销端接口返回 2004；
 * 停用账号 / 停用景区 2002；账号不存在 2001。登录与改密接口由 {@link VerifyWebConfig} 排除在外。
 *
 * <p>只作用于本模块（cn.yqcard.verify）自己的 Controller：路径模式是 /api/v1/verify/**，
 * 但脚手架的测试控制器也挂在这个前缀下、用的是库里不存在的账号，所以按 handler 所属包再收一层，
 * 别的模块挂在同一前缀下的接口不受影响。抛出的 BizException 经 HandlerExceptionResolver
 * 交给 GlobalExceptionHandler 转成统一响应。
 */
@Component
public class VerifyGuardInterceptor implements HandlerInterceptor {
    private static final String MODULE_PACKAGE = "cn.yqcard.verify.";

    private final AccountService accountService;

    public VerifyGuardInterceptor(AccountService accountService) {
        this.accountService = accountService;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        if (!(handler instanceof HandlerMethod method)
                || !method.getBeanType().getName().startsWith(MODULE_PACKAGE)) {
            return true;
        }
        VerifyPrincipal principal = AuthContext.verify();
        accountService.requireUsable(principal.accountId());
        return true;
    }
}

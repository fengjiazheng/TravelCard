package cn.yqcard.verify.security;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * 注册核销端守卫拦截器：/api/v1/verify/** 除登录、改密外都要过 {@link VerifyGuardInterceptor}。
 * 脚手架的 WebConfig 是冻结文件，所以另起一个 WebMvcConfigurer（Spring 允许多个）。
 */
@Configuration
public class VerifyWebConfig implements WebMvcConfigurer {
    private final VerifyGuardInterceptor guardInterceptor;

    public VerifyWebConfig(VerifyGuardInterceptor guardInterceptor) {
        this.guardInterceptor = guardInterceptor;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(guardInterceptor)
                .addPathPatterns("/api/v1/verify/**")
                .excludePathPatterns("/api/v1/verify/login", "/api/v1/verify/password");
    }
}

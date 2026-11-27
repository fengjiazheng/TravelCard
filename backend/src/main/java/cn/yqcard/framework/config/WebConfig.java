package cn.yqcard.framework.config;

import cn.yqcard.framework.security.RoleAuthInterceptor;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Web MVC 配置：角色拦截器 + 上传文件的静态访问（/files/**）。
 */
@Configuration
public class WebConfig implements WebMvcConfigurer {
    private final RoleAuthInterceptor roleAuthInterceptor;
    private final YqProperties properties;

    public WebConfig(RoleAuthInterceptor roleAuthInterceptor, YqProperties properties) {
        this.roleAuthInterceptor = roleAuthInterceptor;
        this.properties = properties;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(roleAuthInterceptor).addPathPatterns("/api/v1/**");
    }

    @Override
    public void addResourceHandlers(ResourceHandlerRegistry registry) {
        Path dir = Path.of(properties.getUpload().getDir());
        try {
            Files.createDirectories(dir);
        } catch (IOException e) {
            throw new IllegalStateException("无法创建上传目录: " + dir, e);
        }
        // 上传接口返回形如 /files/xxx.png 的 URL，由这里映射到本地目录
        registry.addResourceHandler("/files/**").addResourceLocations(dir.toUri().toString());
    }
}

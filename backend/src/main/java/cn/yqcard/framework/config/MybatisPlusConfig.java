package cn.yqcard.framework.config;

import com.baomidou.mybatisplus.core.handlers.MetaObjectHandler;
import com.baomidou.mybatisplus.extension.plugins.MybatisPlusInterceptor;
import com.baomidou.mybatisplus.extension.plugins.inner.OptimisticLockerInnerInterceptor;
import com.baomidou.mybatisplus.extension.plugins.inner.PaginationInnerInterceptor;
import com.baomidou.mybatisplus.annotation.DbType;
import org.apache.ibatis.reflection.MetaObject;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.LocalDateTime;

/**
 * MyBatis-Plus 配置：分页插件 + create_time / update_time 自动填充。
 *
 * <p>实体约定：类上加 {@code @TableName("t_xxx")}，主键 {@code @TableId(type = IdType.AUTO)}，
 * 字段驼峰自动映射下划线列。JSON 列加 {@code @TableField(typeHandler = JacksonTypeHandler.class)}，
 * 并在 @TableName 上加 {@code autoResultMap = true}。
 */
@Configuration
public class MybatisPlusConfig {

    @Bean
    public MybatisPlusInterceptor mybatisPlusInterceptor() {
        MybatisPlusInterceptor interceptor = new MybatisPlusInterceptor();
        // 乐观锁：实体字段加 @Version，updateById 时自动带 version 条件并 +1（文档 6.5 第 1 条）
        interceptor.addInnerInterceptor(new OptimisticLockerInnerInterceptor());
        interceptor.addInnerInterceptor(new PaginationInnerInterceptor(DbType.MYSQL));
        return interceptor;
    }

    @Bean
    public MetaObjectHandler metaObjectHandler() {
        return new MetaObjectHandler() {
            @Override
            public void insertFill(MetaObject metaObject) {
                LocalDateTime now = LocalDateTime.now();
                if (metaObject.hasSetter("createTime") && metaObject.getValue("createTime") == null) {
                    metaObject.setValue("createTime", now);
                }
                if (metaObject.hasSetter("updateTime") && metaObject.getValue("updateTime") == null) {
                    metaObject.setValue("updateTime", now);
                }
            }

            @Override
            public void updateFill(MetaObject metaObject) {
                // update_time 交给数据库的 ON UPDATE CURRENT_TIMESTAMP；实体里显式传了值则不覆盖。
            }
        };
    }
}

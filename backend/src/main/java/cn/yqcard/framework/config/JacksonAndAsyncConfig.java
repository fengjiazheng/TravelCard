package cn.yqcard.framework.config;

import com.fasterxml.jackson.databind.Module;
import com.fasterxml.jackson.databind.ser.std.ToStringSerializer;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.fasterxml.jackson.datatype.jsr310.deser.LocalDateDeserializer;
import com.fasterxml.jackson.datatype.jsr310.deser.LocalDateTimeDeserializer;
import com.fasterxml.jackson.datatype.jsr310.ser.LocalDateSerializer;
import com.fasterxml.jackson.datatype.jsr310.ser.LocalDateTimeSerializer;
import org.springframework.boot.autoconfigure.jackson.Jackson2ObjectMapperBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeFormatterBuilder;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;

/**
 * Jackson 与并发配置（文档 7.1：金额用字符串两位小数；时间统一 yyyy-MM-dd HH:mm:ss，日期 yyyy-MM-dd）。
 */
@Configuration
@EnableScheduling
@EnableAsync
public class JacksonAndAsyncConfig {
    public static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    /** BigDecimal 一律序列化为字符串（保留 scale，如 "98.00"）。 */
    @Bean
    public Jackson2ObjectMapperBuilderCustomizer bigDecimalAsString() {
        return builder -> builder.serializerByType(BigDecimal.class, ToStringSerializer.instance);
    }

    /** java.time：出参 yyyy-MM-dd HH:mm:ss / yyyy-MM-dd；入参同时接受带 T 的 ISO 格式。 */
    @Bean
    public Module yqJavaTimeModule() {
        JavaTimeModule module = new JavaTimeModule();
        DateTimeFormatter flexibleDateTime = new DateTimeFormatterBuilder()
                .appendOptional(DATE_TIME)
                .appendOptional(DateTimeFormatter.ISO_LOCAL_DATE_TIME)
                .toFormatter();
        module.addSerializer(LocalDateTime.class, new LocalDateTimeSerializer(DATE_TIME));
        module.addDeserializer(LocalDateTime.class, new LocalDateTimeDeserializer(flexibleDateTime));
        module.addSerializer(LocalDate.class, new LocalDateSerializer(DateTimeFormatter.ISO_LOCAL_DATE));
        module.addDeserializer(LocalDate.class, new LocalDateDeserializer(DateTimeFormatter.ISO_LOCAL_DATE));
        return module;
    }

    /** 定时任务线程池：每个模块的 @Scheduled 方法共用，池大小 4。 */
    @Bean(name = "taskScheduler")
    public ThreadPoolTaskScheduler taskScheduler() {
        ThreadPoolTaskScheduler scheduler = new ThreadPoolTaskScheduler();
        scheduler.setPoolSize(4);
        scheduler.setThreadNamePrefix("yq-job-");
        scheduler.initialize();
        return scheduler;
    }

    /** @Async 用的线程池（通知发送等不阻塞主流程的轻量任务）。 */
    @Bean(name = "taskExecutor")
    public Executor taskExecutor() {
        return Executors.newFixedThreadPool(4, r -> {
            Thread t = new Thread(r, "yq-async-" + r.hashCode());
            t.setDaemon(true);
            return t;
        });
    }
}

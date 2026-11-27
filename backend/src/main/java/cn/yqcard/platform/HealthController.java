package cn.yqcard.platform;

import cn.yqcard.common.ApiResponse;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.Map;

/** 健康检查（接口 #100）。 */
@RestController
@RequestMapping("/api/v1")
public class HealthController {
    private final JdbcTemplate jdbcTemplate;

    public HealthController(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @GetMapping("/health")
    public ApiResponse<Map<String, Object>> health() {
        Map<String, Object> result = new LinkedHashMap<>();
        String db;
        try {
            jdbcTemplate.queryForObject("SELECT 1", Integer.class);
            db = "UP";
        } catch (RuntimeException e) {
            db = "DOWN";
        }
        result.put("status", "UP".equals(db) ? "UP" : "DEGRADED");
        result.put("db", db);
        result.put("time", LocalDateTime.now().withNano(0).toString().replace('T', ' '));
        return ApiResponse.ok(result);
    }
}

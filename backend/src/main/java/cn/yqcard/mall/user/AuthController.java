package cn.yqcard.mall.user;

import cn.yqcard.common.ApiResponse;
import cn.yqcard.common.BizException;
import cn.yqcard.framework.config.YqProperties;
import cn.yqcard.framework.security.JwtSupport;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import jakarta.validation.constraints.NotBlank;
import lombok.Data;
import org.apache.ibatis.annotations.Mapper;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * [替身] 微信登录（接口 #1）。文档假定现有小程序已有登录能力；本仓库用 mock 实现：
 * code 形如 "mock:holder1" 时 openid = "mock_holder1"（可复现，便于测试），
 * 其他 code 也按同一规则推导（只保留字母数字下划线连字符，最长 32 位）。
 *
 * <p>POST /api/v1/auth/login {code} → {token, expiresIn, userId, openid}
 */
@RestController
@RequestMapping("/api/v1")
@Validated
public class AuthController {
    private final UserMapper mapper;
    private final JwtSupport jwtSupport;
    private final YqProperties properties;

    public AuthController(UserMapper mapper, JwtSupport jwtSupport, YqProperties properties) {
        this.mapper = mapper;
        this.jwtSupport = jwtSupport;
        this.properties = properties;
    }

    @PostMapping("/auth/login")
    @Transactional
    public ApiResponse<Map<String, Object>> login(@RequestBody @jakarta.validation.Valid LoginRequest req) {
        if (req.getCode() == null || req.getCode().isBlank()) {
            throw BizException.param("code 必填");
        }
        String openid = "mock_" + req.getCode().trim().replaceAll("[^A-Za-z0-9_-]", "").substring(0,
                Math.min(32, req.getCode().trim().replaceAll("[^A-Za-z0-9_-]", "").length()));
        if (openid.equals("mock_")) {
            throw BizException.param("code 不合法");
        }
        UserEntity user = mapper.selectOne(new LambdaQueryWrapper<UserEntity>().eq(UserEntity::getOpenid, openid));
        if (user == null) {
            user = new UserEntity();
            user.setOpenid(openid);
            user.setNickname("用户" + openid.substring(Math.min(6, openid.length())));
            user.setStatus(1);
            mapper.insert(user);
        } else if (user.getStatus() != null && user.getStatus() == 0) {
            throw new BizException(cn.yqcard.common.ErrorCode.FORBIDDEN, "账号已停用");
        }
        String token = jwtSupport.issueUser(user.getId(), user.getOpenid());
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("token", token);
        result.put("expiresIn", properties.getJwt().getUserTtlHours() * 3600);
        result.put("userId", user.getId());
        result.put("openid", user.getOpenid());
        return ApiResponse.ok(result);
    }

    @Data
    public static class LoginRequest {
        @NotBlank(message = "必填")
        private String code;
    }
}

/** [替身] 微信登录用户 t_user。 */
@Data
@TableName("t_user")
class UserEntity {
    @TableId(type = IdType.AUTO)
    private Long id;
    private String openid;
    private String unionid;
    private String nickname;
    private String avatar;
    private String mobileTail;
    private Integer status;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;
}

@Mapper
interface UserMapper extends BaseMapper<UserEntity> {
}

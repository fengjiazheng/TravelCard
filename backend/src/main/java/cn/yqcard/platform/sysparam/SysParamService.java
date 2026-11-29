package cn.yqcard.platform.sysparam;

import cn.yqcard.common.BizException;
import cn.yqcard.common.ErrorCode;
import cn.yqcard.framework.security.AdminPrincipal;
import cn.yqcard.platform.admin.AdminUserEntity;
import cn.yqcard.platform.admin.AdminUserMapper;
import cn.yqcard.platform.audit.AuditLogService;
import cn.yqcard.platform.param.ParamService;
import cn.yqcard.platform.param.SysParamEntity;
import cn.yqcard.platform.param.SysParamMapper;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 全局参数（文档 4.4 B11、7.2.4 #93 / #94）。列表对运营 / 财务 / 超管开放；
 * 修改仅超管：须用超管自己的登录密码二次确认（BCrypt 校验），取值范围由 {@link ParamService} 校验，并写审计。
 *
 * <p>已有的 {@link ParamService} 只做通用读写与缓存，这里补上「谁在改、二次确认、审计、按类型校验」。
 */
@Service
public class SysParamService {

    public static final String ACTION_PARAM_CHANGE = "param_change";
    public static final String TARGET_PARAM = "param";
    private static final int VALUE_TYPE_NUMBER = 1;
    private static final int VALUE_TYPE_JSON = 4;
    private static final int VALUE_MAX_LENGTH = 255;

    private final ParamService paramService;
    private final SysParamMapper mapper;
    private final AdminUserMapper adminUserMapper;
    private final AuditLogService auditLog;
    private final ObjectMapper objectMapper;
    private final PasswordEncoder passwordEncoder = new BCryptPasswordEncoder();

    public SysParamService(ParamService paramService, SysParamMapper mapper, AdminUserMapper adminUserMapper,
                           AuditLogService auditLog, ObjectMapper objectMapper) {
        this.paramService = paramService;
        this.mapper = mapper;
        this.adminUserMapper = adminUserMapper;
        this.auditLog = auditLog;
        this.objectMapper = objectMapper;
    }

    /** #93 全部参数（按附录 C 顺序），附最近修改人姓名。 */
    public List<SysParamVo> list() {
        List<SysParamEntity> all = paramService.listAll();
        Set<Long> userIds = all.stream().map(SysParamEntity::getUpdateBy).filter(Objects::nonNull).collect(Collectors.toSet());
        Map<Long, String> names = userIds.isEmpty() ? Map.of()
                : adminUserMapper.selectBatchIds(userIds).stream()
                        .collect(Collectors.toMap(AdminUserEntity::getId, AdminUserEntity::getName, (a, b) -> a));
        return all.stream().map(e -> SysParamVo.of(e, e.getUpdateBy() == null ? null : names.get(e.getUpdateBy()))).toList();
    }

    /** #94 修改参数（仅超管；二次确认 + 取值校验 + 审计）。 */
    @Transactional
    public Map<String, Object> update(String key, SysParamUpdateRequest req, AdminPrincipal admin) {
        if (key == null || key.isBlank()) {
            throw BizException.param("参数键必填");
        }
        if (req == null || req.value() == null || req.value().isBlank()) {
            throw BizException.param("value 必填");
        }
        if (req.superPassword() == null || req.superPassword().isBlank()) {
            throw BizException.param("superPassword 必填（请输入超管密码二次确认）");
        }
        if (admin == null) {
            throw new BizException(ErrorCode.FORBIDDEN, "仅超级管理员可修改参数");
        }
        AdminUserEntity user = adminUserMapper.selectById(admin.adminId());
        if (user == null || !passwordEncoder.matches(req.superPassword(), user.getPwdHash())) {
            throw new BizException(ErrorCode.FORBIDDEN, "超管密码不正确");
        }
        SysParamEntity before = mapper.selectOne(new LambdaQueryWrapper<SysParamEntity>().eq(SysParamEntity::getParamKey, key));
        if (before == null) {
            throw BizException.param("参数不存在：" + key);
        }
        String value = req.value().trim();
        validateValueType(before, value);
        paramService.update(key, value, admin.adminId());
        auditLog.log(ACTION_PARAM_CHANGE, TARGET_PARAM, key, Map.of("value", before.getParamValue()),
                Map.of("value", value, "paramName", before.getParamName()),
                "修改全局参数 " + key + "：" + before.getParamValue() + " → " + value);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("paramKey", key);
        result.put("paramValue", value);
        result.put("ok", true);
        return result;
    }

    /** 按 value_type 校验格式；数值型的取值范围由 ParamService.update 校验。 */
    private void validateValueType(SysParamEntity entity, String value) {
        if (value.length() > VALUE_MAX_LENGTH) {
            throw BizException.param("参数值最多 " + VALUE_MAX_LENGTH + " 个字符");
        }
        Integer type = entity.getValueType();
        if (type != null && type == VALUE_TYPE_NUMBER) {
            try {
                new BigDecimal(value);
            } catch (NumberFormatException e) {
                throw BizException.param("参数 " + entity.getParamKey() + " 必须是数字");
            }
        } else if (type != null && type == VALUE_TYPE_JSON) {
            try {
                objectMapper.readTree(value);
            } catch (Exception e) {
                throw BizException.param("参数 " + entity.getParamKey() + " 必须是合法 JSON");
            }
        }
    }
}

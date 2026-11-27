package cn.yqcard.platform.admin;

import cn.yqcard.common.BizException;
import cn.yqcard.common.ErrorCode;
import cn.yqcard.common.PageQuery;
import cn.yqcard.common.PageResult;
import cn.yqcard.framework.config.YqProperties;
import cn.yqcard.framework.security.JwtSupport;
import cn.yqcard.framework.security.TokenRevocationRegistry;
import cn.yqcard.platform.audit.AuditLogService;
import cn.yqcard.platform.param.ParamService;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 后台账号（t_admin_user）。登录签发 admin token；角色 code：SUPER_ADMIN / OPERATOR / FINANCE。
 * 账号的增删改由 platform 模块的 Controller 提供，这里只放通用逻辑。
 */
@Service
public class AdminUserService implements ApplicationRunner {
    public static final String ROLE_SUPER_ADMIN = "SUPER_ADMIN";
    public static final String ROLE_OPERATOR = "OPERATOR";
    public static final String ROLE_FINANCE = "FINANCE";

    private final AdminUserMapper mapper;
    private final JwtSupport jwtSupport;
    private final TokenRevocationRegistry revocations;
    private final ParamService paramService;
    private final YqProperties properties;
    private final AuditLogService auditLog;
    private final PasswordEncoder passwordEncoder = new BCryptPasswordEncoder();
    private final SecureRandom random = new SecureRandom();

    public AdminUserService(AdminUserMapper mapper, JwtSupport jwtSupport, TokenRevocationRegistry revocations,
                            ParamService paramService, YqProperties properties, AuditLogService auditLog) {
        this.mapper = mapper;
        this.jwtSupport = jwtSupport;
        this.revocations = revocations;
        this.paramService = paramService;
        this.properties = properties;
        this.auditLog = auditLog;
    }

    /** 登录：校验密码、锁定、停用；签发 12 小时 token。 */
    @Transactional
    public Map<String, Object> login(String account, String password, String ip) {
        AdminUserEntity user = find(account);
        if (user == null) {
            throw new BizException(ErrorCode.BAD_CREDENTIALS);
        }
        LocalDateTime now = LocalDateTime.now();
        if (user.getLockUntil() != null && user.getLockUntil().isAfter(now)) {
            throw new BizException(ErrorCode.BAD_CREDENTIALS,
                    "账号已锁定，请 " + Math.max(1, java.time.Duration.between(now, user.getLockUntil()).toMinutes()) + " 分钟后再试");
        }
        if (user.getStatus() != null && user.getStatus() == 0) {
            throw new BizException(ErrorCode.FORBIDDEN, "账号已停用");
        }
        if (!passwordEncoder.matches(password == null ? "" : password, user.getPwdHash())) {
            int fail = (user.getFailCount() == null ? 0 : user.getFailCount()) + 1;
            user.setFailCount(fail);
            if (fail >= paramService.getInt("account.lock_fail_count")) {
                user.setLockUntil(now.plusMinutes(paramService.getInt("account.lock_minutes")));
                user.setFailCount(0);
            }
            mapper.updateById(user);
            throw new BizException(ErrorCode.BAD_CREDENTIALS);
        }
        user.setFailCount(0);
        user.setLockUntil(null);
        user.setLastLoginTime(now);
        user.setLastLoginIp(ip);
        mapper.updateById(user);
        String token = jwtSupport.issueAdmin(user.getId(), user.getAccount(), user.getName(), user.getRoleCode(),
                user.getTokenVersion());
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("token", token);
        result.put("expiresIn", properties.getJwt().getAdminTtlHours() * 3600);
        result.put("adminId", user.getId());
        result.put("name", user.getName());
        result.put("account", user.getAccount());
        result.put("roleCode", user.getRoleCode());
        return result;
    }

    public AdminUserEntity find(String account) {
        return mapper.selectOne(new LambdaQueryWrapper<AdminUserEntity>().eq(AdminUserEntity::getAccount, account));
    }

    public AdminUserEntity require(long id) {
        AdminUserEntity user = mapper.selectById(id);
        if (user == null) {
            throw BizException.param("后台账号不存在");
        }
        return user;
    }

    public PageResult<AdminUserEntity> page(Long pageNo, Long pageSize) {
        Page<AdminUserEntity> page = mapper.selectPage(PageQuery.of(pageNo, pageSize).toPage(),
                new LambdaQueryWrapper<AdminUserEntity>().orderByAsc(AdminUserEntity::getId));
        page.getRecords().forEach(u -> u.setPwdHash(null));
        return PageResult.of(page);
    }

    public List<AdminUserEntity> listAll() {
        return mapper.selectList(new LambdaQueryWrapper<AdminUserEntity>().orderByAsc(AdminUserEntity::getId));
    }

    @Transactional
    public AdminUserEntity create(String name, String account, String password, String roleCode) {
        checkRole(roleCode);
        if (!account.matches("[A-Za-z0-9_]{4,32}")) {
            throw BizException.param("账号须为 4~32 位字母、数字或下划线");
        }
        if (find(account) != null) {
            throw BizException.param("账号已存在");
        }
        AdminUserEntity user = new AdminUserEntity();
        user.setName(name);
        user.setAccount(account);
        user.setPwdHash(passwordEncoder.encode(password));
        user.setRoleCode(roleCode);
        user.setStatus(1);
        user.setTokenVersion(0);
        user.setFailCount(0);
        mapper.insert(user);
        auditLog.log("account_create", "admin_user", user.getId(), null,
                Map.of("account", account, "roleCode", roleCode), "新增后台账号");
        return user;
    }

    @Transactional
    public void update(long id, String name, String roleCode, Integer status) {
        AdminUserEntity user = require(id);
        if (roleCode != null) {
            checkRole(roleCode);
            user.setRoleCode(roleCode);
        }
        if (name != null) {
            user.setName(name);
        }
        if (status != null) {
            user.setStatus(status);
            if (status == 0) {
                bumpTokenVersion(user);
            }
        }
        mapper.updateById(user);
        auditLog.log("account_update", "admin_user", id, null,
                Map.of("roleCode", user.getRoleCode(), "status", user.getStatus()), "编辑后台账号");
    }

    /** 重置密码：生成 10 位随机密码（仅此一次返回），旧 token 立即失效。 */
    @Transactional
    public String resetPassword(long id) {
        AdminUserEntity user = require(id);
        String raw = random.ints('0', 'z' + 1)
                .filter(c -> Character.isLetterOrDigit(c) && !(c == '0' || c == 'O' || c == 'I' || c == 'l' || c == '1'))
                .limit(10)
                .collect(StringBuilder::new, StringBuilder::appendCodePoint, StringBuilder::append)
                .toString();
        user.setPwdHash(passwordEncoder.encode(raw));
        user.setFailCount(0);
        user.setLockUntil(null);
        bumpTokenVersion(user);
        mapper.updateById(user);
        auditLog.log("account_reset_pwd", "admin_user", id, null, null, "重置后台账号密码");
        return raw;
    }

    private void bumpTokenVersion(AdminUserEntity user) {
        user.setTokenVersion((user.getTokenVersion() == null ? 0 : user.getTokenVersion()) + 1);
        revocations.bump(JwtSupport.AUD_ADMIN, user.getId());
    }

    private static void checkRole(String roleCode) {
        if (!ROLE_SUPER_ADMIN.equals(roleCode) && !ROLE_OPERATOR.equals(roleCode) && !ROLE_FINANCE.equals(roleCode)) {
            throw BizException.param("角色只能是 SUPER_ADMIN / OPERATOR / FINANCE");
        }
    }

    /** 首次启动建三个默认账号（admin / ops01 / fin01），仅在 yq.admin.bootstrap-enabled=true 时。 */
    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        if (!properties.getAdmin().isBootstrapEnabled()) {
            return;
        }
        String raw = properties.getAdmin().getBootstrapPassword();
        if (find("admin") == null) {
            create("超级管理员", "admin", raw, ROLE_SUPER_ADMIN);
        }
        if (find("ops01") == null) {
            create("运营专员", "ops01", raw, ROLE_OPERATOR);
        }
        if (find("fin01") == null) {
            create("财务", "fin01", raw, ROLE_FINANCE);
        }
    }
}

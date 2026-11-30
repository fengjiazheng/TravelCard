package cn.yqcard.platform.adminuser;

import cn.yqcard.common.BizException;
import cn.yqcard.common.PageResult;
import cn.yqcard.platform.admin.AdminUserEntity;
import cn.yqcard.platform.admin.AdminUserMapper;
import cn.yqcard.platform.admin.AdminUserService;
import cn.yqcard.platform.audit.AuditLogService;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 后台账号管理（文档 4.4 B12、7.2.4 #96 / #97）。复用已有 {@link AdminUserService} 的创建 / 编辑能力
 * （含角色校验、停用后旧 token 失效、审计），这里补上：分页 VO、编辑时改账号、初始密码、最后一个超管的保护。
 */
@Service
public class AdminUserManageService {

    private static final int NAME_MAX = 32;
    private static final int PASSWORD_MIN = 6;
    private static final int PASSWORD_MAX = 32;
    private static final String ACCOUNT_PATTERN = "[A-Za-z0-9_]{4,32}";
    /** 与 AdminUserService.resetPassword 同一字符集：去掉 0 O I l 1 */
    private static final String PASSWORD_CHARS = "ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz23456789";

    private final AdminUserService adminUsers;
    private final AdminUserMapper mapper;
    private final AuditLogService auditLog;
    private final SecureRandom random = new SecureRandom();

    public AdminUserManageService(AdminUserService adminUsers, AdminUserMapper mapper, AuditLogService auditLog) {
        this.adminUsers = adminUsers;
        this.mapper = mapper;
        this.auditLog = auditLog;
    }

    /** #96 账号列表（按 id 升序）。 */
    public PageResult<AdminUserVo> page(Long pageNo, Long pageSize) {
        PageResult<AdminUserEntity> page = adminUsers.page(pageNo, pageSize);
        return page.map(AdminUserVo::of);
    }

    /** #97 新增：id、name、account、roleCode、status 必填；未传 password 时生成随机初始密码并仅此一次返回。 */
    @Transactional
    public Map<String, Object> save(AdminUserSaveRequest req) {
        if (req == null) {
            throw BizException.param("请求体必填");
        }
        String name = requireName(req.name());
        String account = requireAccount(req.account());
        Integer status = requireStatus(req.status());
        if (req.id() == null) {
            boolean generated = req.password() == null || req.password().isBlank();
            String password = generated ? randomPassword(10) : req.password();
            if (!generated && (password.length() < PASSWORD_MIN || password.length() > PASSWORD_MAX)) {
                throw BizException.param("密码长度须为 " + PASSWORD_MIN + "~" + PASSWORD_MAX + " 位");
            }
            AdminUserEntity user = adminUsers.create(name, account, password, req.roleCode());
            if (status == 0) {
                adminUsers.update(user.getId(), null, null, 0);
            }
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("ok", true);
            result.put("id", user.getId());
            if (generated) {
                result.put("initialPassword", password);
            }
            return result;
        }
        update(req.id(), name, account, req.roleCode(), status);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("ok", true);
        result.put("id", req.id());
        return result;
    }

    /**
     * 重置密码（第五轮契约 B）：复用 {@link AdminUserService#resetPassword}（生成 10 位随机密码、写哈希、
     * token 版本 +1 让旧登录态失效），新密码只在本次响应里出现一次。停用账号也可以重置，重置后仍是停用。
     */
    @Transactional
    public ResetPasswordVo resetPassword(long id) {
        AdminUserEntity user = adminUsers.require(id);
        // 审计由 AdminUserService.resetPassword 写（action = account_reset_pwd），这里不重复记
        String password = adminUsers.resetPassword(id);
        return new ResetPasswordVo(user.getId(), user.getAccount(), password);
    }

    /** 编辑：改账号须唯一；不能停用或降级最后一个启用的超级管理员。 */
    private void update(long id, String name, String account, String roleCode, Integer status) {
        if (roleCode == null || roleCode.isBlank()) {
            throw BizException.param("roleCode 必填");
        }
        AdminUserEntity user = adminUsers.require(id);
        if (AdminUserService.ROLE_SUPER_ADMIN.equals(user.getRoleCode())
                && (!AdminUserService.ROLE_SUPER_ADMIN.equals(roleCode) || status == 0)) {
            Long others = mapper.selectCount(new LambdaQueryWrapper<AdminUserEntity>()
                    .eq(AdminUserEntity::getRoleCode, AdminUserService.ROLE_SUPER_ADMIN)
                    .eq(AdminUserEntity::getStatus, 1)
                    .ne(AdminUserEntity::getId, id));
            if (others == null || others == 0) {
                throw BizException.param("不能停用或降级最后一个启用的超级管理员");
            }
        }
        if (!account.equals(user.getAccount())) {
            if (adminUsers.find(account) != null) {
                throw BizException.param("账号已存在");
            }
            mapper.update(null, new LambdaUpdateWrapper<AdminUserEntity>()
                    .eq(AdminUserEntity::getId, id)
                    .set(AdminUserEntity::getAccount, account));
            auditLog.log("account_update", "admin_user", id, Map.of("account", user.getAccount()),
                    Map.of("account", account), "修改后台账号登录名");
        }
        adminUsers.update(id, name, roleCode, status);
    }

    private static String requireName(String name) {
        if (name == null || name.isBlank()) {
            throw BizException.param("name 必填");
        }
        String value = name.trim();
        if (value.length() > NAME_MAX) {
            throw BizException.param("姓名最多 " + NAME_MAX + " 个字符");
        }
        return value;
    }

    private static String requireAccount(String account) {
        if (account == null || account.isBlank()) {
            throw BizException.param("account 必填");
        }
        String value = account.trim();
        if (!value.matches(ACCOUNT_PATTERN)) {
            throw BizException.param("账号须为 4~32 位字母、数字或下划线");
        }
        return value;
    }

    private static Integer requireStatus(Integer status) {
        if (status == null) {
            throw BizException.param("status 必填（1 启用 0 停用）");
        }
        if (status != 0 && status != 1) {
            throw BizException.param("status 只能是 1（启用）或 0（停用）");
        }
        return status;
    }

    private String randomPassword(int length) {
        StringBuilder sb = new StringBuilder(length);
        for (int i = 0; i < length; i++) {
            sb.append(PASSWORD_CHARS.charAt(random.nextInt(PASSWORD_CHARS.length())));
        }
        return sb.toString();
    }

    /** 重置密码结果：password 是仅此一次返回的新密码。 */
    public record ResetPasswordVo(long id, String account, String password) {
    }
}

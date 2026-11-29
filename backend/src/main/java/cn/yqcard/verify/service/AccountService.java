package cn.yqcard.verify.service;

import cn.yqcard.common.BizException;
import cn.yqcard.common.ErrorCode;
import cn.yqcard.common.PageQuery;
import cn.yqcard.common.PageResult;
import cn.yqcard.common.Yq;
import cn.yqcard.framework.config.YqProperties;
import cn.yqcard.framework.security.JwtSupport;
import cn.yqcard.framework.security.TokenRevocationRegistry;
import cn.yqcard.framework.security.VerifyPrincipal;
import cn.yqcard.platform.audit.AuditLogService;
import cn.yqcard.platform.param.ParamService;
import cn.yqcard.verify.VerifyTypes;
import cn.yqcard.verify.entity.MerchantEntity;
import cn.yqcard.verify.entity.VerifyAccountEntity;
import cn.yqcard.verify.mapper.MerchantMapper;
import cn.yqcard.verify.mapper.VerifyAccountMapper;
import cn.yqcard.verify.vo.AccountVos.AccountLoginVo;
import cn.yqcard.verify.vo.AccountVos.AccountVo;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * 核销端账号（检票员 / 景区管理员，文档 4.2 V1 / V1a、4.4 B7、7.2.2 #23 #24、7.2.4 #73~#75）。
 *
 * <ul>
 *   <li>登录：账号或密码错误统一 2005；连续错 account.lock_fail_count 次锁定 account.lock_minutes 分钟；停用 2002；</li>
 *   <li>改密 / 停用 / 重置密码：token_version + 1 并登记到 {@link TokenRevocationRegistry}，旧 token 立即 2001；</li>
 *   <li>守卫 {@link #requireUsable}：未改初始密码的 token 只放行改密接口（2004），停用 2002。</li>
 * </ul>
 * 账号一律由运营在后台创建；初始密码只返回一次。
 */
@Service
public class AccountService {
    public static final String ACTION_RESET_PWD = "reset_pwd";
    public static final String ACTION_ENABLE = "enable";
    public static final String ACTION_DISABLE = "disable";

    private static final Logger log = LoggerFactory.getLogger(AccountService.class);
    private static final Pattern ACCOUNT = Pattern.compile("^[A-Za-z0-9]{4,20}$");
    private static final Pattern HAS_LETTER = Pattern.compile(".*[A-Za-z].*");
    private static final Pattern HAS_DIGIT = Pattern.compile(".*\\d.*");
    /** 初始密码字符集：8 位、字母 + 数字，排除易混字符 0 O I l 1。 */
    private static final String PWD_LETTERS = "ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz";
    private static final String PWD_DIGITS = "23456789";
    private static final int PWD_LENGTH = 8;

    private final VerifyAccountMapper accountMapper;
    private final MerchantMapper merchantMapper;
    private final JwtSupport jwtSupport;
    private final TokenRevocationRegistry revocations;
    private final ParamService paramService;
    private final YqProperties properties;
    private final AuditLogService auditLog;
    private final PasswordEncoder passwordEncoder = new BCryptPasswordEncoder();
    private final SecureRandom random = new SecureRandom();

    /** 新建 / 重置的结果：账号 id 与只返回一次的初始密码。 */
    public record CreatedAccount(long id, String initialPassword) {
    }

    public AccountService(VerifyAccountMapper accountMapper, MerchantMapper merchantMapper, JwtSupport jwtSupport,
                          TokenRevocationRegistry revocations, ParamService paramService, YqProperties properties,
                          AuditLogService auditLog) {
        this.accountMapper = accountMapper;
        this.merchantMapper = merchantMapper;
        this.jwtSupport = jwtSupport;
        this.revocations = revocations;
        this.paramService = paramService;
        this.properties = properties;
        this.auditLog = auditLog;
    }

    // ---------- 登录 / 改密 / 守卫 ----------

    /** #23 登录：校验锁定、停用、密码；成功签发 12 小时 token 并记录最近登录时间与 IP。 */
    @Transactional
    public AccountLoginVo login(String account, String password, String ip) {
        if (account == null || account.isBlank() || password == null || password.isEmpty()) {
            throw BizException.param("账号与密码必填");
        }
        String name = account.trim();
        VerifyAccountEntity acc = accountMapper.selectOne(new LambdaQueryWrapper<VerifyAccountEntity>()
                .eq(VerifyAccountEntity::getAccount, name));
        if (acc == null) {
            log.info("核销端登录失败 account={} code={}（账号不存在）", name, ErrorCode.BAD_CREDENTIALS.code());
            throw new BizException(ErrorCode.BAD_CREDENTIALS);
        }
        LocalDateTime now = Yq.now();
        if (acc.getLockUntil() != null && acc.getLockUntil().isAfter(now)) {
            long minutes = Math.max(1, (Duration.between(now, acc.getLockUntil()).toSeconds() + 59) / 60);
            log.info("核销端登录失败 account={} code={}（已锁定）", name, ErrorCode.BAD_CREDENTIALS.code());
            throw new BizException(ErrorCode.BAD_CREDENTIALS, "账号已锁定，请 " + minutes + " 分钟后再试");
        }
        if (acc.getStatus() != null && acc.getStatus() == VerifyTypes.DISABLED) {
            log.info("核销端登录失败 account={} code={}（已停用）", name, ErrorCode.FORBIDDEN.code());
            throw new BizException(ErrorCode.FORBIDDEN, "账号已停用，请联系运营");
        }
        if (!passwordEncoder.matches(password, acc.getPwdHash())) {
            recordFailure(acc, now);
            log.info("核销端登录失败 account={} code={}（密码错误）", name, ErrorCode.BAD_CREDENTIALS.code());
            throw new BizException(ErrorCode.BAD_CREDENTIALS);
        }
        accountMapper.update(null, new LambdaUpdateWrapper<VerifyAccountEntity>()
                .eq(VerifyAccountEntity::getId, acc.getId())
                .set(VerifyAccountEntity::getFailCount, 0)
                .set(VerifyAccountEntity::getLockUntil, null)
                .set(VerifyAccountEntity::getLastLoginTime, now)
                .set(VerifyAccountEntity::getLastLoginIp, ip));
        log.info("核销端登录成功 account={} accountId={} merchantId={}", name, acc.getId(), acc.getMerchantId());

        MerchantEntity merchant = merchantMapper.selectById(acc.getMerchantId());
        int role = acc.getRole() == null ? VerifyTypes.ROLE_TICKET : acc.getRole();
        String token = jwtSupport.issueVerify(acc.getId(), acc.getMerchantId(), role, acc.getAccount(),
                acc.getRealName(), acc.getTokenVersion() == null ? 0 : acc.getTokenVersion());
        return new AccountLoginVo(
                token,
                properties.getJwt().getVerifyTtlHours() * 3600,
                acc.getId(),
                acc.getMerchantId(),
                merchant == null ? null : merchant.getMerchantName(),
                role,
                VerifyTypes.roleName(role),
                acc.getRealName(),
                acc.getPwdChanged() == null || acc.getPwdChanged() == 0);
    }

    /**
     * #24 修改密码：长度在 account.pwd_min_len ~ account.pwd_max_len，同时含字母和数字，
     * 两次输入一致，不得与当前密码相同。成功后旧 token 立即失效，需用新密码重新登录。
     */
    @Transactional
    public void changePassword(VerifyPrincipal principal, String newPassword, String confirmPassword) {
        VerifyAccountEntity acc = requireAccount(principal.accountId());
        int min = paramService.getInt("account.pwd_min_len");
        int max = paramService.getInt("account.pwd_max_len");
        if (newPassword == null || newPassword.length() < min || newPassword.length() > max) {
            throw BizException.param("新密码长度须为 " + min + "~" + max + " 位");
        }
        if (!HAS_LETTER.matcher(newPassword).matches() || !HAS_DIGIT.matcher(newPassword).matches()) {
            throw BizException.param("新密码须同时包含字母和数字");
        }
        if (confirmPassword != null && !confirmPassword.isBlank() && !confirmPassword.equals(newPassword)) {
            throw BizException.param("两次输入的密码不一致");
        }
        if (passwordEncoder.matches(newPassword, acc.getPwdHash())) {
            throw BizException.param("新密码不能与原密码相同");
        }
        int tokenVersion = bumpTokenVersion(acc);
        accountMapper.update(null, new LambdaUpdateWrapper<VerifyAccountEntity>()
                .eq(VerifyAccountEntity::getId, acc.getId())
                .set(VerifyAccountEntity::getPwdHash, passwordEncoder.encode(newPassword))
                .set(VerifyAccountEntity::getPwdChanged, 1)
                .set(VerifyAccountEntity::getTokenVersion, tokenVersion)
                .set(VerifyAccountEntity::getFailCount, 0)
                .set(VerifyAccountEntity::getLockUntil, null));
        // 审计不记密码明文 / 哈希
        auditLog.log("verify_account_change_pwd", "verify_account", acc.getId(), null,
                Map.of("pwdChanged", 1, "tokenVersion", tokenVersion), "核销员修改密码");
    }

    /** 守卫：账号不存在 → 2001；停用（或所属景区停用）→ 2002；未改初始密码 → 2004。 */
    public void requireUsable(long accountId) {
        VerifyAccountEntity acc = accountMapper.selectById(accountId);
        if (acc == null) {
            throw new BizException(ErrorCode.UNAUTHORIZED);
        }
        if (acc.getStatus() != null && acc.getStatus() == VerifyTypes.DISABLED) {
            throw new BizException(ErrorCode.FORBIDDEN, "账号已停用，请联系运营");
        }
        MerchantEntity merchant = merchantMapper.selectById(acc.getMerchantId());
        if (merchant == null || merchant.getStatus() == null || merchant.getStatus() != VerifyTypes.ENABLED) {
            throw new BizException(ErrorCode.FORBIDDEN, "所属景区已停用，请联系运营");
        }
        if (acc.getPwdChanged() == null || acc.getPwdChanged() == 0) {
            throw new BizException(ErrorCode.MUST_CHANGE_PWD);
        }
    }

    // ---------- 后台：账号管理 ----------

    /** #73 分页列表，按 id 升序；merchantId / role / status 可选。 */
    public PageResult<AccountVo> page(Long merchantId, Integer role, Integer status, Long pageNo, Long pageSize) {
        LambdaQueryWrapper<VerifyAccountEntity> wrapper = new LambdaQueryWrapper<>();
        if (merchantId != null) {
            wrapper.eq(VerifyAccountEntity::getMerchantId, merchantId);
        }
        if (role != null) {
            wrapper.eq(VerifyAccountEntity::getRole, role);
        }
        if (status != null) {
            wrapper.eq(VerifyAccountEntity::getStatus, status);
        }
        wrapper.orderByAsc(VerifyAccountEntity::getId);
        Page<VerifyAccountEntity> page = accountMapper.selectPage(PageQuery.of(pageNo, pageSize).toPage(), wrapper);
        Map<Long, String> names = merchantNames();
        return PageResult.of(page).map(a -> toVo(a, names.get(a.getMerchantId())));
    }

    /** #74 新增核销员：账号 4~20 位字母数字且唯一；景区须存在；角色 1 / 2。返回初始密码（只此一次）。 */
    @Transactional
    public CreatedAccount create(String account, String realName, Long merchantId, Integer role, long adminId) {
        if (account == null || account.isBlank()) {
            throw BizException.param("账号不能为空");
        }
        String name = account.trim();
        if (!ACCOUNT.matcher(name).matches()) {
            throw BizException.param("账号须为 4~20 位字母或数字");
        }
        if (realName == null || realName.isBlank()) {
            throw BizException.param("姓名不能为空");
        }
        if (merchantId == null || merchantMapper.selectById(merchantId) == null) {
            throw BizException.param("景区不存在");
        }
        if (role == null || (role != VerifyTypes.ROLE_TICKET && role != VerifyTypes.ROLE_MANAGER)) {
            throw BizException.param("角色只能是 1 检票员 / 2 景区管理员");
        }
        if (accountMapper.selectCount(new LambdaQueryWrapper<VerifyAccountEntity>()
                .eq(VerifyAccountEntity::getAccount, name)) > 0) {
            throw BizException.param("账号已存在");
        }
        String initialPassword = generatePassword();
        VerifyAccountEntity acc = new VerifyAccountEntity();
        acc.setAccount(name);
        acc.setPwdHash(passwordEncoder.encode(initialPassword));
        acc.setRealName(realName.trim());
        acc.setMerchantId(merchantId);
        acc.setRole(role);
        acc.setStatus(VerifyTypes.ENABLED);
        acc.setPwdChanged(0);
        acc.setTokenVersion(0);
        acc.setFailCount(0);
        acc.setCreateBy(adminId);
        accountMapper.insert(acc);
        auditLog.log("verify_account_create", "verify_account", acc.getId(), null,
                Map.of("account", name, "realName", acc.getRealName(), "merchantId", merchantId, "role", role),
                "新增核销员：" + name);
        return new CreatedAccount(acc.getId(), initialPassword);
    }

    /**
     * #75 账号操作：reset_pwd（生成新初始密码、需再次改密）/ enable / disable（停用即时生效）。
     *
     * @return reset_pwd 时返回新的初始密码，其余为 null
     */
    @Transactional
    public String action(long id, String action, long adminId) {
        if (id <= 0 || action == null) {
            throw BizException.param("账号不存在");
        }
        VerifyAccountEntity acc = accountMapper.selectById(id);
        if (acc == null) {
            throw BizException.param("账号不存在");
        }
        switch (action) {
            case ACTION_RESET_PWD -> {
                String initialPassword = generatePassword();
                int tokenVersion = bumpTokenVersion(acc);
                accountMapper.update(null, new LambdaUpdateWrapper<VerifyAccountEntity>()
                        .eq(VerifyAccountEntity::getId, id)
                        .set(VerifyAccountEntity::getPwdHash, passwordEncoder.encode(initialPassword))
                        .set(VerifyAccountEntity::getPwdChanged, 0)
                        .set(VerifyAccountEntity::getTokenVersion, tokenVersion)
                        .set(VerifyAccountEntity::getFailCount, 0)
                        .set(VerifyAccountEntity::getLockUntil, null));
                auditLog.log("verify_account_reset_pwd", "verify_account", id, null,
                        Map.of("pwdChanged", 0, "tokenVersion", tokenVersion), "重置核销员密码：" + acc.getAccount());
                return initialPassword;
            }
            case ACTION_ENABLE -> {
                if (acc.getStatus() != null && acc.getStatus() == VerifyTypes.ENABLED) {
                    return null;
                }
                accountMapper.update(null, new LambdaUpdateWrapper<VerifyAccountEntity>()
                        .eq(VerifyAccountEntity::getId, id)
                        .set(VerifyAccountEntity::getStatus, VerifyTypes.ENABLED));
                auditLog.log("verify_account_enable", "verify_account", id,
                        Map.of("status", VerifyTypes.DISABLED), Map.of("status", VerifyTypes.ENABLED),
                        "启用核销员：" + acc.getAccount());
                return null;
            }
            case ACTION_DISABLE -> {
                if (acc.getStatus() != null && acc.getStatus() == VerifyTypes.DISABLED) {
                    return null;
                }
                int tokenVersion = bumpTokenVersion(acc);
                accountMapper.update(null, new LambdaUpdateWrapper<VerifyAccountEntity>()
                        .eq(VerifyAccountEntity::getId, id)
                        .set(VerifyAccountEntity::getStatus, VerifyTypes.DISABLED)
                        .set(VerifyAccountEntity::getTokenVersion, tokenVersion));
                auditLog.log("verify_account_disable", "verify_account", id,
                        Map.of("status", VerifyTypes.ENABLED), Map.of("status", VerifyTypes.DISABLED),
                        "停用核销员：" + acc.getAccount());
                return null;
            }
            default -> throw BizException.param("action 只能是 reset_pwd / enable / disable");
        }
    }

    // ---------- 内部 ----------

    private VerifyAccountEntity requireAccount(long accountId) {
        VerifyAccountEntity acc = accountMapper.selectById(accountId);
        if (acc == null) {
            throw new BizException(ErrorCode.UNAUTHORIZED);
        }
        return acc;
    }

    /** 密码错：fail_count + 1；达到 account.lock_fail_count 次则锁定 account.lock_minutes 分钟并清零计数。 */
    private void recordFailure(VerifyAccountEntity acc, LocalDateTime now) {
        int fail = (acc.getFailCount() == null ? 0 : acc.getFailCount()) + 1;
        if (fail >= paramService.getInt("account.lock_fail_count")) {
            accountMapper.update(null, new LambdaUpdateWrapper<VerifyAccountEntity>()
                    .eq(VerifyAccountEntity::getId, acc.getId())
                    .set(VerifyAccountEntity::getLockUntil, now.plusMinutes(paramService.getInt("account.lock_minutes")))
                    .set(VerifyAccountEntity::getFailCount, 0));
        } else {
            accountMapper.update(null, new LambdaUpdateWrapper<VerifyAccountEntity>()
                    .eq(VerifyAccountEntity::getId, acc.getId())
                    .set(VerifyAccountEntity::getFailCount, fail));
        }
    }

    /** token_version + 1 并登记失效；返回新版本号（签发新 token 时用）。 */
    private int bumpTokenVersion(VerifyAccountEntity acc) {
        revocations.bump(JwtSupport.AUD_VERIFY, acc.getId());
        return (acc.getTokenVersion() == null ? 0 : acc.getTokenVersion()) + 1;
    }

    /** 8 位、至少一个字母和一个数字、排除 0 O I l 1。 */
    String generatePassword() {
        char[] chars = new char[PWD_LENGTH];
        chars[0] = PWD_LETTERS.charAt(random.nextInt(PWD_LETTERS.length()));
        chars[1] = PWD_DIGITS.charAt(random.nextInt(PWD_DIGITS.length()));
        String all = PWD_LETTERS + PWD_DIGITS;
        for (int i = 2; i < PWD_LENGTH; i++) {
            chars[i] = all.charAt(random.nextInt(all.length()));
        }
        for (int i = chars.length - 1; i > 0; i--) {
            int j = random.nextInt(i + 1);
            char tmp = chars[i];
            chars[i] = chars[j];
            chars[j] = tmp;
        }
        return new String(chars);
    }

    private Map<Long, String> merchantNames() {
        Map<Long, String> names = new HashMap<>();
        List<MerchantEntity> merchants = merchantMapper.selectList(null);
        for (MerchantEntity m : merchants) {
            names.put(m.getId(), m.getMerchantName());
        }
        return names;
    }

    private static AccountVo toVo(VerifyAccountEntity a, String merchantName) {
        int role = a.getRole() == null ? VerifyTypes.ROLE_TICKET : a.getRole();
        return new AccountVo(
                a.getId(),
                a.getAccount(),
                a.getRealName(),
                a.getMerchantId(),
                merchantName,
                role,
                VerifyTypes.roleName(role),
                a.getStatus() == null ? VerifyTypes.ENABLED : a.getStatus(),
                a.getPwdChanged() != null && a.getPwdChanged() == 1,
                a.getLastLoginTime(),
                a.getCreateTime());
    }
}

package cn.yqcard.verify.service;

import cn.yqcard.common.BizException;
import cn.yqcard.common.Yq;
import cn.yqcard.platform.audit.AuditLogService;
import cn.yqcard.platform.param.ParamService;
import cn.yqcard.verify.VerifyTypes;
import cn.yqcard.verify.entity.MerchantEntity;
import cn.yqcard.verify.mapper.MerchantMapper;
import cn.yqcard.verify.service.VerifyService.VerifyCommand;
import cn.yqcard.verify.support.Ips;
import cn.yqcard.verify.vo.VerifyCoreVos.VerifyResult;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 后台补录核销（开发文档 4.5.2、4.4 B8、5.6；接口 #78）。
 *
 * <p>景区断网时按纸质登记放行，次日由运营补录（verify_type=3）。走与扫码相同的校验
 * （卡状态、有效期、限次、节假日、同卡同景区同日唯一，按实际核销日判断），补录记录同样计入结算次数。
 * 归属月份：实际核销日所在月份尚未出单则归该月；已出单则归入补录当月并备注「跨月补录」。
 */
@Service
public class VerifySupplementService {
    static final String CROSS_MONTH_MARK = "（跨月补录）";
    private static final DateTimeFormatter MONTH = DateTimeFormatter.ofPattern("yyyy-MM");
    private static final int REASON_MAX = 100;

    private final VerifyService verifyService;
    private final MerchantMapper merchantMapper;
    private final JdbcTemplate jdbc;
    private final ParamService paramService;
    private final AuditLogService auditLog;

    /** recordId + 归属月份 + 是否跨月。 */
    public record SupplementResult(long recordId, String settleMonth, boolean crossMonth) {
    }

    /** 补录入参（与 HTTP 入参一致，便于单独测试）。 */
    public record SupplementCommand(String cardNo, long merchantId, LocalDateTime verifyTime, String reason,
                                    String requestId) {
    }

    public VerifySupplementService(VerifyService verifyService, MerchantMapper merchantMapper, JdbcTemplate jdbc,
                                   ParamService paramService, AuditLogService auditLog) {
        this.verifyService = verifyService;
        this.merchantMapper = merchantMapper;
        this.jdbc = jdbc;
        this.paramService = paramService;
        this.auditLog = auditLog;
    }

    @Transactional
    public SupplementResult supplement(SupplementCommand cmd) {
        if (cmd.cardNo() == null || cmd.cardNo().isBlank()) {
            throw BizException.param("卡号不能为空");
        }
        if (cmd.requestId() == null || cmd.requestId().isBlank()) {
            throw BizException.param("requestId 不能为空");
        }
        if (cmd.reason() == null || cmd.reason().isBlank()) {
            throw BizException.param("补录原因不能为空");
        }
        if (cmd.verifyTime() == null) {
            throw BizException.param("实际核销时间不能为空");
        }
        LocalDate today = Yq.today();
        LocalDate asOf = cmd.verifyTime().toLocalDate();
        if (!asOf.isBefore(today)) {
            throw BizException.param("实际核销时间不得晚于昨天");
        }
        int maxDays = paramService.getInt("verify.supplement_max_days");
        if (asOf.isBefore(today.minusDays(maxDays))) {
            throw BizException.param("最早只能补录 " + maxDays + " 天前的记录");
        }
        MerchantEntity merchant = merchantMapper.selectById(cmd.merchantId());
        if (merchant == null || merchant.getStatus() == null || merchant.getStatus() != VerifyTypes.ENABLED) {
            throw BizException.param("景区不存在或已停用");
        }

        String reason = cmd.reason().trim();
        String settleMonth = MONTH.format(asOf);
        boolean crossMonth = statementExists(cmd.merchantId(), settleMonth);
        if (crossMonth) {
            settleMonth = MONTH.format(today);
            String marked = reason + CROSS_MONTH_MARK;
            reason = marked.length() > REASON_MAX ? marked.substring(0, REASON_MAX) : marked;
        }

        VerifyResult result = verifyService.verify(new VerifyCommand(
                cmd.cardNo(), null, 0, null, cmd.merchantId(), VerifyTypes.TYPE_SUPPLEMENT, cmd.verifyTime(),
                cmd.requestId(), Ips.current(), reason));

        Map<String, Object> after = new LinkedHashMap<>();
        after.put("cardNoTail", Yq.Masks.tail(cmd.cardNo().trim().toUpperCase(), 4));
        after.put("merchantId", cmd.merchantId());
        after.put("verifyTime", cmd.verifyTime().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")));
        after.put("reason", cmd.reason().trim());
        after.put("crossMonth", crossMonth);
        auditLog.log("supplement", "verify_record", result.recordId(), null, after, "后台补录核销");
        return new SupplementResult(result.recordId(), settleMonth, crossMonth);
    }

    private boolean statementExists(long merchantId, String settleMonth) {
        Long n = jdbc.queryForObject("SELECT COUNT(*) FROM t_settle_statement WHERE merchant_id = ? AND settle_month = ?",
                Long.class, merchantId, settleMonth);
        return n != null && n > 0;
    }
}

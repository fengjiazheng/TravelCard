package cn.yqcard.settle.service;

import cn.yqcard.common.BizException;
import cn.yqcard.common.ErrorCode;
import cn.yqcard.common.PageResult;
import cn.yqcard.common.Yq;
import cn.yqcard.platform.audit.AuditLogService;
import cn.yqcard.settle.SettleConsts;
import cn.yqcard.settle.dto.SettleObjectionRequest;
import cn.yqcard.settle.entity.SettleItemEntity;
import cn.yqcard.settle.entity.SettleStatementEntity;
import cn.yqcard.settle.mapper.SettleStatementMapper;
import cn.yqcard.settle.vo.SettleItemVo;
import cn.yqcard.settle.vo.SettleStatementVo;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 景区端结算对账（文档 4.2 V7，接口 #31~#36）。只看本商户；草稿单景区端不可见（封顶核减未经财务确认不能发给景区）。
 */
@Service
public class SettleScenicService {

    private static final int REASON_MIN = 5;
    private static final int REASON_MAX = 200;

    private final SettleStatementMapper statementMapper;
    private final SettleStatementService statements;
    private final AuditLogService auditLog;
    private final SettleNotifyService notifier;

    public SettleScenicService(SettleStatementMapper statementMapper, SettleStatementService statements,
                               AuditLogService auditLog, SettleNotifyService notifier) {
        this.statementMapper = statementMapper;
        this.statements = statements;
        this.auditLog = auditLog;
        this.notifier = notifier;
    }

    /** #31 本商户的结算单列表（不含草稿），按月份倒序。 */
    public List<SettleStatementVo> list(long merchantId) {
        return statementMapper.selectList(new LambdaQueryWrapper<SettleStatementEntity>()
                        .eq(SettleStatementEntity::getMerchantId, merchantId)
                        .ne(SettleStatementEntity::getStatus, SettleConsts.STATUS_DRAFT)
                        .orderByDesc(SettleStatementEntity::getSettleMonth))
                .stream().map(st -> statements.toVo(st, null)).toList();
    }

    /** #32 结算单详情（全部字段 + 已撤销笔数）。 */
    public SettleStatementVo detail(long merchantId, long id) {
        SettleStatementEntity st = requireVisible(merchantId, id);
        return statements.toVo(st, statements.cancelledCount(st));
    }

    /** #33 明细分页，可按 itemType 过滤。 */
    public PageResult<SettleItemVo> items(long merchantId, long id, Integer itemType, Long pageNo, Long pageSize) {
        requireVisible(merchantId, id);
        PageResult<SettleItemEntity> page = statements.pageItems(id, itemType, pageNo, pageSize);
        return new PageResult<>(statements.toItemVos(page.list()), page.total(), page.pageNo(), page.pageSize());
    }

    /** #35 景区确认结算单（待确认 → 已确认，confirm_type=1）。 */
    @Transactional
    public SettleStatementVo confirm(long merchantId, long id, String requestId) {
        SettleStatementService.requireRequestId(requestId);
        SettleStatementEntity st = requireVisible(merchantId, id);
        SettleStatementService.requirePending(st);
        Map<String, Object> before = SettleStatementService.snapshot(st);
        int updated = statementMapper.update(null, new LambdaUpdateWrapper<SettleStatementEntity>()
                .eq(SettleStatementEntity::getId, id)
                .eq(SettleStatementEntity::getStatus, SettleConsts.STATUS_PENDING)
                .set(SettleStatementEntity::getStatus, SettleConsts.STATUS_CONFIRMED)
                .set(SettleStatementEntity::getConfirmType, SettleConsts.CONFIRM_ACTIVE)
                .set(SettleStatementEntity::getConfirmTime, Yq.now().withNano(0)));
        if (updated == 0) {
            throw new BizException(ErrorCode.STATE_NOT_ALLOWED, "结算单状态已变化，请刷新后重试");
        }
        SettleStatementEntity saved = statements.require(id);
        Map<String, Object> after = new LinkedHashMap<>();
        after.put("status", saved.getStatus());
        after.put("confirmType", saved.getConfirmType());
        after.put("confirmTime", saved.getConfirmTime());
        auditLog.log(SettleConsts.ACTION_CONFIRM, SettleConsts.TARGET_STATEMENT, id, before, after,
                "景区确认结算单 " + saved.getSettleMonth() + "，应结 " + amount(saved));
        return statements.toVo(saved, statements.cancelledCount(saved));
    }

    /** #36 提异议（待确认 → 有异议），记录原因与核销记录 id，通知运营复核。 */
    @Transactional
    public SettleStatementVo objection(long merchantId, long id, SettleObjectionRequest req) {
        SettleStatementService.requireRequestId(req.requestId());
        SettleStatementEntity st = requireVisible(merchantId, id);
        SettleStatementService.requirePending(st);
        List<Long> recordIds = req.recordIds() == null ? List.of()
                : req.recordIds().stream().filter(recordId -> recordId != null).distinct().toList();
        if (recordIds.isEmpty()) {
            throw BizException.param("recordIds 必填（至少 1 条）");
        }
        String reason = req.reason() == null ? "" : req.reason().trim();
        if (reason.length() < REASON_MIN || reason.length() > REASON_MAX) {
            throw BizException.param("异议原因须为 " + REASON_MIN + "~" + REASON_MAX + " 字");
        }
        long inStatement = statements.countRecordIdsInStatement(id, recordIds);
        if (inStatement != recordIds.size()) {
            throw BizException.param("存在不属于本结算单的核销记录");
        }
        Map<String, Object> before = SettleStatementService.snapshot(st);
        int updated = statementMapper.update(null, new LambdaUpdateWrapper<SettleStatementEntity>()
                .eq(SettleStatementEntity::getId, id)
                .eq(SettleStatementEntity::getStatus, SettleConsts.STATUS_PENDING)
                .set(SettleStatementEntity::getStatus, SettleConsts.STATUS_OBJECTION)
                .set(SettleStatementEntity::getObjectionReason, reason)
                .set(SettleStatementEntity::getObjectionTime, Yq.now().withNano(0))
                .set(SettleStatementEntity::getObjectionRecordIds, statements.toJson(recordIds)));
        if (updated == 0) {
            throw new BizException(ErrorCode.STATE_NOT_ALLOWED, "结算单状态已变化，请刷新后重试");
        }
        SettleStatementEntity saved = statements.require(id);
        Map<String, Object> after = new LinkedHashMap<>();
        after.put("status", saved.getStatus());
        after.put("objectionReason", reason);
        after.put("objectionRecordIds", recordIds);
        auditLog.log(SettleConsts.ACTION_OBJECTION, SettleConsts.TARGET_STATEMENT, id, before, after,
                "景区提异议：" + saved.getSettleMonth() + "，涉及 " + recordIds.size() + " 条记录");
        notifier.objectionRaised(saved, reason);
        return statements.toVo(saved, statements.cancelledCount(saved));
    }

    /** 本商户可见的结算单：不是本商户的、或仍是草稿的，一律 2002（景区端看不到未发出的单）。 */
    private SettleStatementEntity requireVisible(long merchantId, long id) {
        SettleStatementEntity st = statements.require(id);
        if (st.getMerchantId() != merchantId || st.getStatus() == SettleConsts.STATUS_DRAFT) {
            throw new BizException(ErrorCode.FORBIDDEN, "结算单不存在或尚未发出");
        }
        return st;
    }

    private static String amount(SettleStatementEntity st) {
        return st.getPayableAmount() == null ? "" : st.getPayableAmount().toPlainString();
    }
}

package cn.yqcard.card.admin;

import cn.yqcard.card.CardStatus;
import cn.yqcard.card.entity.CardHolderEntity;
import cn.yqcard.card.mapper.CardHolderMapper;
import cn.yqcard.card.vo.CardVos.AbnormalHolderCardVo;
import cn.yqcard.card.vo.CardVos.AbnormalHolderVo;
import cn.yqcard.card.vo.CardVos.DeleteCompleteVo;
import cn.yqcard.common.BizException;
import cn.yqcard.common.PageQuery;
import cn.yqcard.common.PageResult;
import cn.yqcard.common.Yq;
import cn.yqcard.platform.audit.AuditLogService;
import cn.yqcard.platform.crypto.CryptoService;
import cn.yqcard.platform.notify.NotifyService;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 后台「异常实名」（第五轮契约 A）：已撤回授权（auth_status = 0）或删除申请中（delete_status = 1）的持卡人。
 *
 * <ul>
 *   <li>A1 列表：只读 t_card_holder / t_card，全部脱敏，按 update_time 倒序；</li>
 *   <li>A2 办结删除：先发短信通知，再把实名信息匿名化（delete_status = 2），最后写审计。卡不动：
 *       核销侧按 delete_status ∈ {1, 2} 拦截 3014。撤回授权的行运营只看不改。</li>
 * </ul>
 */
@Service
public class AbnormalHolderService {
    /** kind：撤回授权（未同时处于删除申请中）。 */
    public static final int KIND_REVOKED = 1;
    /** kind：删除申请中（同时撤回了授权也算这类）。 */
    public static final int KIND_DELETE_APPLY = 2;
    /** 办结短信场景（t_notify_log.scene）。 */
    public static final String SCENE_DELETE_DONE = "privacy_delete_done";
    /** 办结短信文案。 */
    static final String DELETE_DONE_SMS = "您的个人信息删除申请已处理完成";
    /** 匿名化后的姓名（加密存储）；证件 / 手机号的前后 4 位占位。 */
    static final String ANONYMOUS_NAME = "已注销";
    static final String MASK = "****";

    private static final Logger log = LoggerFactory.getLogger(AbnormalHolderService.class);

    private final JdbcTemplate jdbc;
    private final CardHolderMapper holderMapper;
    private final CryptoService crypto;
    private final NotifyService notifyService;
    private final AuditLogService auditLog;

    public AbnormalHolderService(JdbcTemplate jdbc, CardHolderMapper holderMapper, CryptoService crypto,
                                 NotifyService notifyService, AuditLogService auditLog) {
        this.jdbc = jdbc;
        this.holderMapper = holderMapper;
        this.crypto = crypto;
        this.notifyService = notifyService;
        this.auditLog = auditLog;
    }

    // ---------- A1 列表 ----------

    /** kind 为 null 看全部；1 只看撤回授权；2 只看删除申请。 */
    public PageResult<AbnormalHolderVo> page(Integer kind, Long pageNo, Long pageSize) {
        String from = " FROM t_card_holder h WHERE " + condition(kind);
        PageQuery query = PageQuery.of(pageNo, pageSize);
        Long total = jdbc.queryForObject("SELECT COUNT(*)" + from, Long.class);
        if (total == null || total == 0) {
            return PageResult.empty(query.pageNo(), query.pageSize());
        }
        List<Map<String, Object>> rows = jdbc.queryForList("SELECT h.id, h.real_name, h.id_card_head, h.id_card_tail, "
                + "h.mobile, h.holder_type, h.verify_status, h.auth_status, h.delete_status, h.update_time" + from
                + " ORDER BY h.update_time DESC, h.id DESC LIMIT ? OFFSET ?", query.pageSize(), query.offset());
        List<AbnormalHolderVo> list = rows.stream().map(this::toVo).toList();
        return new PageResult<>(list, total, query.pageNo(), query.pageSize());
    }

    private static String condition(Integer kind) {
        if (kind == null) {
            return "h.auth_status = 0 OR h.delete_status = 1";
        }
        // 同时撤回授权又在删除申请中的行，kind 记为「删除申请」，只在 kind=2 里出现
        return switch (kind) {
            case KIND_REVOKED -> "h.auth_status = 0 AND h.delete_status <> 1";
            case KIND_DELETE_APPLY -> "h.delete_status = 1";
            default -> throw BizException.param("kind 只能是 1（撤回授权）或 2（删除申请）");
        };
    }

    private AbnormalHolderVo toVo(Map<String, Object> r) {
        long holderId = ((Number) r.get("id")).longValue();
        int deleteStatus = ((Number) r.get("delete_status")).intValue();
        int authStatus = ((Number) r.get("auth_status")).intValue();
        int holderType = ((Number) r.get("holder_type")).intValue();
        int verifyStatus = ((Number) r.get("verify_status")).intValue();
        int kind = deleteStatus == CardStatus.DELETE_APPLYING ? KIND_DELETE_APPLY : KIND_REVOKED;
        List<AbnormalHolderCardVo> cards = new ArrayList<>();
        for (Map<String, Object> c : jdbc.queryForList("SELECT id, card_no, status FROM t_card WHERE holder_id = ? "
                + "ORDER BY id", holderId)) {
            int status = ((Number) c.get("status")).intValue();
            cards.add(new AbnormalHolderCardVo(((Number) c.get("id")).longValue(),
                    Yq.Masks.tail((String) c.get("card_no"), 4), status, CardStatus.statusName(status, verifyStatus)));
        }
        return new AbnormalHolderVo(holderId, Yq.Masks.name(crypto.decrypt((String) r.get("real_name"))),
                Yq.Masks.idCard((String) r.get("id_card_head"), (String) r.get("id_card_tail")),
                Yq.Masks.mobile(crypto.decrypt((String) r.get("mobile"))), kind, kindName(kind),
                authStatus == CardStatus.AUTH_REVOKED, holderType, holderTypeName(holderType),
                dateTime(r.get("update_time")), cards);
    }

    static String kindName(int kind) {
        return kind == KIND_DELETE_APPLY ? "删除申请" : "撤回授权";
    }

    static String holderTypeName(int holderType) {
        return switch (holderType) {
            case CardStatus.HOLDER_STUDENT -> "学生";
            case CardStatus.HOLDER_CHILD -> "儿童";
            default -> "成人";
        };
    }

    // ---------- A2 办结删除（匿名化） ----------

    /**
     * 该持卡人须处于删除申请中（delete_status = 1），否则 1001。顺序：短信通知 → 匿名化 → 审计。
     * 行锁保证两个运营同时点时，第二个在锁释放后看到 delete_status = 2 而得到 1001。
     */
    @Transactional
    public DeleteCompleteVo deleteComplete(long holderId, String remark) {
        CardHolderEntity holder = holderMapper.selectOne(new LambdaQueryWrapper<CardHolderEntity>()
                .eq(CardHolderEntity::getId, holderId).last("FOR UPDATE"));
        if (holder == null) {
            throw BizException.param("持卡人不存在");
        }
        if (holder.getDeleteStatus() == null || holder.getDeleteStatus() != CardStatus.DELETE_APPLYING) {
            throw BizException.param("这位持卡人没有待处理的删除申请");
        }
        Map<String, Object> before = auditBefore(holder);
        // 1. 先通知：办完就查不到手机号了。短信是 mock（只写日志表），失败不回滚匿名化
        try {
            notifyService.sms(SCENE_DELETE_DONE, holder.getMobileTail(), DELETE_DONE_SMS, "card_holder",
                    String.valueOf(holderId));
        } catch (RuntimeException e) {
            log.warn("办结删除的短信通知失败 holderId={} {}", holderId, e.toString());
        }
        // 2. 匿名化：姓名 / 证件 / 手机号的密文换成占位值，检索列换成 ****；
        //    id_card_hash 唯一且非空，换成不可能与真人摘要相同的值，之后同一证件再实名会新建实名行
        String idCardHash = crypto.sha256Hex("deleted:" + holderId + ":" + UUID.randomUUID());
        holderMapper.update(null, new LambdaUpdateWrapper<CardHolderEntity>()
                .eq(CardHolderEntity::getId, holderId)
                .eq(CardHolderEntity::getDeleteStatus, CardStatus.DELETE_APPLYING)
                .set(CardHolderEntity::getRealName, crypto.encrypt(ANONYMOUS_NAME))
                .set(CardHolderEntity::getIdCardEnc, crypto.encrypt(""))
                .set(CardHolderEntity::getIdCardHash, idCardHash)
                .set(CardHolderEntity::getIdCardHead, MASK)
                .set(CardHolderEntity::getIdCardTail, MASK)
                .set(CardHolderEntity::getMobile, crypto.encrypt(""))
                .set(CardHolderEntity::getMobileTail, MASK)
                .set(CardHolderEntity::getVerifyImg, null)
                .set(CardHolderEntity::getOpenid, null)
                .set(CardHolderEntity::getDeleteStatus, CardStatus.DELETE_DONE)
                .set(CardHolderEntity::getUpdateTime, Yq.now()));
        // 3. 审计：before 只有脱敏字段和卡号后 4 位
        auditLog.log(SCENE_DELETE_DONE, "card_holder", holderId, before, Map.of("deleteStatus", CardStatus.DELETE_DONE),
                "办结删除：实名信息已匿名化" + (remark == null || remark.isBlank() ? "" : "；备注：" + remark.trim()));
        return new DeleteCompleteVo(true, holderId);
    }

    /** 审计快照：脱敏姓名 / 证件 / 手机号、授权与删除状态、卡号后 4 位。不含任何明文。 */
    private Map<String, Object> auditBefore(CardHolderEntity holder) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("realNameMask", Yq.Masks.name(crypto.decrypt(holder.getRealName())));
        m.put("idCardMask", Yq.Masks.idCard(holder.getIdCardHead(), holder.getIdCardTail()));
        m.put("mobileMask", Yq.Masks.mobile(crypto.decrypt(holder.getMobile())));
        m.put("holderType", holder.getHolderType());
        m.put("authStatus", holder.getAuthStatus());
        m.put("deleteStatus", holder.getDeleteStatus());
        List<Map<String, Object>> cards = new ArrayList<>();
        for (Map<String, Object> c : jdbc.queryForList("SELECT id, card_no, status FROM t_card WHERE holder_id = ? "
                + "ORDER BY id", holder.getId())) {
            cards.add(Map.of("cardId", ((Number) c.get("id")).longValue(),
                    "cardNoTail", Yq.Masks.tail((String) c.get("card_no"), 4),
                    "status", ((Number) c.get("status")).intValue()));
        }
        m.put("cards", cards);
        return m;
    }

    private static LocalDateTime dateTime(Object v) {
        if (v == null) {
            return null;
        }
        if (v instanceof java.sql.Timestamp t) {
            return t.toLocalDateTime();
        }
        if (v instanceof LocalDateTime t) {
            return t;
        }
        return LocalDateTime.parse(v.toString().replace(' ', 'T'));
    }
}

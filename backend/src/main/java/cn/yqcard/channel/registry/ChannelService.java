package cn.yqcard.channel.registry;

import cn.yqcard.channel.ChannelStatus;
import cn.yqcard.channel.registry.dto.CreateChannelCmd;
import cn.yqcard.channel.registry.dto.UpdateChannelCmd;
import cn.yqcard.channel.registry.vo.ChannelItemVo;
import cn.yqcard.common.BizException;
import cn.yqcard.common.PageQuery;
import cn.yqcard.common.PageResult;
import cn.yqcard.common.Yq;
import cn.yqcard.framework.config.YqProperties;
import cn.yqcard.framework.spi.SpiModels.ChannelBrief;
import cn.yqcard.platform.audit.AuditLogService;
import cn.yqcard.platform.crypto.CryptoService;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import jakarta.servlet.http.HttpServletRequest;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.StringJoiner;

/**
 * 工会单位建档、编辑、检索（后台 B10 / 工会登录 / 跨模块 SPI 共用）。
 *
 * <p>手机号唯一：按后 4 位检索后解密比对；邀请码 = YQGH + 序号，撞唯一键时序号 +1 重试。
 */
@Slf4j
@Service
public class ChannelService {
    private static final int NAME_MAX = 64;
    private static final int CONTACT_NAME_MAX = 32;
    private static final int REMARK_MAX = 255;

    private final ChannelMapper mapper;
    private final CryptoService crypto;
    private final JdbcTemplate jdbc;
    private final AuditLogService auditLog;
    private final YqProperties properties;

    public ChannelService(ChannelMapper mapper, CryptoService crypto, JdbcTemplate jdbc, AuditLogService auditLog,
                          YqProperties properties) {
        this.mapper = mapper;
        this.crypto = crypto;
        this.jdbc = jdbc;
        this.auditLog = auditLog;
        this.properties = properties;
    }

    // ---------- 查询 ----------

    /** 不存在抛 1001「工会单位不存在」。 */
    public ChannelEntity getById(long id) {
        return findById(id).orElseThrow(() -> BizException.param("工会单位不存在"));
    }

    public Optional<ChannelEntity> findById(long id) {
        return Optional.ofNullable(mapper.selectById(id));
    }

    public Optional<ChannelEntity> findByInviteCode(String inviteCode) {
        if (inviteCode == null || inviteCode.isBlank()) {
            return Optional.empty();
        }
        return Optional.ofNullable(mapper.selectOne(new LambdaQueryWrapper<ChannelEntity>()
                .eq(ChannelEntity::getInviteCode, inviteCode.trim())));
    }

    /** 按后 4 位检索 + 解密比对（手机号没有可检索的摘要列）。 */
    public Optional<ChannelEntity> findByMobile(String mobile) {
        if (mobile == null || mobile.isBlank()) {
            return Optional.empty();
        }
        List<ChannelEntity> candidates = mapper.selectList(new LambdaQueryWrapper<ChannelEntity>()
                .eq(ChannelEntity::getContactMobileTail, Yq.Masks.tail(mobile, 4)));
        return candidates.stream().filter(e -> mobile.equals(crypto.decrypt(e.getContactMobile()))).findFirst();
    }

    /** 给其他模块的概要：手机号只给脱敏形式。 */
    public ChannelBrief toBrief(ChannelEntity e) {
        return new ChannelBrief(e.getId(), e.getChannelName(), unitType(e), e.getContactName(),
                maskMobile(e), e.getInviteCode(), status(e));
    }

    /** 脱敏手机号（138 **** 5678）。 */
    public String maskMobile(ChannelEntity e) {
        return Yq.Masks.mobile(crypto.decrypt(e.getContactMobile()));
    }

    public boolean isEnabled(ChannelEntity e) {
        return status(e) == ChannelStatus.CHANNEL_ENABLED;
    }

    /**
     * 工会 H5 入口链接：{配置的入口}/gh/{邀请码}。
     * 配置了 {@code yq.channel.entry-base} 时用它（开发环境工会 H5 与后端不同源）；否则按当前请求的
     * scheme://host（尊重反向代理头）拼；无请求上下文时为相对路径。
     */
    public String entryUrl(String inviteCode) {
        String base = properties.getChannel().getEntryBase();
        if (base != null && !base.isBlank()) {
            return base.trim().replaceAll("/+$", "") + ChannelStatus.ENTRY_PATH + inviteCode;
        }
        return requestBase() + ChannelStatus.ENTRY_PATH + inviteCode;
    }

    // ---------- 建档 / 编辑 ----------

    @Transactional
    public ChannelEntity create(CreateChannelCmd cmd) {
        String channelName = requireText(cmd.channelName(), "单位名称必填", NAME_MAX, "单位名称");
        String contactName = requireText(cmd.contactName(), "经办人姓名必填", CONTACT_NAME_MAX, "经办人姓名");
        String mobile = cmd.contactMobile() == null ? "" : cmd.contactMobile().trim();
        if (!Yq.IdCards.isValidMobile(mobile)) {
            throw BizException.param("手机号格式错误");
        }
        if (findByMobile(mobile).isPresent()) {
            throw BizException.param("该手机号已建档");
        }
        int unitType = cmd.unitType() == null ? ChannelStatus.UNIT_TYPE_UNION : cmd.unitType();
        if (unitType < ChannelStatus.UNIT_TYPE_UNION || unitType > ChannelStatus.UNIT_TYPE_COMMUNITY) {
            throw BizException.param("单位类型只能是 1 工会 / 2 企业 / 3 学校 / 4 社区");
        }
        String remark = optionalText(cmd.remark(), REMARK_MAX, "备注");

        ChannelEntity e = new ChannelEntity();
        e.setChannelName(channelName);
        e.setContactName(contactName);
        e.setContactMobile(crypto.encrypt(mobile));
        e.setContactMobileTail(Yq.Masks.tail(mobile, 4));
        e.setUnitType(unitType);
        e.setStatus(ChannelStatus.CHANNEL_ENABLED);
        e.setRemark(remark);
        insertWithInviteCode(e);

        Map<String, Object> after = snapshot(e);
        // 审计里只有脱敏手机号
        auditLog.log("channel_create", "channel", e.getId(), null, after, "工会建档：" + e.getChannelName());
        log.info("工会建档 id={} inviteCode={}", e.getId(), e.getInviteCode());
        return e;
    }

    @Transactional
    public ChannelEntity update(long id, UpdateChannelCmd cmd) {
        ChannelEntity e = getById(id);
        Map<String, Object> before = snapshot(e);

        if (cmd.channelName() != null) {
            e.setChannelName(requireText(cmd.channelName(), "单位名称不能为空", NAME_MAX, "单位名称"));
        }
        if (cmd.contactName() != null) {
            e.setContactName(requireText(cmd.contactName(), "经办人姓名不能为空", CONTACT_NAME_MAX, "经办人姓名"));
        }
        if (cmd.contactMobile() != null) {
            String mobile = cmd.contactMobile().trim();
            if (!Yq.IdCards.isValidMobile(mobile)) {
                throw BizException.param("手机号格式错误");
            }
            Optional<ChannelEntity> taken = findByMobile(mobile);
            if (taken.isPresent() && !taken.get().getId().equals(e.getId())) {
                throw BizException.param("该手机号已建档");
            }
            e.setContactMobile(crypto.encrypt(mobile));
            e.setContactMobileTail(Yq.Masks.tail(mobile, 4));
        }
        if (cmd.unitType() != null) {
            if (cmd.unitType() < ChannelStatus.UNIT_TYPE_UNION || cmd.unitType() > ChannelStatus.UNIT_TYPE_COMMUNITY) {
                throw BizException.param("单位类型只能是 1 工会 / 2 企业 / 3 学校 / 4 社区");
            }
            e.setUnitType(cmd.unitType());
        }
        if (cmd.status() != null) {
            if (cmd.status() != ChannelStatus.CHANNEL_ENABLED && cmd.status() != ChannelStatus.CHANNEL_DISABLED) {
                throw BizException.param("状态只能是 1 启用 / 0 停用");
            }
            e.setStatus(cmd.status());
        }
        if (cmd.remark() != null) {
            e.setRemark(optionalText(cmd.remark(), REMARK_MAX, "备注"));
        }
        mapper.updateById(e);

        auditLog.log("channel_update", "channel", id, before, snapshot(e), "编辑工会单位：" + e.getChannelName());
        return e;
    }

    // ---------- 列表 ----------

    /** 后台工会单位列表（#85）：按 id 倒序，orderCount = 该单位的团购单数。 */
    public PageResult<ChannelItemVo> page(Integer status, Long pageNo, Long pageSize) {
        Page<ChannelEntity> page = mapper.selectPage(PageQuery.of(pageNo, pageSize).toPage(),
                new LambdaQueryWrapper<ChannelEntity>()
                        .eq(status != null, ChannelEntity::getStatus, status)
                        .orderByDesc(ChannelEntity::getId));
        List<ChannelEntity> records = page.getRecords();
        Map<Long, Long> orderCounts = orderCounts(records.stream().map(ChannelEntity::getId).toList());
        List<ChannelItemVo> list = records.stream()
                .map(e -> new ChannelItemVo(e.getId(), e.getChannelName(), unitType(e), e.getContactName(),
                        maskMobile(e), e.getInviteCode(), entryUrl(e.getInviteCode()), status(e),
                        orderCounts.getOrDefault(e.getId(), 0L)))
                .toList();
        return new PageResult<>(list, page.getTotal(), page.getCurrent(), page.getSize());
    }

    private Map<Long, Long> orderCounts(List<Long> channelIds) {
        if (channelIds.isEmpty()) {
            return Map.of();
        }
        StringJoiner placeholders = new StringJoiner(",");
        channelIds.forEach(ignored -> placeholders.add("?"));
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT channel_id, COUNT(*) AS cnt FROM t_channel_order WHERE channel_id IN ("
                        + placeholders + ") GROUP BY channel_id", channelIds.toArray());
        Map<Long, Long> result = new LinkedHashMap<>();
        for (Map<String, Object> row : rows) {
            result.put(((Number) row.get("channel_id")).longValue(), ((Number) row.get("cnt")).longValue());
        }
        return result;
    }

    // ---------- 内部 ----------

    /** 插入；邀请码撞唯一键（并发建档）时序号 +1 重试一次。 */
    private void insertWithInviteCode(ChannelEntity e) {
        int seq = nextInviteSeq();
        e.setInviteCode(formatInviteCode(seq));
        try {
            mapper.insert(e);
        } catch (DuplicateKeyException first) {
            log.warn("邀请码 {} 撞唯一键，序号 +1 重试", e.getInviteCode());
            e.setInviteCode(formatInviteCode(seq + 1));
            mapper.insert(e);
        }
    }

    /** 当前最大邀请码序号 + 1（按长度再按字典序排，避免 YQGH999 与 YQGH1000 的字典序问题）。 */
    private int nextInviteSeq() {
        ChannelEntity last = mapper.selectOne(new LambdaQueryWrapper<ChannelEntity>()
                .likeRight(ChannelEntity::getInviteCode, ChannelStatus.INVITE_CODE_PREFIX)
                .last("ORDER BY LENGTH(invite_code) DESC, invite_code DESC LIMIT 1"));
        if (last == null) {
            return 1;
        }
        try {
            return Integer.parseInt(last.getInviteCode().substring(ChannelStatus.INVITE_CODE_PREFIX.length())) + 1;
        } catch (NumberFormatException e) {
            return 1;
        }
    }

    /** YQGH + 至少 3 位序号（≥ 1000 自然变 4 位，总长 ≤ 16）。 */
    private static String formatInviteCode(int seq) {
        return ChannelStatus.INVITE_CODE_PREFIX + String.format("%03d", seq);
    }

    /** 审计快照：只有非敏感字段 + 脱敏手机号。 */
    private Map<String, Object> snapshot(ChannelEntity e) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("channelName", e.getChannelName());
        m.put("unitType", unitType(e));
        m.put("contactName", e.getContactName());
        m.put("contactMobileMask", maskMobile(e));
        m.put("inviteCode", e.getInviteCode());
        m.put("status", status(e));
        m.put("remark", e.getRemark());
        return m;
    }

    private static String requireText(String value, String blankMessage, int max, String label) {
        if (value == null || value.isBlank()) {
            throw BizException.param(blankMessage);
        }
        String v = value.trim();
        if (v.length() > max) {
            throw BizException.param(label + "不能超过 " + max + " 个字符");
        }
        return v;
    }

    private static String optionalText(String value, int max, String label) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String v = value.trim();
        if (v.length() > max) {
            throw BizException.param(label + "不能超过 " + max + " 个字符");
        }
        return v;
    }

    private static int unitType(ChannelEntity e) {
        return e.getUnitType() == null ? ChannelStatus.UNIT_TYPE_UNION : e.getUnitType();
    }

    private static int status(ChannelEntity e) {
        return e.getStatus() == null ? ChannelStatus.CHANNEL_DISABLED : e.getStatus();
    }

    /** 当前请求的 scheme://host；没有请求上下文（定时任务、内部调用）时返回空串。 */
    private static String requestBase() {
        if (!(RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attrs)) {
            return "";
        }
        HttpServletRequest request = attrs.getRequest();
        String scheme = firstHeader(request, "X-Forwarded-Proto");
        if (scheme == null) {
            scheme = request.getScheme();
        }
        String host = firstHeader(request, "X-Forwarded-Host");
        if (host == null) {
            int port = request.getServerPort();
            boolean defaultPort = ("http".equalsIgnoreCase(scheme) && port == 80)
                    || ("https".equalsIgnoreCase(scheme) && port == 443);
            host = request.getServerName() + (defaultPort ? "" : ":" + port);
        }
        return scheme + "://" + host;
    }

    private static String firstHeader(HttpServletRequest request, String name) {
        String value = request.getHeader(name);
        if (value == null || value.isBlank()) {
            return null;
        }
        return value.split(",")[0].trim();
    }
}

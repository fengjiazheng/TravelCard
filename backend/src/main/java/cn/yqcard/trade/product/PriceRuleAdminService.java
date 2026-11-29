package cn.yqcard.trade.product;

import cn.yqcard.common.BizException;
import cn.yqcard.common.ErrorCode;
import cn.yqcard.framework.security.AuthContext;
import cn.yqcard.platform.admin.AdminUserEntity;
import cn.yqcard.platform.admin.AdminUserService;
import cn.yqcard.platform.audit.AuditLogService;
import cn.yqcard.trade.TradeTypes;
import cn.yqcard.trade.product.dto.ProductDtos.SavePriceRuleReq;
import cn.yqcard.trade.product.vo.ProductVos.AdminPriceRuleVo;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 后台价格规则（#54 列表、#55 新增 / 编辑）。 */
@Service
public class PriceRuleAdminService {
    private static final BigDecimal PRICE_MIN = new BigDecimal("0.01");
    private static final BigDecimal PRICE_MAX = new BigDecimal("9999.00");

    private final PriceRuleMapper ruleMapper;
    private final ProductAdminService productService;
    private final AdminUserService adminUserService;
    private final AuditLogService auditLog;
    private final PasswordEncoder passwordEncoder = new BCryptPasswordEncoder();

    public PriceRuleAdminService(PriceRuleMapper ruleMapper, ProductAdminService productService,
                                 AdminUserService adminUserService, AuditLogService auditLog) {
        this.ruleMapper = ruleMapper;
        this.productService = productService;
        this.adminUserService = adminUserService;
        this.auditLog = auditLog;
    }

    /** #54 不限 status；productId 可选。 */
    public List<AdminPriceRuleVo> list(Long productId) {
        return ruleMapper.selectList(new LambdaQueryWrapper<PriceRuleEntity>()
                        .eq(productId != null, PriceRuleEntity::getProductId, productId)
                        .orderByAsc(PriceRuleEntity::getProductId)
                        .orderByAsc(PriceRuleEntity::getChannelType)
                        .orderByAsc(PriceRuleEntity::getMinQty)
                        .orderByAsc(PriceRuleEntity::getId))
                .stream().map(PriceRuleAdminService::toVo).toList();
    }

    /** #55：id 有值为编辑、无值为新增。 */
    @Transactional
    public void save(SavePriceRuleReq req) {
        if (req.productId() == null) {
            throw BizException.param("productId 必填");
        }
        productService.require(req.productId());
        int channelType = req.channelType() == null ? 0 : req.channelType();
        if (channelType < TradeTypes.CHANNEL_UNION || channelType > TradeTypes.CHANNEL_STUDENT) {
            throw BizException.param("channelType 只能是 1 工会 / 2 市民 / 3 学生");
        }
        BigDecimal price = req.price();
        if (price == null || price.compareTo(PRICE_MIN) < 0 || price.compareTo(PRICE_MAX) > 0) {
            throw BizException.param("price 须在 0.01~9999.00 之间");
        }
        int minQty = req.minQty() == null ? 1 : req.minQty();
        if (minQty < 1) {
            throw BizException.param("minQty 不能小于 1");
        }
        int maxQty = req.maxQty() == null ? 0 : req.maxQty();
        if (maxQty != 0 && maxQty <= minQty) {
            throw BizException.param("maxQty 须为 0（不限）或大于 minQty");
        }
        int stockLimit = req.stockLimit() == null ? 0 : req.stockLimit();
        if (stockLimit < 0) {
            throw BizException.param("stockLimit 不能小于 0");
        }
        if (req.startTime() != null && req.endTime() != null && !req.endTime().isAfter(req.startTime())) {
            throw BizException.param("生效结束时间须晚于开始时间");
        }
        int status = req.status() == null ? 1 : req.status();
        if (status != 0 && status != 1) {
            throw BizException.param("status 只能是 0（停用）或 1（启用）");
        }

        PriceRuleEntity existing = req.id() == null ? null : require(req.id());
        Long existingId = existing == null ? null : existing.getId();
        List<PriceRuleEntity> siblings = ruleMapper.selectList(new LambdaQueryWrapper<PriceRuleEntity>()
                .eq(PriceRuleEntity::getProductId, req.productId())
                .eq(PriceRuleEntity::getChannelType, channelType)
                .ne(existingId != null, PriceRuleEntity::getId, existingId));
        // 学生规则每个产品只能有一条
        if (channelType == TradeTypes.CHANNEL_STUDENT && !siblings.isEmpty()) {
            throw BizException.param("每个产品只能有一条学生价格规则");
        }
        // 同一产品同一渠道的阶梯区间 [minQty, maxQty==0 ? ∞ : maxQty) 不得重叠
        for (PriceRuleEntity s : siblings) {
            if (overlap(minQty, maxQty, s.getMinQty(), s.getMaxQty())) {
                throw BizException.param("阶梯区间重叠");
            }
        }
        // 修改学生卡限量（新增学生规则且 stockLimit>0，或编辑时 stockLimit 变化）须超管二次确认
        boolean studentStockChange = channelType == TradeTypes.CHANNEL_STUDENT
                && (existing == null ? stockLimit > 0 : stockLimit != nz(existing.getStockLimit()));
        if (studentStockChange) {
            requireSuperConfirm(req.superPassword());
        }

        Map<String, Object> before = existing == null ? null : snapshot(existing);
        Integer stockBefore = existing == null ? null : nz(existing.getStockLimit());
        PriceRuleEntity saved;
        if (existing == null) {
            saved = new PriceRuleEntity();
            saved.setProductId(req.productId());
            saved.setChannelType(channelType);
            saved.setPrice(price.setScale(2, java.math.RoundingMode.HALF_UP));
            saved.setMinQty(minQty);
            saved.setMaxQty(maxQty);
            saved.setStockLimit(stockLimit);
            saved.setSoldCount(0);
            saved.setStartTime(req.startTime());
            saved.setEndTime(req.endTime());
            saved.setStatus(status);
            ruleMapper.insert(saved);
            auditLog.log("price_rule_create", "price_rule", saved.getId(), null, snapshot(saved), "新增价格规则");
        } else {
            // 只 set 入参里的列：编辑不重置 soldCount（售罄规则由运营调大限量后把 status 改回 1 即可重新开卖）
            saved = existing;
            saved.setProductId(req.productId());
            saved.setChannelType(channelType);
            saved.setPrice(price.setScale(2, java.math.RoundingMode.HALF_UP));
            saved.setMinQty(minQty);
            saved.setMaxQty(maxQty);
            saved.setStockLimit(stockLimit);
            saved.setStartTime(req.startTime());
            saved.setEndTime(req.endTime());
            saved.setStatus(status);
            ruleMapper.update(null, new LambdaUpdateWrapper<PriceRuleEntity>()
                    .eq(PriceRuleEntity::getId, saved.getId())
                    .set(PriceRuleEntity::getProductId, saved.getProductId())
                    .set(PriceRuleEntity::getChannelType, channelType)
                    .set(PriceRuleEntity::getPrice, saved.getPrice())
                    .set(PriceRuleEntity::getMinQty, minQty)
                    .set(PriceRuleEntity::getMaxQty, maxQty)
                    .set(PriceRuleEntity::getStockLimit, stockLimit)
                    .set(PriceRuleEntity::getStartTime, req.startTime())
                    .set(PriceRuleEntity::getEndTime, req.endTime())
                    .set(PriceRuleEntity::getStatus, status));
            auditLog.log("price_rule_update", "price_rule", saved.getId(), before, snapshot(saved), "编辑价格规则");
        }
        if (studentStockChange) {
            Map<String, Object> stockAfter = new LinkedHashMap<>();
            stockAfter.put("stockLimit", stockLimit);
            auditLog.log("price_rule_stock_change", "price_rule", saved.getId(),
                    stockBefore == null ? null : Map.of("stockLimit", stockBefore), stockAfter, "修改学生卡限量");
        }
    }

    private PriceRuleEntity require(long id) {
        PriceRuleEntity r = ruleMapper.selectById(id);
        if (r == null) {
            throw BizException.param("价格规则不存在");
        }
        return r;
    }

    /** 超管二次确认：当前账号须为 SUPER_ADMIN，且 superPassword 与该账号密码一致，否则 2002。 */
    private void requireSuperConfirm(String superPassword) {
        String account;
        try {
            account = AuthContext.admin().account();
        } catch (BizException e) {
            throw new BizException(ErrorCode.FORBIDDEN);
        }
        AdminUserEntity admin = adminUserService.find(account);
        if (admin == null || !AdminUserService.ROLE_SUPER_ADMIN.equals(admin.getRoleCode())
                || superPassword == null || superPassword.isBlank()
                || !passwordEncoder.matches(superPassword, admin.getPwdHash())) {
            throw new BizException(ErrorCode.FORBIDDEN, "修改学生卡限量须超级管理员二次确认");
        }
    }

    private static boolean overlap(int minA, int maxA, int minB, int maxB) {
        long endA = maxA == 0 ? Long.MAX_VALUE : maxA;
        long endB = maxB == 0 ? Long.MAX_VALUE : maxB;
        return minA < endB && minB < endA;
    }

    private static int nz(Integer v) {
        return v == null ? 0 : v;
    }

    private static Map<String, Object> snapshot(PriceRuleEntity r) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("productId", r.getProductId());
        m.put("channelType", r.getChannelType());
        m.put("price", r.getPrice());
        m.put("minQty", r.getMinQty());
        m.put("maxQty", r.getMaxQty());
        m.put("stockLimit", r.getStockLimit());
        m.put("startTime", r.getStartTime());
        m.put("endTime", r.getEndTime());
        m.put("status", r.getStatus());
        return m;
    }

    static AdminPriceRuleVo toVo(PriceRuleEntity r) {
        return new AdminPriceRuleVo(r.getId(), r.getProductId(), r.getChannelType(),
                TradeTypes.channelName(r.getChannelType()), r.getPrice(), nz(r.getMinQty()), nz(r.getMaxQty()),
                nz(r.getStockLimit()), nz(r.getSoldCount()), r.getStartTime(), r.getEndTime(), nz(r.getStatus()));
    }
}

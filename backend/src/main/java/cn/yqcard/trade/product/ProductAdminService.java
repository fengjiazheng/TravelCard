package cn.yqcard.trade.product;

import cn.yqcard.common.BizException;
import cn.yqcard.common.PageQuery;
import cn.yqcard.common.PageResult;
import cn.yqcard.platform.audit.AuditLogService;
import cn.yqcard.trade.product.dto.ProductDtos.SaveProductReq;
import cn.yqcard.trade.product.vo.ProductVos.AdminPriceRuleVo;
import cn.yqcard.trade.product.vo.ProductVos.AdminProductVo;
import cn.yqcard.trade.product.vo.ProductVos.ProductCreatedVo;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/** 后台卡产品管理（#51 列表、#52 新增、#53 编辑）。 */
@Service
public class ProductAdminService {
    private static final int DEFAULT_VALID_DAYS = 365;
    private static final int DEFAULT_REALNAME_LIMIT_DAYS = 90;
    /** 新增产品时替身商品行的类型：2 权益卡。 */
    static final int GOODS_TYPE_CARD = 2;

    private final CardProductMapper productMapper;
    private final PriceRuleMapper ruleMapper;
    private final ProductGoodsMapper goodsMapper;
    private final AuditLogService auditLog;

    public ProductAdminService(CardProductMapper productMapper, PriceRuleMapper ruleMapper,
                               ProductGoodsMapper goodsMapper, AuditLogService auditLog) {
        this.productMapper = productMapper;
        this.ruleMapper = ruleMapper;
        this.goodsMapper = goodsMapper;
        this.auditLog = auditLog;
    }

    /** #51 分页列表，prices 含全部规则（含停用）。status 为 null 时不过滤。 */
    public PageResult<AdminProductVo> page(Integer status, Long pageNo, Long pageSize) {
        PageQuery query = PageQuery.of(pageNo, pageSize);
        Page<CardProductEntity> page = productMapper.selectPage(query.toPage(),
                new LambdaQueryWrapper<CardProductEntity>()
                        .eq(status != null, CardProductEntity::getStatus, status)
                        .orderByAsc(CardProductEntity::getSort)
                        .orderByAsc(CardProductEntity::getId));
        List<Long> ids = page.getRecords().stream().map(CardProductEntity::getId).toList();
        Map<Long, List<AdminPriceRuleVo>> rules = ids.isEmpty() ? Map.of() : ruleMapper.selectList(
                        new LambdaQueryWrapper<PriceRuleEntity>()
                                .in(PriceRuleEntity::getProductId, ids)
                                .orderByAsc(PriceRuleEntity::getChannelType)
                                .orderByAsc(PriceRuleEntity::getMinQty)
                                .orderByAsc(PriceRuleEntity::getId))
                .stream()
                .map(PriceRuleAdminService::toVo)
                .collect(Collectors.groupingBy(AdminPriceRuleVo::productId));
        return new PageResult<>(page.getRecords().stream()
                .map(p -> toVo(p, rules.getOrDefault(p.getId(), List.of())))
                .toList(), page.getTotal(), page.getCurrent(), page.getSize());
    }

    public CardProductEntity require(long id) {
        CardProductEntity p = productMapper.selectById(id);
        if (p == null) {
            throw BizException.param("产品不存在");
        }
        return p;
    }

    /** #52 新增：同一事务里先插替身商品行拿到 goodsId，再插产品（上架）。 */
    @Transactional
    public ProductCreatedVo create(SaveProductReq req) {
        String name = requireName(req.productName());
        CardProductEntity p = new CardProductEntity();
        p.setProductName(name);
        p.setValidDays(days(req.validDays(), DEFAULT_VALID_DAYS, "有效期天数"));
        p.setRealnameLimitDays(days(req.realnameLimitDays(), DEFAULT_REALNAME_LIMIT_DAYS, "待实名期限"));
        p.setBenefitDesc(req.benefitDesc());
        p.setUsageRules(req.usageRules());
        p.setRefundRuleText(req.refundRuleText());
        p.setSort(req.sort() == null ? 0 : req.sort());
        p.setStatus(1);

        ProductGoodsEntity goods = new ProductGoodsEntity();
        goods.setProductType(GOODS_TYPE_CARD);
        goods.setName(name);
        goods.setPrice(java.math.BigDecimal.ZERO);
        goods.setStatus(1);
        goodsMapper.insert(goods);
        p.setGoodsId(goods.getId());
        productMapper.insert(p);

        auditLog.log("product_create", "product", p.getId(), null, snapshot(p), "新增卡产品");
        return new ProductCreatedVo(p.getId(), p.getGoodsId());
    }

    /** #53 编辑（含上下架）；入参为 null 的字段保持不变。 */
    @Transactional
    public void update(long id, SaveProductReq req) {
        CardProductEntity p = require(id);
        Map<String, Object> before = snapshot(p);
        if (req.productName() != null && !req.productName().isBlank()) {
            p.setProductName(requireName(req.productName()));
        }
        if (req.validDays() != null) {
            p.setValidDays(days(req.validDays(), DEFAULT_VALID_DAYS, "有效期天数"));
        }
        if (req.realnameLimitDays() != null) {
            p.setRealnameLimitDays(days(req.realnameLimitDays(), DEFAULT_REALNAME_LIMIT_DAYS, "待实名期限"));
        }
        if (req.benefitDesc() != null) {
            p.setBenefitDesc(req.benefitDesc());
        }
        if (req.usageRules() != null) {
            p.setUsageRules(req.usageRules());
        }
        if (req.refundRuleText() != null) {
            p.setRefundRuleText(req.refundRuleText());
        }
        if (req.sort() != null) {
            p.setSort(req.sort());
        }
        if (req.status() != null) {
            if (req.status() != 0 && req.status() != 1) {
                throw BizException.param("status 只能是 0（下架）或 1（上架）");
            }
            p.setStatus(req.status());
        }
        productMapper.updateById(p);
        // 替身商品行同步名称与上下架，保证现有商城侧展示一致
        ProductGoodsEntity goods = new ProductGoodsEntity();
        goods.setId(p.getGoodsId());
        goods.setName(p.getProductName());
        goods.setStatus(p.getStatus());
        goodsMapper.updateById(goods);

        auditLog.log("product_update", "product", id, before, snapshot(p), "编辑卡产品");
    }

    private static String requireName(String name) {
        if (name == null || name.isBlank()) {
            throw BizException.param("productName 必填");
        }
        String trimmed = name.trim();
        if (trimmed.length() > 64) {
            throw BizException.param("productName 不能超过 64 个字符");
        }
        return trimmed;
    }

    private static int days(Integer value, int defaultValue, String label) {
        int v = value == null ? defaultValue : value;
        if (v < 1) {
            throw BizException.param(label + "不能小于 1");
        }
        return v;
    }

    /** 审计快照：只放产品配置字段。 */
    static Map<String, Object> snapshot(CardProductEntity p) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("productName", p.getProductName());
        m.put("validDays", p.getValidDays());
        m.put("realnameLimitDays", p.getRealnameLimitDays());
        m.put("status", p.getStatus());
        m.put("sort", p.getSort());
        return m;
    }

    static AdminProductVo toVo(CardProductEntity p, List<AdminPriceRuleVo> prices) {
        return new AdminProductVo(p.getId(), p.getGoodsId(), p.getProductName(), p.getValidDays(),
                p.getRealnameLimitDays(), p.getBenefitDesc(), p.getUsageRules(), p.getRefundRuleText(),
                p.getStatus() == null ? 0 : p.getStatus(), p.getSort() == null ? 0 : p.getSort(),
                p.getCreateTime(), p.getUpdateTime(), prices);
    }
}

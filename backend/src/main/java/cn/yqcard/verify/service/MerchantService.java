package cn.yqcard.verify.service;

import cn.yqcard.common.BizException;
import cn.yqcard.common.PageQuery;
import cn.yqcard.common.PageResult;
import cn.yqcard.common.Yq;
import cn.yqcard.platform.audit.AuditLogService;
import cn.yqcard.verify.VerifyTypes;
import cn.yqcard.verify.dto.MerchantDtos.BenefitDto;
import cn.yqcard.verify.dto.MerchantDtos.MerchantDto;
import cn.yqcard.verify.entity.BenefitEntity;
import cn.yqcard.verify.entity.MerchantEntity;
import cn.yqcard.verify.mapper.BenefitMapper;
import cn.yqcard.verify.mapper.MerchantMapper;
import cn.yqcard.verify.vo.MerchantVos.BenefitPublicVo;
import cn.yqcard.verify.vo.MerchantVos.BenefitVo;
import cn.yqcard.verify.vo.MerchantVos.MerchantDetailVo;
import cn.yqcard.verify.vo.MerchantVos.MerchantListVo;
import cn.yqcard.verify.vo.MerchantVos.MerchantPublicVo;
import cn.yqcard.verify.vo.MerchantVos.MerchantVo;
import cn.yqcard.verify.vo.MerchantVos.RegionVo;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * 商户（景区）与权益配置（开发文档 4.1 U7 / U8、4.4 B6、7.2.1 #17 #18、7.2.4 #68~#72）。
 *
 * <p>持卡人端的景区接口只返回启用景区与「当前上架卡产品」的权益，**不返回结算单价**；
 * 后台接口写操作全部写审计。读 t_card_product 只用于取「当前上架产品」与校验产品存在（只读，不写）。
 */
@Service
public class MerchantService {
    private static final Pattern EXCLUDE_DATE = Pattern.compile("^\\d{2}-\\d{2}(~\\d{2}-\\d{2})?$");
    private static final int MERCHANT_TYPES = 5;
    private static final BigDecimal LNG_LIMIT = new BigDecimal("180");
    private static final BigDecimal LAT_LIMIT = new BigDecimal("90");

    private final MerchantMapper merchantMapper;
    private final BenefitMapper benefitMapper;
    private final JdbcTemplate jdbc;
    private final AuditLogService auditLog;

    public MerchantService(MerchantMapper merchantMapper, BenefitMapper benefitMapper, JdbcTemplate jdbc,
                           AuditLogService auditLog) {
        this.merchantMapper = merchantMapper;
        this.benefitMapper = benefitMapper;
        this.jdbc = jdbc;
        this.auditLog = auditLog;
    }

    // ---------- 持卡人端（公开，无需登录） ----------

    /** #17 景区列表：只返回启用景区；regions 为全部启用景区按区域分组，不受 keyword / region 影响。 */
    public MerchantListVo listPublic(String keyword, String region, Integer top) {
        if (top != null && top < 1) {
            throw BizException.param("top 须为正整数");
        }
        List<MerchantEntity> enabled = merchantMapper.selectList(new LambdaQueryWrapper<MerchantEntity>()
                .eq(MerchantEntity::getStatus, VerifyTypes.ENABLED)
                .orderByAsc(MerchantEntity::getSort).orderByAsc(MerchantEntity::getId));
        Map<Long, BenefitEntity> benefits = enabledBenefitsByMerchant(currentProduct());

        String kw = keyword == null ? "" : keyword.trim().toLowerCase(Locale.ROOT);
        String rg = region == null ? "" : region.trim();
        List<MerchantPublicVo> list = enabled.stream()
                .filter(m -> kw.isEmpty() || m.getMerchantName().toLowerCase(Locale.ROOT).contains(kw))
                .filter(m -> rg.isEmpty() || rg.equals(m.getRegionName()))
                .map(m -> toPublic(m, benefits.get(m.getId())))
                .limit(top == null ? Long.MAX_VALUE : top)
                .toList();

        Map<String, Long> counts = new LinkedHashMap<>();
        for (MerchantEntity m : enabled) {
            if (m.getRegionName() != null && !m.getRegionName().isBlank()) {
                counts.merge(m.getRegionName().trim(), 1L, Long::sum);
            }
        }
        List<RegionVo> regions = counts.entrySet().stream()
                .sorted(Comparator.comparingLong(Map.Entry<String, Long>::getValue).reversed()
                        .thenComparing(Map.Entry::getKey))
                .map(e -> new RegionVo(e.getKey(), e.getValue()))
                .toList();
        return new MerchantListVo(list, regions);
    }

    /** #18 景区详情：不存在或已停用 → 1001；不返回结算单价。 */
    public MerchantDetailVo detailPublic(long id) {
        MerchantEntity m = merchantMapper.selectById(id);
        if (m == null) {
            throw BizException.param("景区不存在");
        }
        if (m.getStatus() == null || m.getStatus() != VerifyTypes.ENABLED) {
            throw BizException.param("该景区暂未开放权益");
        }
        BenefitEntity b = enabledBenefit(id, currentProduct());
        return new MerchantDetailVo(
                id,
                m.getMerchantName(),
                m.getMerchantName(),
                m.getTier(),
                m.getRegionName(),
                m.getIntro(),
                m.getCoverImgs(),
                splitImgs(m.getCoverImgs()),
                m.getOpenTime(),
                m.getAddress(),
                m.getPhone(),
                dbl(m.getLng()),
                dbl(m.getLat()),
                b == null ? null : toPublicBenefit(b));
    }

    // ---------- 后台：商户 ----------

    /** #68 商户分页，按 sort, id 升序。 */
    public PageResult<MerchantVo> pageAdmin(Long pageNo, Long pageSize, Integer status) {
        LambdaQueryWrapper<MerchantEntity> wrapper = new LambdaQueryWrapper<>();
        if (status != null) {
            wrapper.eq(MerchantEntity::getStatus, status);
        }
        wrapper.orderByAsc(MerchantEntity::getSort).orderByAsc(MerchantEntity::getId);
        Page<MerchantEntity> page = merchantMapper.selectPage(PageQuery.of(pageNo, pageSize).toPage(), wrapper);
        return PageResult.of(page).map(MerchantService::toVo);
    }

    /** #69 新增商户：名称重复（任意状态）→ 1001；档位不合法 → 1001。返回 id。 */
    @Transactional
    public long create(MerchantDto dto) {
        MerchantEntity entity = new MerchantEntity();
        entity.setMerchantName("");
        entity.setMerchantType(VerifyTypes.MERCHANT_SCENIC);
        entity.setTier("B");
        entity.setSort(0);
        entity.setStatus(VerifyTypes.ENABLED);
        apply(entity, dto);
        if (existsByName(entity.getMerchantName(), null)) {
            throw BizException.param("商户名称已存在");
        }
        merchantMapper.insert(entity);
        auditLog.log("merchant_create", "merchant", entity.getId(), null, toVo(entity),
                "新增商户：" + entity.getMerchantName());
        return entity.getId();
    }

    /** #70 编辑商户：入参全部可选（null / 空 = 不改）；改名与其他商户重名 → 1001。 */
    @Transactional
    public void update(long id, MerchantDto dto) {
        MerchantEntity entity = merchantMapper.selectById(id);
        if (entity == null) {
            throw BizException.param("商户不存在");
        }
        MerchantVo before = toVo(entity);
        String oldName = entity.getMerchantName();
        apply(entity, dto);
        if (!oldName.equals(entity.getMerchantName()) && existsByName(entity.getMerchantName(), id)) {
            throw BizException.param("商户名称已存在");
        }
        entity.setUpdateTime(Yq.now());
        merchantMapper.updateById(entity);
        auditLog.log("merchant_update", "merchant", id, before, toVo(entity),
                "编辑商户：" + entity.getMerchantName());
    }

    // ---------- 后台：权益 ----------

    /** #71 权益列表（不分页），按 merchantId, productId 升序；merchantId / productId 可选。 */
    public List<BenefitVo> listBenefits(Long merchantId, Long productId) {
        LambdaQueryWrapper<BenefitEntity> wrapper = new LambdaQueryWrapper<>();
        if (merchantId != null) {
            wrapper.eq(BenefitEntity::getMerchantId, merchantId);
        }
        if (productId != null) {
            wrapper.eq(BenefitEntity::getProductId, productId);
        }
        wrapper.orderByAsc(BenefitEntity::getMerchantId).orderByAsc(BenefitEntity::getProductId);
        Map<Long, String> names = merchantNames();
        return benefitMapper.selectList(wrapper).stream()
                .map(b -> toVo(b, names.get(b.getMerchantId())))
                .toList();
    }

    /**
     * #72 新增 / 编辑权益（id 非空为编辑）。
     * 编辑时 settlePrice 与库里不同必须带 changeOrderNo 与 changeEffectiveDate；新单价立即生效
     * （核销记录抄的是核销当时的 settle_price，历史记录不受影响）。
     */
    @Transactional
    public long saveBenefit(BenefitDto dto) {
        int benefitType = dto.benefitType() == null ? 0 : dto.benefitType();
        if (benefitType != VerifyTypes.BENEFIT_FREE_TICKET && benefitType != VerifyTypes.BENEFIT_DISCOUNT
                && benefitType != VerifyTypes.BENEFIT_FREE_TRIAL) {
            throw BizException.param("权益类型只能是 1 免首道门票 / 2 折扣 / 3 免费体验");
        }
        if (dto.merchantId() == null || merchantMapper.selectById(dto.merchantId()) == null) {
            throw BizException.param("景区不存在");
        }
        if (dto.productId() == null || !productExists(dto.productId())) {
            throw BizException.param("卡产品不存在");
        }
        validateExcludeDates(dto.excludeDates());
        if (dto.validFrom() != null && dto.validTo() != null && dto.validFrom().isAfter(dto.validTo())) {
            throw BizException.param("权益有效期开始日不能晚于结束日");
        }
        if (dto.settlePrice() != null && dto.settlePrice().signum() < 0) {
            throw BizException.param("结算单价不能小于 0");
        }
        if (dto.discountRate() != null
                && (dto.discountRate().signum() <= 0 || dto.discountRate().compareTo(BigDecimal.ONE) > 0)) {
            throw BizException.param("折扣率须大于 0 且不超过 1");
        }
        checkLimit(dto.limitPerDay(), dto.limitPerYear());
        if (dto.status() != null && dto.status() != VerifyTypes.ENABLED && dto.status() != VerifyTypes.DISABLED) {
            throw BizException.param("状态只能是 1 启用 / 0 停用");
        }

        if (dto.id() == null) {
            return createBenefit(dto, benefitType);
        }
        return updateBenefit(dto, benefitType);
    }

    private long createBenefit(BenefitDto dto, int benefitType) {
        if (dto.settlePrice() == null) {
            throw BizException.param("结算单价不能为空");
        }
        if (benefitType == VerifyTypes.BENEFIT_DISCOUNT && dto.discountRate() == null) {
            throw BizException.param("折扣权益须填写折扣率");
        }
        if (benefitMapper.selectCount(new LambdaQueryWrapper<BenefitEntity>()
                .eq(BenefitEntity::getMerchantId, dto.merchantId())
                .eq(BenefitEntity::getProductId, dto.productId())) > 0) {
            throw BizException.param("该商户 × 产品已存在权益配置");
        }
        BenefitEntity entity = new BenefitEntity();
        entity.setMerchantId(dto.merchantId());
        entity.setProductId(dto.productId());
        entity.setBenefitType(benefitType);
        entity.setDiscountRate(benefitType == VerifyTypes.BENEFIT_DISCOUNT ? dto.discountRate() : null);
        entity.setLimitPerDay(dto.limitPerDay() == null ? 1 : dto.limitPerDay());
        entity.setLimitPerYear(dto.limitPerYear() == null ? 0 : dto.limitPerYear());
        entity.setExcludeDates(dto.excludeDates() == null ? List.of() : dto.excludeDates());
        entity.setSettlePrice(dto.settlePrice());
        entity.setValidFrom(dto.validFrom());
        entity.setValidTo(dto.validTo());
        entity.setBenefitDesc(dto.benefitDesc());
        entity.setStatus(dto.status() == null ? VerifyTypes.ENABLED : dto.status());
        benefitMapper.insert(entity);
        auditLog.log("benefit_create", "benefit", entity.getId(), null, toVo(entity, merchantName(entity.getMerchantId())),
                "新增权益：商户 " + entity.getMerchantId() + " × 产品 " + entity.getProductId());
        return entity.getId();
    }

    private long updateBenefit(BenefitDto dto, int benefitType) {
        BenefitEntity entity = benefitMapper.selectById(dto.id());
        if (entity == null) {
            throw BizException.param("权益配置不存在");
        }
        if ((dto.merchantId().longValue() != entity.getMerchantId().longValue()
                || dto.productId().longValue() != entity.getProductId().longValue())
                && benefitMapper.selectCount(new LambdaQueryWrapper<BenefitEntity>()
                .eq(BenefitEntity::getMerchantId, dto.merchantId())
                .eq(BenefitEntity::getProductId, dto.productId())
                .ne(BenefitEntity::getId, entity.getId())) > 0) {
            throw BizException.param("该商户 × 产品已存在权益配置");
        }
        BigDecimal effectiveRate = dto.discountRate() != null ? dto.discountRate() : entity.getDiscountRate();
        if (benefitType == VerifyTypes.BENEFIT_DISCOUNT && effectiveRate == null) {
            throw BizException.param("折扣权益须填写折扣率");
        }
        boolean priceChanged = dto.settlePrice() != null
                && (entity.getSettlePrice() == null || dto.settlePrice().compareTo(entity.getSettlePrice()) != 0);
        if (priceChanged
                && ((dto.changeOrderNo() == null || dto.changeOrderNo().isBlank()) || dto.changeEffectiveDate() == null)) {
            throw BizException.param("修改结算单价须填写变更单号与生效日期");
        }

        BenefitVo before = toVo(entity, merchantName(entity.getMerchantId()));
        entity.setMerchantId(dto.merchantId());
        entity.setProductId(dto.productId());
        entity.setBenefitType(benefitType);
        if (benefitType == VerifyTypes.BENEFIT_DISCOUNT) {
            if (dto.discountRate() != null) {
                entity.setDiscountRate(dto.discountRate());
            }
        } else {
            entity.setDiscountRate(null);
        }
        if (dto.limitPerDay() != null) {
            entity.setLimitPerDay(dto.limitPerDay());
        }
        if (dto.limitPerYear() != null) {
            entity.setLimitPerYear(dto.limitPerYear());
        }
        if (dto.excludeDates() != null) {
            entity.setExcludeDates(dto.excludeDates());
        }
        if (dto.settlePrice() != null) {
            entity.setSettlePrice(dto.settlePrice());
        }
        if (dto.validFrom() != null) {
            entity.setValidFrom(dto.validFrom());
        }
        if (dto.validTo() != null) {
            entity.setValidTo(dto.validTo());
        }
        if (dto.benefitDesc() != null) {
            entity.setBenefitDesc(dto.benefitDesc());
        }
        if (dto.status() != null) {
            entity.setStatus(dto.status());
        }
        if (priceChanged) {
            // 新单价立即生效；变更单号与生效日期只记录最近一次
            entity.setChangeOrderNo(dto.changeOrderNo().trim());
            entity.setChangeEffectiveDate(dto.changeEffectiveDate());
        }
        entity.setUpdateTime(Yq.now());
        benefitMapper.updateById(entity);
        // updateById 不写 null：折扣权益改为其它类型时折扣率要清空，用 update wrapper 显式置空
        if (benefitType != VerifyTypes.BENEFIT_DISCOUNT && before.discountRate() != null) {
            benefitMapper.update(null, new LambdaUpdateWrapper<BenefitEntity>()
                    .eq(BenefitEntity::getId, entity.getId())
                    .set(BenefitEntity::getDiscountRate, null));
        }
        BenefitVo after = toVo(entity, merchantName(entity.getMerchantId()));
        auditLog.log("benefit_update", "benefit", entity.getId(), before, after,
                priceChanged
                        ? "编辑权益：结算单价 " + before.settlePrice() + " → " + after.settlePrice()
                                + "，变更单号 " + dto.changeOrderNo().trim()
                        : "编辑权益：商户 " + entity.getMerchantId() + " × 产品 " + entity.getProductId());
        return entity.getId();
    }

    // ---------- 内部 ----------

    /** 校验并写入入参里的非空字段（长度由 Jakarta Validation 负责；null / 空串 = 不改）。 */
    private void apply(MerchantEntity entity, MerchantDto dto) {
        if (notBlank(dto.merchantName())) {
            entity.setMerchantName(dto.merchantName().trim());
        }
        if (dto.merchantType() != null) {
            if (dto.merchantType() < 1 || dto.merchantType() > MERCHANT_TYPES) {
                throw BizException.param("商户类型不合法");
            }
            entity.setMerchantType(dto.merchantType());
        }
        if (notBlank(dto.tier())) {
            String tier = dto.tier().trim().toUpperCase(Locale.ROOT);
            if (!VerifyTypes.TIERS.contains(tier)) {
                throw BizException.param("档位只能是 A / B / C / D");
            }
            entity.setTier(tier);
        }
        if (notBlank(dto.regionName())) {
            entity.setRegionName(dto.regionName().trim());
        }
        if (notBlank(dto.address())) {
            entity.setAddress(dto.address().trim());
        }
        if (dto.lng() != null) {
            if (dto.lng().abs().compareTo(LNG_LIMIT) > 0) {
                throw BizException.param("经度须在 -180 ~ 180 之间");
            }
            entity.setLng(dto.lng());
        }
        if (dto.lat() != null) {
            if (dto.lat().abs().compareTo(LAT_LIMIT) > 0) {
                throw BizException.param("纬度须在 -90 ~ 90 之间");
            }
            entity.setLat(dto.lat());
        }
        if (notBlank(dto.openTime())) {
            entity.setOpenTime(dto.openTime().trim());
        }
        if (notBlank(dto.phone())) {
            entity.setPhone(dto.phone().trim());
        }
        if (notBlank(dto.coverImgs())) {
            entity.setCoverImgs(dto.coverImgs().trim());
        }
        if (notBlank(dto.intro())) {
            entity.setIntro(dto.intro().trim());
        }
        if (dto.sort() != null) {
            entity.setSort(dto.sort());
        }
        if (dto.status() != null) {
            if (dto.status() != VerifyTypes.ENABLED && dto.status() != VerifyTypes.DISABLED) {
                throw BizException.param("状态只能是 1 启用 / 0 停用");
            }
            entity.setStatus(dto.status());
        }
        if (entity.getMerchantName().isBlank()) {
            throw BizException.param("商户名称不能为空");
        }
    }

    private boolean existsByName(String name, Long excludeId) {
        LambdaQueryWrapper<MerchantEntity> wrapper = new LambdaQueryWrapper<MerchantEntity>()
                .eq(MerchantEntity::getMerchantName, name);
        if (excludeId != null) {
            wrapper.ne(MerchantEntity::getId, excludeId);
        }
        return merchantMapper.selectCount(wrapper) > 0;
    }

    private static void checkLimit(Integer limitPerDay, Integer limitPerYear) {
        if (limitPerDay != null && limitPerDay < 1) {
            throw BizException.param("每日限次须不小于 1");
        }
        if (limitPerYear != null && limitPerYear < 0) {
            throw BizException.param("年度限次须不小于 0（0 表示不限）");
        }
    }

    private static boolean notBlank(String s) {
        return s != null && !s.isBlank();
    }

    /** 每项形如 MM-dd 或 MM-dd~MM-dd，且须是真实日期。 */
    static void validateExcludeDates(List<String> dates) {
        if (dates == null) {
            return;
        }
        for (String d : dates) {
            if (d == null || !EXCLUDE_DATE.matcher(d.trim()).matches()) {
                throw BizException.param("不可用日期格式须为 MM-dd 或 MM-dd~MM-dd");
            }
            for (String p : d.trim().split("~")) {
                try {
                    LocalDate.of(2000, Integer.parseInt(p.substring(0, 2)), Integer.parseInt(p.substring(3)));
                } catch (DateTimeException e) {
                    throw BizException.param("不可用日期不存在：" + p);
                }
            }
        }
    }

    /** 当前上架卡产品 id（排序最靠前的一个）；没有上架产品返回 null。 */
    private Long currentProduct() {
        List<Long> ids = jdbc.queryForList(
                "SELECT id FROM t_card_product WHERE status = 1 ORDER BY sort, id LIMIT 1", Long.class);
        return ids.isEmpty() ? null : ids.get(0);
    }

    private boolean productExists(long productId) {
        Long n = jdbc.queryForObject("SELECT COUNT(*) FROM t_card_product WHERE id = ?", Long.class, productId);
        return n != null && n > 0;
    }

    private Map<Long, BenefitEntity> enabledBenefitsByMerchant(Long productId) {
        Map<Long, BenefitEntity> result = new HashMap<>();
        if (productId == null) {
            return result;
        }
        for (BenefitEntity b : benefitMapper.selectList(new LambdaQueryWrapper<BenefitEntity>()
                .eq(BenefitEntity::getProductId, productId)
                .eq(BenefitEntity::getStatus, VerifyTypes.ENABLED))) {
            result.put(b.getMerchantId(), b);
        }
        return result;
    }

    private BenefitEntity enabledBenefit(long merchantId, Long productId) {
        if (productId == null) {
            return null;
        }
        return benefitMapper.selectOne(new LambdaQueryWrapper<BenefitEntity>()
                .eq(BenefitEntity::getMerchantId, merchantId)
                .eq(BenefitEntity::getProductId, productId)
                .eq(BenefitEntity::getStatus, VerifyTypes.ENABLED));
    }

    private String merchantName(long merchantId) {
        MerchantEntity m = merchantMapper.selectById(merchantId);
        return m == null ? null : m.getMerchantName();
    }

    private Map<Long, String> merchantNames() {
        Map<Long, String> names = new HashMap<>();
        for (MerchantEntity m : merchantMapper.selectList(null)) {
            names.put(m.getId(), m.getMerchantName());
        }
        return names;
    }

    private static MerchantPublicVo toPublic(MerchantEntity m, BenefitEntity b) {
        return new MerchantPublicVo(
                m.getId(),
                m.getMerchantName(),
                m.getMerchantName(),
                m.getTier(),
                m.getRegionName(),
                b == null ? null : b.getBenefitType(),
                b == null ? null : b.getBenefitDesc());
    }

    private static BenefitPublicVo toPublicBenefit(BenefitEntity b) {
        return new BenefitPublicVo(
                b.getBenefitType(),
                VerifyTypes.benefitTypeName(b.getBenefitType()),
                b.getLimitPerDay() == null ? 1 : b.getLimitPerDay(),
                b.getLimitPerYear() == null ? 0 : b.getLimitPerYear(),
                b.getExcludeDates() == null ? List.of() : b.getExcludeDates(),
                b.getBenefitDesc());
    }

    private static MerchantVo toVo(MerchantEntity m) {
        int type = m.getMerchantType() == null ? 1 : m.getMerchantType();
        return new MerchantVo(
                m.getId(),
                m.getMerchantName(),
                type,
                VerifyTypes.merchantTypeName(type),
                m.getTier(),
                m.getRegionName(),
                m.getAddress(),
                dbl(m.getLng()),
                dbl(m.getLat()),
                m.getOpenTime(),
                m.getPhone(),
                m.getCoverImgs(),
                m.getIntro(),
                m.getSort() == null ? 0 : m.getSort(),
                m.getStatus() == null ? 1 : m.getStatus(),
                m.getCreateTime(),
                m.getUpdateTime());
    }

    private static BenefitVo toVo(BenefitEntity b, String merchantName) {
        int type = b.getBenefitType() == null ? 1 : b.getBenefitType();
        return new BenefitVo(
                b.getId(),
                b.getMerchantId(),
                merchantName,
                b.getProductId(),
                type,
                VerifyTypes.benefitTypeName(type),
                b.getDiscountRate(),
                b.getLimitPerDay() == null ? 1 : b.getLimitPerDay(),
                b.getLimitPerYear() == null ? 0 : b.getLimitPerYear(),
                b.getExcludeDates() == null ? List.of() : b.getExcludeDates(),
                b.getSettlePrice(),
                b.getValidFrom(),
                b.getValidTo(),
                b.getBenefitDesc(),
                b.getStatus() == null ? 1 : b.getStatus(),
                b.getChangeOrderNo(),
                b.getChangeEffectiveDate());
    }

    private static List<String> splitImgs(String coverImgs) {
        if (coverImgs == null || coverImgs.isBlank()) {
            return List.of();
        }
        return Arrays.stream(coverImgs.split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .toList();
    }

    private static Double dbl(BigDecimal v) {
        return v == null ? null : v.doubleValue();
    }
}

package cn.yqcard.verify.service.spi;

import cn.yqcard.framework.spi.MerchantSpi;
import cn.yqcard.framework.spi.SpiModels.BenefitBrief;
import cn.yqcard.framework.spi.SpiModels.MerchantBrief;
import cn.yqcard.verify.entity.BenefitEntity;
import cn.yqcard.verify.entity.MerchantEntity;
import cn.yqcard.verify.mapper.BenefitMapper;
import cn.yqcard.verify.mapper.MerchantMapper;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Optional;

/**
 * 商户与权益查询 SPI（供 settle / trade / platform 模块调用）。
 *
 * <p>只做查询、不做业务过滤：启用与否由调用方判断；exclude_dates 为空时返回空列表（不为 null）。
 */
@Service
public class MerchantSpiImpl implements MerchantSpi {
    private final MerchantMapper merchantMapper;
    private final BenefitMapper benefitMapper;

    public MerchantSpiImpl(MerchantMapper merchantMapper, BenefitMapper benefitMapper) {
        this.merchantMapper = merchantMapper;
        this.benefitMapper = benefitMapper;
    }

    @Override
    public Optional<MerchantBrief> findMerchant(long merchantId) {
        MerchantEntity entity = merchantMapper.selectById(merchantId);
        return entity == null ? Optional.empty() : Optional.of(toBrief(entity));
    }

    @Override
    public List<MerchantBrief> listMerchants(Boolean enabledOnly) {
        LambdaQueryWrapper<MerchantEntity> wrapper = new LambdaQueryWrapper<>();
        if (enabledOnly != null) {
            wrapper.eq(MerchantEntity::getStatus, enabledOnly ? 1 : 0);
        }
        wrapper.orderByAsc(MerchantEntity::getSort).orderByAsc(MerchantEntity::getId);
        return merchantMapper.selectList(wrapper).stream().map(MerchantSpiImpl::toBrief).toList();
    }

    @Override
    public Optional<BenefitBrief> findBenefit(long merchantId, long productId) {
        BenefitEntity entity = benefitMapper.selectOne(new LambdaQueryWrapper<BenefitEntity>()
                .eq(BenefitEntity::getMerchantId, merchantId)
                .eq(BenefitEntity::getProductId, productId));
        return entity == null ? Optional.empty() : Optional.of(toBrief(entity));
    }

    static MerchantBrief toBrief(MerchantEntity m) {
        return new MerchantBrief(
                m.getId(),
                m.getMerchantName(),
                m.getMerchantType() == null ? 1 : m.getMerchantType(),
                m.getTier(),
                m.getRegionName(),
                m.getAddress(),
                m.getLng() == null ? null : m.getLng().doubleValue(),
                m.getLat() == null ? null : m.getLat().doubleValue(),
                m.getOpenTime(),
                m.getPhone(),
                m.getCoverImgs(),
                m.getIntro(),
                m.getSort() == null ? 0 : m.getSort(),
                m.getStatus() == null ? 1 : m.getStatus());
    }

    static BenefitBrief toBrief(BenefitEntity b) {
        return new BenefitBrief(
                b.getId(),
                b.getMerchantId(),
                b.getProductId(),
                b.getBenefitType() == null ? 1 : b.getBenefitType(),
                b.getDiscountRate(),
                b.getLimitPerDay() == null ? 1 : b.getLimitPerDay(),
                b.getLimitPerYear() == null ? 0 : b.getLimitPerYear(),
                b.getExcludeDates() == null ? List.of() : b.getExcludeDates(),
                b.getSettlePrice(),
                b.getValidFrom(),
                b.getValidTo(),
                b.getBenefitDesc(),
                b.getStatus() == null ? 1 : b.getStatus());
    }
}

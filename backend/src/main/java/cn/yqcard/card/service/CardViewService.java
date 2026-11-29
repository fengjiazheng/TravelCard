package cn.yqcard.card.service;

import cn.yqcard.card.CardStatus;
import cn.yqcard.card.entity.CardEntity;
import cn.yqcard.card.entity.CardHolderEntity;
import cn.yqcard.card.mapper.CardHolderMapper;
import cn.yqcard.card.vo.CardVos.BenefitVo;
import cn.yqcard.card.vo.CardVos.CardDetailVo;
import cn.yqcard.card.vo.CardVos.CardSummaryVo;
import cn.yqcard.common.Yq;
import cn.yqcard.framework.spi.MerchantSpi;
import cn.yqcard.framework.spi.ProductSpi;
import cn.yqcard.framework.spi.SpiModels.BenefitBrief;
import cn.yqcard.framework.spi.SpiModels.MerchantBrief;
import cn.yqcard.platform.crypto.CryptoService;
import cn.yqcard.platform.param.ParamService;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;

/** 用户端卡包 / 卡详情的展示组装（#12、#13）。只读；卡归属校验走 {@link CardService}。 */
@Service
public class CardViewService {
    private final CardService cardService;
    private final CardHolderMapper holderMapper;
    private final CryptoService crypto;
    private final ProductSpi productSpi;
    private final MerchantSpi merchantSpi;
    private final ParamService paramService;
    private final JdbcTemplate jdbc;

    public CardViewService(CardService cardService, CardHolderMapper holderMapper, CryptoService crypto,
                           ProductSpi productSpi, MerchantSpi merchantSpi, ParamService paramService,
                           JdbcTemplate jdbc) {
        this.cardService = cardService;
        this.holderMapper = holderMapper;
        this.crypto = crypto;
        this.productSpi = productSpi;
        this.merchantSpi = merchantSpi;
        this.paramService = paramService;
        this.jdbc = jdbc;
    }

    /** #12 卡包。 */
    public List<CardSummaryVo> list(long userId, String openid) {
        List<CardSummaryVo> result = new ArrayList<>();
        for (CardEntity card : cardService.listVisible(userId, openid)) {
            CardHolderEntity holder = holderOf(card);
            result.add(new CardSummaryVo(card.getId(), card.getCardNo(), productName(card.getProductId()),
                    nz(card.getChannelType()), CardStatus.channelName(nz(card.getChannelType())),
                    nz(card.getSourceType()), nz(card.getStatus()), statusName(card, holder),
                    holderMask(holder), card.getStartDate(), card.getExpireDate(), nz(card.getVerifyCount()),
                    card.getRealnameDeadline()));
        }
        return result;
    }

    /** #13 卡详情（非本人 2002，不存在 3001）。 */
    public CardDetailVo detail(long cardId, long userId, String openid) {
        CardEntity card = cardService.requireOwned(cardId, userId, openid);
        CardHolderEntity holder = holderOf(card);
        boolean realnamed = holder != null;
        int status = nz(card.getStatus());
        boolean canRenew = realnamed && (status == CardStatus.ACTIVE || status == CardStatus.EXPIRED)
                && (status == CardStatus.EXPIRED || daysToExpire(card) <= paramService.getInt("renew.before_days"));
        boolean authSuspended = holder != null && ((holder.getAuthStatus() != null
                && holder.getAuthStatus() == CardStatus.AUTH_REVOKED)
                || (holder.getDeleteStatus() != null && holder.getDeleteStatus() != CardStatus.DELETE_NONE));
        return new CardDetailVo(card.getId(), card.getCardNo(), productName(card.getProductId()),
                nz(card.getChannelType()), CardStatus.channelName(nz(card.getChannelType())), nz(card.getSourceType()),
                status, statusName(card, holder), holderMask(holder), card.getStartDate(), card.getExpireDate(),
                nz(card.getVerifyCount()), card.getRealnameDeadline(), status == CardStatus.PENDING_REALNAME, canRenew,
                authSuspended, benefits(card));
    }

    /** 权益：启用商户 × 本产品的启用权益；usedThisYear = 本年有效核销次数（只读 t_verify_record）。 */
    private List<BenefitVo> benefits(CardEntity card) {
        List<BenefitVo> result = new ArrayList<>();
        int year = Yq.today().getYear();
        Integer used = jdbc.queryForObject(
                "SELECT COUNT(*) FROM t_verify_record WHERE card_id = ? AND status = 1 AND verify_date BETWEEN ? AND ?",
                Integer.class, card.getId(), java.time.LocalDate.of(year, 1, 1), java.time.LocalDate.of(year, 12, 31));
        int usedThisYear = used == null ? 0 : used;
        for (MerchantBrief m : merchantSpi.listMerchants(true)) {
            BenefitBrief b = merchantSpi.findBenefit(m.id(), card.getProductId())
                    .filter(x -> x.status() == 1).orElse(null);
            if (b == null) {
                continue;
            }
            result.add(new BenefitVo(m.id(), m.merchantName(), b.limitPerDay(), b.limitPerYear(), usedThisYear));
        }
        return result;
    }

    private CardHolderEntity holderOf(CardEntity card) {
        return card.getHolderId() == null ? null : holderMapper.selectById(card.getHolderId());
    }

    private String productName(long productId) {
        return productSpi.getProduct(productId).map(p -> p.productName()).orElse(null);
    }

    private String holderMask(CardHolderEntity holder) {
        return holder == null ? null : Yq.Masks.name(crypto.decrypt(holder.getRealName()));
    }

    private static String statusName(CardEntity card, CardHolderEntity holder) {
        return CardStatus.statusName(nz(card.getStatus()), holder == null ? null : holder.getVerifyStatus());
    }

    private static long daysToExpire(CardEntity card) {
        if (card.getExpireDate() == null) {
            return Long.MAX_VALUE;
        }
        return java.time.temporal.ChronoUnit.DAYS.between(Yq.today(), card.getExpireDate());
    }

    private static int nz(Integer v) {
        return v == null ? 0 : v;
    }
}

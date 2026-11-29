package cn.yqcard.card.spi;

import cn.yqcard.card.CardStatus;
import cn.yqcard.card.entity.CardEntity;
import cn.yqcard.card.entity.CardHolderEntity;
import cn.yqcard.card.mapper.CardHolderMapper;
import cn.yqcard.card.mapper.CardMapper;
import cn.yqcard.card.support.CardHolderSupport;
import cn.yqcard.card.support.CardNumbers;
import cn.yqcard.common.BizException;
import cn.yqcard.common.ErrorCode;
import cn.yqcard.common.Yq;
import cn.yqcard.framework.spi.CardSpi;
import cn.yqcard.framework.spi.ProductSpi;
import cn.yqcard.framework.spi.SpiModels;
import cn.yqcard.framework.spi.SpiModels.BatchOpenCmd;
import cn.yqcard.framework.spi.SpiModels.CardBrief;
import cn.yqcard.framework.spi.SpiModels.ProductBrief;
import cn.yqcard.platform.crypto.CryptoService;
import cn.yqcard.platform.param.ParamService;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * {@link CardSpi} 实现：卡实例生命周期（文档 5.12 卡状态机）。
 *
 * <p>除 {@link #createActiveCardForBatch}（加入工会名单导入的调用方事务，抛拒绝异常时不把调用方事务标成
 * rollback-only）外，写方法都带 {@code @Transactional}。状态变更一律显式带 version / 状态条件并检查影响行数。
 */
@Service
public class CardSpiImpl implements CardSpi {
    private static final Logger log = LoggerFactory.getLogger(CardSpiImpl.class);

    private final CardMapper cardMapper;
    private final CardHolderMapper holderMapper;
    private final CardHolderSupport support;
    private final CryptoService crypto;
    private final ParamService paramService;
    private final ProductSpi productSpi;

    public CardSpiImpl(CardMapper cardMapper, CardHolderMapper holderMapper, CardHolderSupport support,
                       CryptoService crypto, ParamService paramService, ProductSpi productSpi) {
        this.cardMapper = cardMapper;
        this.holderMapper = holderMapper;
        this.support = support;
        this.crypto = crypto;
        this.paramService = paramService;
        this.productSpi = productSpi;
    }

    @Override
    public Optional<CardBrief> findByCardNo(String cardNo) {
        CardEntity card = cardMapper.selectOne(new LambdaQueryWrapper<CardEntity>().eq(CardEntity::getCardNo, cardNo));
        return card == null ? Optional.empty() : Optional.of(toBrief(card));
    }

    @Override
    public Optional<CardBrief> findById(long cardId) {
        return Optional.ofNullable(cardMapper.selectById(cardId)).map(this::toBrief);
    }

    @Override
    public List<CardBrief> listByOrder(long orderId) {
        return cardMapper.selectList(new LambdaQueryWrapper<CardEntity>()
                        .eq(CardEntity::getOrderId, orderId)
                        .orderByAsc(CardEntity::getSeqNo))
                .stream().map(this::toBrief).toList();
    }

    /** 购卡支付成功开卡：source_type=1、status=0；只为缺失的 seq_no 建卡（uk_order_seq 兜底），重复调用返回空。 */
    @Override
    @Transactional
    public List<Long> createPendingCardsForOrder(long orderId, long productId, int channelType, int qty) {
        Set<Integer> existing = cardMapper.selectList(new LambdaQueryWrapper<CardEntity>()
                        .eq(CardEntity::getOrderId, orderId))
                .stream().map(CardEntity::getSeqNo).collect(Collectors.toSet());
        LocalDate deadline = realnameDeadlineOf(productId);
        List<Long> created = new ArrayList<>();
        for (int seq = 1; seq <= qty; seq++) {
            if (existing.contains(seq)) {
                continue;
            }
            try {
                created.add(insertCard(productId, orderId, seq, null, CardStatus.SOURCE_SELF, channelType,
                        CardStatus.PENDING_REALNAME, deadline, null, null, null).getId());
            } catch (DuplicateKeyException e) {
                // 并发回调：uk_order_seq 冲突即已存在
                log.info("订单 {} 的第 {} 张卡已存在，跳过", orderId, seq);
            }
        }
        return created;
    }

    /** 兑换码兑换成功：source_type=2、channel_type=1、status=0；起算日 = 领取日，到期日 = 领取日 + 364。 */
    @Override
    @Transactional
    public long createPendingCardFromRedeem(long channelOrderId, long productId) {
        LocalDate today = Yq.today();
        return insertCard(productId, null, 1, channelOrderId, CardStatus.SOURCE_REDEEM, CardStatus.CHANNEL_UNION,
                CardStatus.PENDING_REALNAME, realnameDeadlineOf(productId), today, Yq.expireDateOf(today), null)
                .getId();
    }

    /**
     * 名单批量开卡（文档 5.3.2 / 5.3.3）：开卡即实名、直接有效。故意不加事务：加入调用方事务，
     * 校验失败抛 {@link SpiModels#reject} 的 BizException 时由调用方决定该行如何处理。
     */
    @Override
    public long createActiveCardForBatch(BatchOpenCmd cmd) {
        String realName = cmd.realName() == null ? "" : cmd.realName().trim();
        String idCardNo = cmd.idCardNo() == null ? "" : cmd.idCardNo().trim().toUpperCase();
        String mobile = cmd.mobile() == null ? "" : cmd.mobile().trim();
        if (!Yq.IdCards.isValidName(realName)) {
            throw SpiModels.reject("姓名为空或长度不符");
        }
        if (!Yq.IdCards.isValidMobile(mobile)) {
            throw SpiModels.reject("手机号格式错误");
        }
        if (!Yq.IdCards.isValidIdCard(idCardNo)) {
            throw SpiModels.reject("身份证号格式或校验位错误");
        }
        CardHolderSupport.HolderLock lock = support.lockOrCreate(realName, idCardNo, mobile);
        CardHolderEntity holder = lock.holder();
        if (support.countQuotaUsed(holder.getId()) >= paramService.getInt("card.per_id_limit")) {
            throw SpiModels.reject("该身份证已持有 2 张卡");
        }
        Long sameOrder = cardMapper.selectCount(new LambdaQueryWrapper<CardEntity>()
                .eq(CardEntity::getChannelOrderId, cmd.channelOrderId())
                .eq(CardEntity::getHolderId, holder.getId()));
        if (sameOrder != null && sameOrder > 0) {
            throw SpiModels.reject("本单已为该证件开卡");
        }
        LocalDate today = Yq.today();
        CardEntity card = insertCard(cmd.productId(), null, 1, cmd.channelOrderId(), CardStatus.SOURCE_BATCH,
                CardStatus.CHANNEL_UNION, CardStatus.ACTIVE, today, today, Yq.expireDateOf(today), holder.getId());
        // 实名行：手机号绑定、授权刷新；只有本次新建的实名行才写成人 / 核验通过
        //（同一证件可能同时持有审核中的学生卡，不能被批量开卡「顺手」置为通过）
        CardHolderEntity update = new CardHolderEntity();
        update.setId(holder.getId());
        update.setMobile(crypto.encrypt(mobile));
        update.setMobileTail(Yq.Masks.tail(mobile, 4));
        update.setAuthStatus(CardStatus.AUTH_AGREED);
        update.setAuthTime(Yq.now());
        if (lock.created()) {
            update.setHolderType(CardStatus.HOLDER_ADULT);
            update.setVerifyStatus(CardStatus.VERIFY_PASSED);
        }
        holderMapper.updateById(update);
        return card.getId();
    }

    /** 续费：未过期在原到期日上顺延 365 天；已过期自支付日重新起算（文档 5.7）。 */
    @Override
    @Transactional
    public void renew(long cardId, LocalDate payDate) {
        CardEntity card = cardMapper.selectById(cardId);
        if (card == null) {
            throw new BizException(ErrorCode.STATE_NOT_ALLOWED, "卡不存在，无法续费");
        }
        LocalDate base = card.getExpireDate();
        LocalDate newExpire = base != null && !base.isBefore(payDate) ? base.plusDays(Yq.VALID_DAYS)
                : Yq.expireDateOf(payDate);
        int rows = cardMapper.update(null, new LambdaUpdateWrapper<CardEntity>()
                .eq(CardEntity::getId, cardId)
                .in(CardEntity::getStatus, CardStatus.ACTIVE, CardStatus.EXPIRED)
                .set(CardEntity::getStatus, CardStatus.ACTIVE)
                .set(CardEntity::getExpireDate, newExpire)
                .setSql("version = version + 1"));
        if (rows == 0) {
            throw new BizException(ErrorCode.STATE_NOT_ALLOWED, "卡状态不允许续费");
        }
    }

    /** 学生证驳回后补差价支付成功：5 → 1、渠道改市民、起算日 = 支付日；实名行核验置通过。 */
    @Override
    @Transactional
    public void activateAfterDiffPay(long cardId, LocalDate payDate) {
        CardEntity card = cardMapper.selectById(cardId);
        if (card == null || card.getStatus() == null || card.getStatus() != CardStatus.VERIFYING) {
            throw new BizException(ErrorCode.STATE_NOT_ALLOWED, "卡状态不允许激活");
        }
        int rows = cardMapper.update(null, new LambdaUpdateWrapper<CardEntity>()
                .eq(CardEntity::getId, cardId)
                .eq(CardEntity::getStatus, CardStatus.VERIFYING)
                .set(CardEntity::getStatus, CardStatus.ACTIVE)
                .set(CardEntity::getChannelType, CardStatus.CHANNEL_CITIZEN)
                .set(CardEntity::getStartDate, payDate)
                .set(CardEntity::getExpireDate, Yq.expireDateOf(payDate))
                .setSql("version = version + 1"));
        if (rows == 0) {
            throw new BizException(ErrorCode.STATE_NOT_ALLOWED, "卡状态不允许激活");
        }
        holderMapper.update(null, new LambdaUpdateWrapper<CardHolderEntity>()
                .eq(CardHolderEntity::getId, card.getHolderId())
                .set(CardHolderEntity::getVerifyStatus, CardStatus.VERIFY_PASSED)
                .set(CardHolderEntity::getVerifyTime, Yq.now()));
    }

    /** 退款完成：0 / 1 / 3 / 5 → 4；已是 4 直接返回；2 / 6 不动并告警。 */
    @Override
    public void markRefunded(long cardId) {
        CardEntity card = cardMapper.selectById(cardId);
        if (card == null || card.getStatus() == null || card.getStatus() == CardStatus.REFUNDED) {
            return;
        }
        int rows = cardMapper.update(null, new LambdaUpdateWrapper<CardEntity>()
                .eq(CardEntity::getId, cardId)
                .in(CardEntity::getStatus, CardStatus.PENDING_REALNAME, CardStatus.ACTIVE, CardStatus.FROZEN,
                        CardStatus.VERIFYING)
                .set(CardEntity::getStatus, CardStatus.REFUNDED)
                .setSql("version = version + 1"));
        if (rows == 0) {
            log.warn("卡状态 {} 不置退款，cardId={}", card.getStatus(), cardId);
        }
    }

    @Override
    public void onVerifySuccess(long cardId) {
        int rows = cardMapper.update(null, new LambdaUpdateWrapper<CardEntity>()
                .eq(CardEntity::getId, cardId)
                .eq(CardEntity::getStatus, CardStatus.ACTIVE)
                .setSql("verify_count = verify_count + 1")
                .set(CardEntity::getLastVerifyTime, Yq.now()));
        if (rows == 0) {
            throw new BizException(ErrorCode.STATE_NOT_ALLOWED, "卡状态不允许核销");
        }
    }

    @Override
    public void onVerifyCancelled(long cardId) {
        cardMapper.update(null, new LambdaUpdateWrapper<CardEntity>()
                .eq(CardEntity::getId, cardId)
                .setSql("verify_count = GREATEST(verify_count - 1, 0)"));
    }

    // ---------- 内部 ----------

    /** INSERT 临时卡号 → 取 id → UPDATE 为正式卡号（文档 5.1.2）。 */
    private CardEntity insertCard(long productId, Long orderId, int seqNo, Long channelOrderId, int sourceType,
                                  int channelType, int status, LocalDate realnameDeadline, LocalDate startDate,
                                  LocalDate expireDate, Long holderId) {
        CardEntity card = new CardEntity();
        card.setCardNo(CardNumbers.temp());
        card.setProductId(productId);
        card.setOrderId(orderId);
        card.setSeqNo(seqNo);
        card.setChannelOrderId(channelOrderId);
        card.setChannelType(channelType);
        card.setSourceType(sourceType);
        card.setHolderId(holderId);
        card.setStatus(status);
        card.setRealnameDeadline(realnameDeadline);
        card.setStartDate(startDate);
        card.setExpireDate(expireDate);
        card.setActivateTime(holderId == null ? null : Yq.now());
        card.setVerifyCount(0);
        card.setVersion(0);
        cardMapper.insert(card);
        card.setCardNo(CardNumbers.of(card.getId(), CardNumbers.yearNow()));
        cardMapper.update(null, new LambdaUpdateWrapper<CardEntity>()
                .eq(CardEntity::getId, card.getId())
                .set(CardEntity::getCardNo, card.getCardNo()));
        return card;
    }

    /** 组装 CardBrief：持卡人字段未实名时为 null。 */
    CardBrief toBrief(CardEntity card) {
        CardHolderEntity holder = card.getHolderId() == null ? null : holderMapper.selectById(card.getHolderId());
        return new CardBrief(card.getId(), card.getCardNo(), card.getProductId(), card.getOrderId(),
                card.getChannelOrderId(), card.getChannelType(), card.getSourceType(), card.getHolderId(),
                card.getStatus(), card.getRealnameDeadline(), card.getStartDate(), card.getExpireDate(),
                card.getVerifyCount() == null ? 0 : card.getVerifyCount(),
                holder == null ? null : Yq.Masks.name(crypto.decrypt(holder.getRealName())),
                holder == null ? null : holder.getIdCardTail(),
                holder == null ? null : holder.getVerifyStatus(),
                holder == null ? null : holder.getAuthStatus(),
                holder == null ? null : holder.getDeleteStatus());
    }

    /** 待实名截止日 = 今天 + 产品 realnameLimitDays（产品取不到时用参数 card.realname_limit_days）。 */
    private LocalDate realnameDeadlineOf(long productId) {
        int days = productSpi.getProduct(productId).map(ProductBrief::realnameLimitDays)
                .orElse(paramService.getInt("card.realname_limit_days"));
        return Yq.today().plusDays(days);
    }
}

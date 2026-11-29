package cn.yqcard.card.support;

import cn.yqcard.card.CardStatus;
import cn.yqcard.card.entity.CardEntity;
import cn.yqcard.card.entity.CardHolderEntity;
import cn.yqcard.card.mapper.CardHolderMapper;
import cn.yqcard.card.mapper.CardMapper;
import cn.yqcard.common.Yq;
import cn.yqcard.platform.crypto.CryptoService;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;

/**
 * 卡可见性、实名行加锁与一证 N 张计数的共用逻辑（CardSpiImpl / HolderServiceImpl / CardServiceImpl 共用）。
 * 加入调用方事务。
 */
@Component
public class CardHolderSupport {
    /** 可见卡排序：有效优先，再按到期日升序（无到期日的待实名卡排最后）。 */
    static final Comparator<CardEntity> VISIBLE_ORDER = Comparator
            .comparingInt((CardEntity c) -> c.getStatus() != null && c.getStatus() == CardStatus.ACTIVE ? 0 : 1)
            .thenComparing(c -> c.getExpireDate() == null ? LocalDate.MAX : c.getExpireDate())
            .thenComparing(CardEntity::getId);

    private final CardMapper cardMapper;
    private final CardHolderMapper holderMapper;
    private final CryptoService crypto;
    private final JdbcTemplate jdbc;

    public CardHolderSupport(CardMapper cardMapper, CardHolderMapper holderMapper, CryptoService crypto,
                             JdbcTemplate jdbc) {
        this.cardMapper = cardMapper;
        this.holderMapper = holderMapper;
        this.crypto = crypto;
        this.jdbc = jdbc;
    }

    /**
     * 可见 = 「实名行 openid = 当前用户 openid 的卡」∪「本人订单（t_order.user_id = userId）下尚未绑定实名的卡」
     * （待实名卡，以及未实名就被退款 / 作废的卡）。只读查 t_order（trade 模块的表）。
     */
    public boolean isOwned(CardEntity card, long userId, String openid) {
        if (card.getHolderId() != null) {
            CardHolderEntity holder = holderMapper.selectById(card.getHolderId());
            if (holder != null && openid != null && openid.equals(holder.getOpenid())) {
                return true;
            }
        }
        if (card.getHolderId() == null && card.getOrderId() != null) {
            Integer owned = jdbc.queryForObject("SELECT COUNT(*) FROM t_order WHERE id = ? AND user_id = ?",
                    Integer.class, card.getOrderId(), userId);
            return owned != null && owned > 0;
        }
        return false;
    }

    /** 当前用户可见的全部卡（同 isOwned 口径），按 {@link #VISIBLE_ORDER} 排序（名下只有个位数的卡，内存排序）。 */
    public List<CardEntity> listVisible(long userId, String openid) {
        List<Long> holderIds = holderMapper.selectList(new LambdaQueryWrapper<CardHolderEntity>()
                        .eq(CardHolderEntity::getOpenid, openid))
                .stream().map(CardHolderEntity::getId).toList();
        // userId 是服务端登录态里的数字，拼进子查询是安全的
        String ownOrders = "SELECT id FROM t_order WHERE user_id = " + userId;
        LambdaQueryWrapper<CardEntity> query = new LambdaQueryWrapper<>();
        query.and(q -> {
            if (!holderIds.isEmpty()) {
                q.in(CardEntity::getHolderId, holderIds).or();
            }
            q.inSql(CardEntity::getOrderId, ownOrders).isNull(CardEntity::getHolderId);
        });
        List<CardEntity> cards = cardMapper.selectList(query);
        cards.sort(VISIBLE_ORDER);
        return cards;
    }

    /**
     * 该实名行名下占用名额（有效 / 冻结 / 审核中）的卡数，锁定读（FOR UPDATE）：
     * REPEATABLE READ 下普通 SELECT 读的是事务快照，看不到另一个会话刚提交的名额变化。
     */
    public int countQuotaUsedForUpdate(long holderId) {
        return cardMapper.selectList(new LambdaQueryWrapper<CardEntity>()
                        .eq(CardEntity::getHolderId, holderId)
                        .in(CardEntity::getStatus, CardStatus.QUOTA_STATUSES)
                        .last("FOR UPDATE"))
                .size();
    }

    /** 该实名行名下占用名额的卡数（普通读）。 */
    public int countQuotaUsed(long holderId) {
        Long count = cardMapper.selectCount(new LambdaQueryWrapper<CardEntity>()
                .eq(CardEntity::getHolderId, holderId)
                .in(CardEntity::getStatus, CardStatus.QUOTA_STATUSES));
        return count == null ? 0 : count.intValue();
    }

    /** 按 id_card_hash 行锁取实名行（不存在返回 null）。 */
    public CardHolderEntity selectHolderForUpdate(String idCardHash) {
        return holderMapper.selectOne(new LambdaQueryWrapper<CardHolderEntity>()
                .eq(CardHolderEntity::getIdCardHash, idCardHash)
                .last("FOR UPDATE"));
    }

    /** 取 / 建实名行的结果：created 表示本次新建。 */
    public record HolderLock(CardHolderEntity holder, boolean created) {
    }

    /**
     * 取 / 建实名行：先 FOR UPDATE；不存在则插入（姓名 / 证件 / 手机加密），靠 uk_id_card_hash 防并发，
     * 冲突后重查一次。入参明文须已通过格式校验并 trim；明文只在本方法内使用。
     */
    public CardHolderEntity lockOrCreateHolder(String realName, String idCardNo, String mobile) {
        return lockOrCreate(realName, idCardNo, mobile).holder();
    }

    /** 同 {@link #lockOrCreateHolder}，并告知实名行是否为本次新建（批量开卡据此决定要不要写 holder_type / verify_status）。 */
    public HolderLock lockOrCreate(String realName, String idCardNo, String mobile) {
        String hash = crypto.sha256Hex(idCardNo);
        CardHolderEntity holder = selectHolderForUpdate(hash);
        if (holder != null) {
            return new HolderLock(holder, false);
        }
        CardHolderEntity created = new CardHolderEntity();
        created.setRealName(crypto.encrypt(realName));
        created.setIdCardEnc(crypto.encrypt(idCardNo));
        created.setIdCardHash(hash);
        created.setIdCardHead(idCardNo.substring(0, 4));
        created.setIdCardTail(idCardNo.substring(idCardNo.length() - 4));
        created.setMobile(crypto.encrypt(mobile));
        created.setMobileTail(Yq.Masks.tail(mobile, 4));
        created.setHolderType(CardStatus.HOLDER_ADULT);
        created.setVerifyStatus(CardStatus.VERIFY_PASSED);
        created.setAuthStatus(CardStatus.AUTH_AGREED);
        created.setAuthTime(Yq.now());
        created.setDeleteStatus(CardStatus.DELETE_NONE);
        try {
            holderMapper.insert(created);
            return new HolderLock(created, true);
        } catch (DuplicateKeyException e) {
            // 另一会话刚插入：FOR UPDATE 等它提交后读到
            CardHolderEntity locked = selectHolderForUpdate(hash);
            if (locked == null) {
                throw new IllegalStateException("实名行创建失败");
            }
            return new HolderLock(locked, false);
        }
    }

    /** 解密后的脱敏姓名；未实名返回 null。 */
    public String holderMask(CardEntity card) {
        CardHolderEntity holder = card.getHolderId() == null ? null : holderMapper.selectById(card.getHolderId());
        return holder == null ? null : Yq.Masks.name(crypto.decrypt(holder.getRealName()));
    }

    public String decryptName(CardHolderEntity holder) {
        return crypto.decrypt(holder.getRealName());
    }

    public String decryptMobile(CardHolderEntity holder) {
        return crypto.decrypt(holder.getMobile());
    }
}

package cn.yqcard.verify.support;

import cn.yqcard.common.BizException;
import cn.yqcard.common.ErrorCode;
import cn.yqcard.framework.security.UserPrincipal;
import cn.yqcard.framework.spi.CardSpi;
import cn.yqcard.framework.spi.SpiModels.CardBrief;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.Optional;

/**
 * 卡访问辅助（核销域 → card 模块）。【基座文件，只读】
 *
 * <ul>
 *   <li>查卡一律走 {@link CardSpi}（跨模块契约），不直接读 t_card；</li>
 *   <li>持卡人本人的卡：已实名的卡按持卡人 openid 判断，未实名的卡按来源订单的 userId 判断。
 *       {@link CardBrief} 没有 openid / userId 字段，这里只读 t_card_holder.openid 与 t_order.user_id
 *       （SPEC §6：读其他模块的表只用于查询，不写）。</li>
 * </ul>
 */
@Component
public class CardAccess {
    private final CardSpi cardSpi;
    private final JdbcTemplate jdbc;

    public CardAccess(CardSpi cardSpi, JdbcTemplate jdbc) {
        this.cardSpi = cardSpi;
        this.jdbc = jdbc;
    }

    /** 按主键取卡；不存在抛 3001。 */
    public CardBrief requireCard(long cardId) {
        return cardSpi.findById(cardId).orElseThrow(() -> new BizException(ErrorCode.CARD_NOT_FOUND));
    }

    /** 按卡号取卡；不存在抛 3001。 */
    public CardBrief requireCardByNo(String cardNo) {
        if (cardNo == null || cardNo.isBlank()) {
            throw new BizException(ErrorCode.CARD_NOT_FOUND);
        }
        return cardSpi.findByCardNo(cardNo.trim().toUpperCase()).orElseThrow(() -> new BizException(ErrorCode.CARD_NOT_FOUND));
    }

    /** 持卡人本人的卡；不是本人（或无法证明是本人）抛 2002。 */
    public CardBrief requireOwnedCard(long cardId, UserPrincipal user) {
        CardBrief card = requireCard(cardId);
        if (!isOwnedBy(card, user)) {
            throw new BizException(ErrorCode.FORBIDDEN);
        }
        return card;
    }

    public boolean isOwnedBy(CardBrief card, UserPrincipal user) {
        if (card.holderId() != null) {
            return user.openid() != null && user.openid().equals(holderOpenid(card.holderId()).orElse(null));
        }
        if (card.orderId() != null) {
            Long userId = orderUserId(card.orderId()).orElse(null);
            return userId != null && userId == user.userId();
        }
        return false;
    }

    /** 持卡人绑定的微信 openid；持卡人或绑定为空时返回 empty。 */
    public Optional<String> holderOpenid(Long holderId) {
        if (holderId == null) {
            return Optional.empty();
        }
        return jdbc.query("SELECT openid FROM t_card_holder WHERE id = ?", (rs, n) -> rs.getString("openid"), holderId)
                .stream().filter(s -> s != null && !s.isBlank()).findFirst();
    }

    private Optional<Long> orderUserId(long orderId) {
        return jdbc.query("SELECT user_id FROM t_order WHERE id = ?", (rs, n) -> {
            long v = rs.getLong("user_id");
            return rs.wasNull() ? null : v;
        }, orderId).stream().filter(v -> v != null).findFirst();
    }
}

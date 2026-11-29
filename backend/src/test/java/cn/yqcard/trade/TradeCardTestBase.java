package cn.yqcard.trade;

import cn.yqcard.card.entity.CardEntity;
import cn.yqcard.card.service.HolderService;
import cn.yqcard.framework.spi.CardSpi;
import cn.yqcard.framework.spi.SpiModels.CardBrief;
import cn.yqcard.mall.order.OrderEntity;
import cn.yqcard.test.IntegrationTestBase;
import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.TestExecutionListeners;

import java.math.BigDecimal;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;

/**
 * trade / card 模块测试的共用基类：造数辅助。
 *
 * <p>支付成功事件在事务提交后才发布，所以「下单 + 支付」这类造数都要放进 {@link #inNewTransaction}
 * （数据真实提交、不随测试回滚）——因此每个测试都用唯一的用户名，避免跨测试 / 跨运行互相干扰。
 *
 * <p>这些已提交的数据由 {@link TradeCardCommittedDataCleaner} 在每个测试类开始前和结束后各清一次
 * （合并后的全量测试里，别的模块按全库计数的断言才不会被干扰）。同一个类里的用例之间不清：
 * 有的用例依赖同类前一个用例留下的订单。
 */
@TestExecutionListeners(mergeMode = TestExecutionListeners.MergeMode.MERGE_WITH_DEFAULTS,
        listeners = TradeCardCommittedDataCleaner.class)
public abstract class TradeCardTestBase extends IntegrationTestBase {
    /** 合法身份证号（已算好校验位，通用须知 §6）。 */
    protected static final String[] ID_CARDS = {
            "11010519491231002X", "140303199001010014", "140303198505120028", "140303200006300032",
            "14030319780228004X", "140303199909050059", "140303200110200066", "140303198812120079",
            "140303197001010082", "140303200308080098", "140303199505050108", "140303198001010116",
            "140303200202280120"};
    private static final int[] ID_WEIGHTS = {7, 9, 10, 5, 8, 4, 2, 1, 6, 3, 7, 9, 10, 5, 8, 4, 2};
    private static final String ID_CHECK_CODES = "10X98765432";
    private static final AtomicLong ID_SEQ = new AtomicLong(System.currentTimeMillis() % 100000 * 10);

    @Autowired
    protected CardSpi cardSpi;
    @Autowired
    protected HolderService holderService;

    /** 唯一标识片段（8 位），用于用户名 / requestId，避免已提交数据互相干扰。 */
    protected static String tag() {
        return UUID.randomUUID().toString().replace("-", "").substring(0, 8);
    }

    /** 生成一个合法的 18 位身份证号（前 17 位 + ISO 7064 校验位），每个调用都不同。 */
    protected static String newIdCard() {
        String body = "140303199001" + String.format("%05d", 10000 + (ID_SEQ.incrementAndGet() % 89999));
        int sum = 0;
        for (int i = 0; i < 17; i++) {
            sum += (body.charAt(i) - '0') * ID_WEIGHTS[i];
        }
        return body + ID_CHECK_CODES.charAt(sum % 11);
    }

    // ---------- 下单 / 支付造数（数据真实提交） ----------

    /** 已提交事务里的购卡下单（#4），返回订单号。 */
    protected String buyOrder(String user, long priceRuleId, int qty) throws Exception {
        return buyOrder(user, priceRuleId, qty, "req-" + tag());
    }

    protected String buyOrder(String user, long priceRuleId, int qty, String requestId) throws Exception {
        // 登录也放进已提交事务：用户行与订单行一起提交，支付事件（独立事务）才能查到 openid
        return inNewTransaction(() -> {
            JsonNode data = data(post("/api/v1/orders", Map.of(
                    "productId", 1,
                    "priceRuleId", priceRuleId,
                    "qty", qty,
                    "invoiceType", 1,
                    "noRefundConfirmed", true,
                    "requestId", requestId), userToken(user)));
            return data.get("orderNo").asText();
        });
    }

    /** 购卡并支付成功（真实提交，事件会触发开卡），返回订单号。 */
    protected String buyAndPay(String user, long priceRuleId, int qty) throws Exception {
        String orderNo = buyOrder(user, priceRuleId, qty);
        inNewTransaction(() -> paySuccess(orderNo));
        return orderNo;
    }

    /** 该订单下的卡（按 seq_no 升序）。 */
    protected java.util.List<CardBrief> cardsOf(String orderNo) {
        return cardSpi.listByOrder(orderIdOf(orderNo));
    }

    protected long orderIdOf(String orderNo) {
        return orderService.requireByNo(orderNo).getId();
    }

    // ---------- 直接造卡（在当前事务里，测试结束回滚） ----------

    /** 种子价格规则：1 市民 98 / 2 工会 93 / 4 学生 49。 */
    protected static long ruleIdOf(int channelType) {
        return channelType == 1 ? 2 : channelType == 3 ? 4 : 1;
    }

    /** 替身订单 + t_order_ext + 一张待实名卡（走 CardSpi），返回卡 id。 */
    protected long newPendingCard(long userId, int channelType) {
        OrderEntity order = newOrder(userId, 1, channelType == 3 ? "49.00" : "98.00");
        jdbc.update("INSERT INTO t_order_ext (order_id, order_no, biz_type, product_id, price_rule_id, channel_type, "
                        + "card_qty, no_refund_confirmed, invoice_type) VALUES (?, ?, 1, 1, ?, ?, 1, 1, 1)",
                order.getId(), order.getOrderNo(), ruleIdOf(channelType), channelType);
        return cardSpi.createPendingCardsForOrder(order.getId(), 1, channelType, 1).get(0);
    }

    /** 已实名的有效卡：待实名卡 + 实名（市民 / 工会卡直接有效）。返回卡 id。 */
    protected long newActiveCard(long userId, int channelType, String name, String idCard, String mobile) {
        long cardId = newPendingCard(userId, channelType);
        String openid = jdbc.queryForObject("SELECT openid FROM t_user WHERE id = ?", String.class, userId);
        HolderService.RealnameResult r = holderService.realname(cardId, userId, openid,
                new HolderService.RealnameCmd(name, idCard, mobile));
        if (r.status() != 1 && channelType != 3) {
            throw new IllegalStateException("造数失败：实名后状态 " + r.status());
        }
        return cardId;
    }

    protected CardEntity card(long cardId) {
        return jdbc.queryForObject("SELECT * FROM t_card WHERE id = ?", (rs, n) -> {
            CardEntity c = new CardEntity();
            c.setId(rs.getLong("id"));
            c.setCardNo(rs.getString("card_no"));
            c.setProductId(rs.getLong("product_id"));
            c.setOrderId(rs.getObject("order_id") == null ? null : rs.getLong("order_id"));
            c.setSeqNo(rs.getInt("seq_no"));
            c.setChannelType(rs.getInt("channel_type"));
            c.setSourceType(rs.getInt("source_type"));
            c.setHolderId(rs.getObject("holder_id") == null ? null : rs.getLong("holder_id"));
            c.setStatus(rs.getInt("status"));
            c.setRealnameDeadline(rs.getDate("realname_deadline") == null ? null : rs.getDate("realname_deadline").toLocalDate());
            c.setStartDate(rs.getDate("start_date") == null ? null : rs.getDate("start_date").toLocalDate());
            c.setExpireDate(rs.getDate("expire_date") == null ? null : rs.getDate("expire_date").toLocalDate());
            c.setActivateTime(rs.getTimestamp("activate_time") == null ? null : rs.getTimestamp("activate_time").toLocalDateTime());
            c.setVerifyCount(rs.getInt("verify_count"));
            c.setFreezeReason(rs.getString("freeze_reason"));
            c.setVersion(rs.getInt("version"));
            return c;
        }, cardId);
    }

    /** 已提交事务里执行无返回值的操作（SPI 调用 / 定时任务逻辑等：生产里它们没有外层事务，自成事务）。 */
    protected void inCommitted(ThrowingRunnable runnable) throws Exception {
        inNewTransaction(() -> {
            runnable.run();
            return null;
        });
    }

    @FunctionalInterface
    public interface ThrowingRunnable {
        void run() throws Exception;
    }

    protected static BigDecimal bd(String v) {
        return new BigDecimal(v);
    }

    /** JDBC 读出的 JSON 列转字符串（驱动可能返回 byte[]）。 */
    protected static String json(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof byte[] bytes) {
            return new String(bytes, java.nio.charset.StandardCharsets.UTF_8);
        }
        return String.valueOf(value);
    }
}

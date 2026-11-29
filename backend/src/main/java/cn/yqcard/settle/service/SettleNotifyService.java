package cn.yqcard.settle.service;

import cn.yqcard.common.Yq;
import cn.yqcard.framework.spi.MerchantSpi;
import cn.yqcard.platform.notify.NotifyService;
import cn.yqcard.settle.SettleConsts;
import cn.yqcard.settle.entity.SettleStatementEntity;
import org.springframework.stereotype.Service;

import java.util.Optional;

/**
 * 结算相关通知（文案见文档附录 D.1 / 5.10）。本期短信与告警均为 mock，只写 t_notify_log。
 *
 * <p>接收人：t_verify_account 没有手机号列，景区管理员的短信无法直达个人账号，这里以商户电话后 4 位
 * 作为接收人标识（日志里不留明文手机号）；接入真实通道时由核销域补齐管理员手机号即可，调用方不变。
 */
@Service
public class SettleNotifyService {

    /** 核销端结算对账页（V7）的路由，短信链接直达 */
    static final String VERIFY_H5_SETTLE_PATH = "/settle/";

    private final NotifyService notifyService;
    private final MerchantSpi merchantSpi;

    public SettleNotifyService(NotifyService notifyService, MerchantSpi merchantSpi) {
        this.notifyService = notifyService;
        this.merchantSpi = merchantSpi;
    }

    /** 结算单发出（财务确认封顶核减 → 待确认）。 */
    public void statementPending(SettleStatementEntity st) {
        String content = "【阳泉文旅卡】" + st.getMerchantName() + " 您好，" + st.getSettleMonth()
                + " 结算单已生成，应结 " + amount(st) + " 元，请于 " + st.getConfirmDeadline()
                + " 前在核销端确认或提异议：" + url(st);
        notifyService.sms(SettleConsts.SCENE_PENDING, receiver(st), content, SettleConsts.TARGET_STATEMENT,
                String.valueOf(st.getId()));
    }

    /** 结算单重出（红字冲减后回到待确认）。 */
    public void statementReissued(SettleStatementEntity st) {
        String content = "【阳泉文旅卡】" + st.getMerchantName() + " 您好，" + st.getSettleMonth()
                + " 结算单已按复核结果重出，应结 " + amount(st) + " 元，请于 " + st.getConfirmDeadline()
                + " 前确认：" + url(st);
        notifyService.sms(SettleConsts.SCENE_REISSUED, receiver(st), content, SettleConsts.TARGET_STATEMENT,
                String.valueOf(st.getId()));
    }

    /** 每月 remind_day 10:00 的确认提醒。 */
    public void statementRemind(SettleStatementEntity st) {
        String content = "【阳泉文旅卡】" + st.getMerchantName() + " 您好，" + st.getSettleMonth()
                + " 结算单尚待确认，应结 " + amount(st) + " 元，请于 " + st.getConfirmDeadline()
                + " 前在核销端确认或提异议：" + url(st);
        notifyService.sms(SettleConsts.SCENE_REMIND, receiver(st), content, SettleConsts.TARGET_STATEMENT,
                String.valueOf(st.getId()));
    }

    /** 景区提异议 → 通知运营复核（运营没有 openid，走运营告警通道）。 */
    public void objectionRaised(SettleStatementEntity st, String reason) {
        String detail = st.getMerchantName() + " " + st.getSettleMonth() + " 结算单（id=" + st.getId()
                + "，已复核 " + st.getReviewRounds() + " 轮）提异议：" + reason;
        notifyService.alert(SettleConsts.ALERT_OBJECTION, detail);
    }

    /** 出单失败告警。 */
    public void generateFailed(String month, long merchantId, String error) {
        notifyService.alert(SettleConsts.ALERT_GENERATE_FAILED,
                "结算出单失败：" + month + " 商户 " + merchantId + "：" + error);
    }

    private static String amount(SettleStatementEntity st) {
        return st.getPayableAmount() == null ? "0.00" : st.getPayableAmount().toPlainString();
    }

    private static String url(SettleStatementEntity st) {
        return VERIFY_H5_SETTLE_PATH + st.getId();
    }

    private String receiver(SettleStatementEntity st) {
        Optional<String> phone = merchantSpi.findMerchant(st.getMerchantId()).map(m -> m.phone());
        String tail = phone.filter(p -> !p.isBlank()).map(p -> Yq.Masks.tail(p, 4)).orElse("");
        return "merchant:" + st.getMerchantId() + (tail.isEmpty() ? "" : "/" + tail);
    }
}

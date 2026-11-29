package cn.yqcard.card.service;

import cn.yqcard.card.entity.CardEntity;

import java.time.LocalDate;
import java.util.List;

/**
 * 卡实例生命周期与状态变更（文档 5.12 卡状态机）。实现类：card 模块的 CardServiceImpl（Worker card-core）；
 * card 模块的 Controller / 定时任务（Worker card-api-jobs）只依赖本接口。
 *
 * <p>约定：所有状态变更方法都带乐观锁 version（入参 version 与库里不一致抛 1001「数据已变更，请刷新后重试」）；
 * 状态不允许的操作抛 1001 并说明原因；成功后写审计（{@code AuditLogService.log}，按当前登录态记操作人）
 * 并发订阅消息 / 短信通知持卡人（{@code NotifyService}）。方法加入调用方事务（REQUIRED）。
 */
public interface CardService {

    /** 按 id 取卡；不存在抛 3001。 */
    CardEntity require(long cardId);

    /** 取卡并校验归属：本人 openid 绑定的卡，或本人订单（t_order.user_id = userId）下的待实名卡；否则抛 2002。 */
    CardEntity requireOwned(long cardId, long userId, String openid);

    /** 当前用户可见的全部卡（同 requireOwned 的口径），按「有效优先、到期日升序」排序。 */
    List<CardEntity> listVisible(long userId, String openid);

    /** 冻结：仅 status=1 → 3，写 freeze_reason；冻结不暂停有效期。reason 必填。 */
    void freeze(long cardId, int version, String reason);

    /** 解冻：3 → 1（expire_date >= 今天）/ 2（已过期）。 */
    void unfreeze(long cardId, int version, String reason);

    /** 延期：status ∈ {1 有效, 3 已冻结}，days 1~365，expire_date 顺延 days 天；其余状态抛 1001。 */
    void extend(long cardId, int version, int days, String reason);

    /**
     * 补发：旧卡置 6 已作废；生成新卡（同持卡人、同产品、同来源、同起算日 / 到期日、核销次数清零、新卡号）
     * 并返回新卡。仅 status ∈ {1, 3} 可补发。
     */
    CardEntity reissue(long cardId, int version, String reason);

    /**
     * 换绑：新持卡人（明文仅在本次调用内使用，禁止打日志 / 写审计）经格式校验与一证 N 张校验后替换 holder_id，
     * 有效期不变；超限抛 4001。需通过一证 N 张校验：新持卡人名下状态在 {1,3,5} 的卡数 &lt; card.per_id_limit
     * （本卡换绑后不再占旧持卡人名额）。通知新旧持卡人。
     */
    void rebind(long cardId, int version, String realName, String idCardNo, String mobile);

    /** 定时任务（每日 00:10）：status=1 且 expire_date &lt; today → 2；按日期分批、可重跑，返回处理条数。 */
    int markExpired(LocalDate today);

    /**
     * 定时任务（每日 02:10）：兑换码卡领取后超 90 天未实名 → status=6，并调 ChannelSpi.voidRedeemCodeByCard
     * 把兑换码置为已作废；写 logSystem 审计。幂等：卡不是待实名状态时直接返回。
     */
    void voidForUnrealname(long cardId, String reason);
}

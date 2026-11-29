package cn.yqcard.card.service;

import cn.yqcard.card.entity.CardHolderEntity;

import java.time.LocalDate;
import java.util.List;

/**
 * 实名（持卡人）域。实现类：HolderServiceImpl（Worker card-core）；card 模块的 Controller 只依赖本接口。
 */
public interface HolderService {

    /**
     * 实名并激活（文档 5.4）。
     * <ol>
     *   <li>校验卡归属（requireOwned 口径，不属于本人抛 2002）、卡 status=0（已退款 3013 / 已作废 3012 / 其余 1001）；</li>
     *   <li>格式校验：姓名、身份证（含校验位）→ 4002，手机号 → 1001；</li>
     *   <li>按 id_card_hash 锁实名行（不存在则先插入，靠唯一索引防并发，冲突回滚后重试一次）；</li>
     *   <li>一证 N 张：该证件名下状态在 {1,3,5} 的卡数 ≥ card.per_id_limit → 4001；学生卡（channel_type=3）
     *       另要求同一证件名下没有其他学生卡占名额 → 1001「同一证件限 1 张学生卡」；</li>
     *   <li>更新卡（乐观锁）：市民 / 工会卡 0 → 1，start_date=今天、expire_date=今天+364、activate_time=now；
     *       学生卡 0 → 5（审核中），同时把实名行 verify_status 置 0，起算日留待审核通过时写入；</li>
     *   <li>实名行写回姓名 / 手机号明文加密、openid、auth_status=1、auth_time=now；</li>
     *   <li>发「激活成功」订阅消息（学生卡发「待上传学生证」提示亦可）。</li>
     * </ol>
     * 明文只在本方法内使用，禁止打日志、禁止写审计。
     */
    RealnameResult realname(long cardId, long userId, String openid, RealnameCmd cmd);

    /** 实名行；不存在返回 null。 */
    CardHolderEntity findHolder(long holderId);

    /** 绑定了该 openid 的实名行（一个微信可能对应多个实名，按 update_time 倒序）；没有返回空列表。 */
    List<CardHolderEntity> listByOpenid(String openid);

    /** 实名入参（明文，toString 已屏蔽）。 */
    record RealnameCmd(String realName, String idCardNo, String mobile) {
        @Override
        public String toString() {
            return "RealnameCmd[***]";
        }
    }

    /**
     * 实名结果。
     *
     * @param status            卡状态（1 有效 / 5 审核中）
     * @param startDate         起算日（学生卡为 null，审核通过时写入）
     * @param expireDate        到期日（学生卡为 null）
     * @param needStudentVerify 是否需要上传学生证
     */
    record RealnameResult(int status, LocalDate startDate, LocalDate expireDate, boolean needStudentVerify) {
    }
}

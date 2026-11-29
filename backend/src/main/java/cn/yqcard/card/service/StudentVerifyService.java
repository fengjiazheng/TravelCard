package cn.yqcard.card.service;

import java.util.List;

/**
 * 学生证审核（文档 5.4.3）。实现类：StudentVerifyServiceImpl（Worker card-core）；
 * 后台批量审核接口（Worker card-api-jobs）只依赖本接口。
 */
public interface StudentVerifyService {

    /**
     * 持卡人上传学生证照片：卡须为本人（不属于本人抛 2002）、channel_type=3、status=5 且实名行 verify_status != 2
     * （已驳回不可再传，抛 1001）；置 verify_status=0、verify_img=逗号拼接的 URL。imageUrls 1~2 个。
     */
    void submitImages(long cardId, long userId, String openid, List<String> imageUrls);

    /**
     * 批量通过（B5）：每个持卡人独立事务 —— 其名下 status=5 的学生卡置 1，start_date=今天、expire_date=今天+364，
     * 实名行 verify_status=1、verify_time=now；逐条写审计；发订阅消息 + 短信。
     * 失败（持卡人不存在 / 没有审核中的卡）不影响其他项，原因收进 failed。
     */
    BatchVerifyResult pass(List<Long> holderIds);

    /**
     * 批量驳回（B5）：reason 必填（1~100 字）；实名行 verify_status=2、verify_reject_reason、verify_time=now，
     * 卡保持 status=5；逐条写审计；通知用户 7 天内二选一（订阅消息 + 短信，截止日 = 现在 + student.decide_days）。
     */
    BatchVerifyResult reject(List<Long> holderIds, String reason);

    /** 批量审核结果。 */
    record BatchVerifyResult(int success, List<FailedHolder> failed) {
    }

    /** 单条失败原因。 */
    record FailedHolder(long holderId, String reason) {
    }
}

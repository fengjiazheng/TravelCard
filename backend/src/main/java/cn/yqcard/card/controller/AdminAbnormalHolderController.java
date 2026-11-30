package cn.yqcard.card.controller;

import cn.yqcard.card.admin.AbnormalHolderService;
import cn.yqcard.card.vo.CardVos.AbnormalHolderVo;
import cn.yqcard.card.vo.CardVos.DeleteCompleteVo;
import cn.yqcard.common.ApiResponse;
import cn.yqcard.common.PageResult;
import cn.yqcard.framework.security.RequireAdminRole;
import cn.yqcard.platform.admin.AdminUserService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** 后台实名审核（B5）的「异常实名」页签（第五轮契约 A）：撤回授权 / 删除申请中的持卡人列表、办结删除。 */
@RestController
@RequestMapping("/api/v1/admin/holders")
@RequireAdminRole({AdminUserService.ROLE_OPERATOR})
public class AdminAbnormalHolderController {
    private final AbnormalHolderService service;

    public AdminAbnormalHolderController(AbnormalHolderService service) {
        this.service = service;
    }

    /** A1 列表：kind 不传看全部，1 只看撤回授权，2 只看删除申请。 */
    @GetMapping("/abnormal")
    public ApiResponse<PageResult<AbnormalHolderVo>> list(@RequestParam(required = false) Integer kind,
                                                          @RequestParam(required = false) Long pageNo,
                                                          @RequestParam(required = false) Long pageSize) {
        return ApiResponse.ok(service.page(kind, pageNo, pageSize));
    }

    /** A2 办结删除：实名信息匿名化；请求体可空，remark 进审计备注。 */
    @PostMapping("/{holderId}/delete-complete")
    public ApiResponse<DeleteCompleteVo> deleteComplete(@PathVariable("holderId") long holderId,
                                                        @RequestBody(required = false) DeleteCompleteReq req) {
        return ApiResponse.ok(service.deleteComplete(holderId, req == null ? null : req.remark()));
    }

    /** 办结删除入参。 */
    public record DeleteCompleteReq(String remark) {
    }
}

package cn.yqcard.card.controller;

import cn.yqcard.card.admin.HolderVerifyQueryService;
import cn.yqcard.card.dto.CardDtos.BatchVerifyReq;
import cn.yqcard.card.service.StudentVerifyService;
import cn.yqcard.card.vo.CardVos.BatchVerifyVo;
import cn.yqcard.card.vo.CardVos.HolderVerifyVo;
import cn.yqcard.common.ApiResponse;
import cn.yqcard.common.BizException;
import cn.yqcard.common.PageResult;
import cn.yqcard.framework.security.RequireAdminRole;
import cn.yqcard.platform.admin.AdminUserService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** 后台实名审核（B5）：#66 学生证待审列表、#67 批量通过 / 驳回。 */
@RestController
@RequestMapping("/api/v1/admin/holders/verify")
@RequireAdminRole({AdminUserService.ROLE_OPERATOR})
public class AdminHolderVerifyController {
    private final HolderVerifyQueryService queryService;
    private final StudentVerifyService studentVerifyService;

    public AdminHolderVerifyController(HolderVerifyQueryService queryService,
                                       StudentVerifyService studentVerifyService) {
        this.queryService = queryService;
        this.studentVerifyService = studentVerifyService;
    }

    /** #66 列表（verifyStatus 默认 0 待审）。 */
    @GetMapping
    public ApiResponse<PageResult<HolderVerifyVo>> list(@RequestParam(required = false) Integer verifyStatus,
                                                        @RequestParam(required = false) Long pageNo,
                                                        @RequestParam(required = false) Long pageSize) {
        return ApiResponse.ok(queryService.page(verifyStatus, pageNo, pageSize));
    }

    /** #67 批量审核：每个持卡人独立事务，失败项收进 failed。 */
    @PostMapping("/batch")
    public ApiResponse<BatchVerifyVo> batch(@RequestBody BatchVerifyReq req) {
        if (req.holderIds() == null || req.holderIds().isEmpty()) {
            throw BizException.param("holderIds 必填");
        }
        List<Long> ids = req.holderIds();
        StudentVerifyService.BatchVerifyResult result = switch (req.action() == null ? "" : req.action()) {
            case "pass" -> studentVerifyService.pass(ids);
            case "reject" -> studentVerifyService.reject(ids, req.reason());
            default -> throw BizException.param("action 只能是 pass / reject");
        };
        return ApiResponse.ok(new BatchVerifyVo(result.success(), result.failed()));
    }
}

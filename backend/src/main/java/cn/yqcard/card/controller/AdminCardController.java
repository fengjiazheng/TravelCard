package cn.yqcard.card.controller;

import cn.yqcard.card.CardStatus;
import cn.yqcard.card.admin.AdminCardQueryService;
import cn.yqcard.card.dto.CardDtos.CardActionReq;
import cn.yqcard.card.entity.CardEntity;
import cn.yqcard.card.service.CardService;
import cn.yqcard.card.vo.CardVos.AdminCardPageVo;
import cn.yqcard.card.vo.CardVos.CardActionVo;
import cn.yqcard.common.ApiResponse;
import cn.yqcard.common.BizException;
import cn.yqcard.common.Yq;
import cn.yqcard.framework.security.RequireAdminRole;
import cn.yqcard.platform.admin.AdminUserService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** 后台卡管理（B4）：#64 卡列表、#65 卡操作（冻结 / 解冻 / 延期 / 补发 / 换绑）。 */
@RestController
@RequestMapping("/api/v1/admin/cards")
@RequireAdminRole({AdminUserService.ROLE_OPERATOR})
public class AdminCardController {
    private final AdminCardQueryService queryService;
    private final CardService cardService;

    public AdminCardController(AdminCardQueryService queryService, CardService cardService) {
        this.queryService = queryService;
        this.cardService = cardService;
    }

    /** #64 卡列表（卡号默认只给后 4 位）+ 指标卡。 */
    @GetMapping
    public ApiResponse<AdminCardPageVo> list(@RequestParam(required = false) String cardNo,
                                             @RequestParam(required = false) String mobileTail,
                                             @RequestParam(required = false) String idCardTail,
                                             @RequestParam(required = false) Integer channelType,
                                             @RequestParam(required = false) Integer status,
                                             @RequestParam(required = false) String startDateFrom,
                                             @RequestParam(required = false) String startDateTo,
                                             @RequestParam(required = false) Long pageNo,
                                             @RequestParam(required = false) Long pageSize) {
        return ApiResponse.ok(queryService.page(cardNo, mobileTail, idCardTail, channelType, status,
                startDateFrom, startDateTo, pageNo, pageSize));
    }

    /** #65 卡操作：全部乐观锁（version 必填）+ 审计 + 通知持卡人。错误码由 Service 抛出。 */
    @PostMapping("/{id}/action")
    public ApiResponse<CardActionVo> action(@PathVariable("id") long id, @RequestBody CardActionReq req) {
        if (req.action() == null || req.action().isBlank()) {
            throw BizException.param("action 必填");
        }
        if (req.version() == null) {
            throw BizException.param("version 必填");
        }
        if (req.reason() == null || req.reason().isBlank()) {
            throw BizException.param("reason 必填");
        }
        int version = req.version();
        CardActionVo result = switch (req.action()) {
            case "freeze" -> {
                cardService.freeze(id, version, req.reason());
                yield new CardActionVo(true, CardStatus.FROZEN, null, null);
            }
            case "unfreeze" -> {
                cardService.unfreeze(id, version, req.reason());
                yield new CardActionVo(true, cardService.require(id).getStatus(), null, null);
            }
            case "extend" -> {
                if (req.days() == null) {
                    throw BizException.param("延期须填写 days");
                }
                cardService.extend(id, version, req.days(), req.reason());
                yield new CardActionVo(true, cardService.require(id).getStatus(), null, null);
            }
            case "reissue" -> {
                CardEntity fresh = cardService.reissue(id, version, req.reason());
                yield new CardActionVo(true, fresh.getStatus(), fresh.getId(), Yq.Masks.tail(fresh.getCardNo(), 4));
            }
            case "rebind" -> {
                if (req.newHolder() == null) {
                    throw BizException.param("换绑须填写 newHolder");
                }
                cardService.rebind(id, version, req.newHolder().realName(), req.newHolder().idCardNo(),
                        req.newHolder().mobile());
                yield new CardActionVo(true, cardService.require(id).getStatus(), null, null);
            }
            default -> throw BizException.param("action 只能是 freeze / unfreeze / extend / reissue / rebind");
        };
        return ApiResponse.ok(result);
    }
}

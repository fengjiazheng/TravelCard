package cn.yqcard.verify.controller;

import cn.yqcard.common.ApiResponse;
import cn.yqcard.common.PageQuery;
import cn.yqcard.framework.security.AuthContext;
import cn.yqcard.framework.security.UserPrincipal;
import cn.yqcard.framework.spi.SpiModels.CardBrief;
import cn.yqcard.verify.service.VerifyRecordService;
import cn.yqcard.verify.support.CardAccess;
import cn.yqcard.verify.vo.VerifyRecordVos.CardRecordPageVo;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 持卡人端 · 我的核销记录（接口 #15，GET /api/v1/cards/{id}/records?pageNo&pageSize，持卡人 token；文档 4.1 U9）。
 * 该卡全部记录（有效 + 已撤销）按时间倒序分页，附 summary；不展示金额。
 */
@RestController
public class CardRecordController {
    private final CardAccess cardAccess;
    private final VerifyRecordService recordService;

    public CardRecordController(CardAccess cardAccess, VerifyRecordService recordService) {
        this.cardAccess = cardAccess;
        this.recordService = recordService;
    }

    @GetMapping("/api/v1/cards/{id}/records")
    public ApiResponse<CardRecordPageVo> records(@PathVariable long id,
                                                 @RequestParam(required = false) Long pageNo,
                                                 @RequestParam(required = false) Long pageSize) {
        UserPrincipal user = AuthContext.user();
        CardBrief card = cardAccess.requireOwnedCard(id, user);
        PageQuery page = PageQuery.of(pageNo, pageSize);
        return ApiResponse.ok(recordService.cardRecords(card.id(), card.productId(), page.pageNo(), page.pageSize()));
    }
}

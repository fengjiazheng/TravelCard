package cn.yqcard.card.controller;

import cn.yqcard.card.service.CardViewService;
import cn.yqcard.card.vo.CardVos.CardDetailVo;
import cn.yqcard.card.vo.CardVos.CardSummaryVo;
import cn.yqcard.common.ApiResponse;
import cn.yqcard.framework.security.AuthContext;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** 用户端：#12 卡包、#13 卡详情（持卡人 token）。 */
@RestController
@RequestMapping("/api/v1/cards")
public class CardQueryController {
    private final CardViewService cardViewService;

    public CardQueryController(CardViewService cardViewService) {
        this.cardViewService = cardViewService;
    }

    /** #12 当前用户可见的卡。 */
    @GetMapping
    public ApiResponse<List<CardSummaryVo>> list() {
        var user = AuthContext.user();
        return ApiResponse.ok(cardViewService.list(user.userId(), user.openid()));
    }

    /** #13 卡详情（非本人 2002）。 */
    @GetMapping("/{id}")
    public ApiResponse<CardDetailVo> detail(@PathVariable("id") long id) {
        var user = AuthContext.user();
        return ApiResponse.ok(cardViewService.detail(id, user.userId(), user.openid()));
    }
}

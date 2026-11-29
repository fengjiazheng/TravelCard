package cn.yqcard.verify.controller;

import cn.yqcard.common.ApiResponse;
import cn.yqcard.verify.service.MerchantService;
import cn.yqcard.verify.vo.MerchantVos.MerchantDetailVo;
import cn.yqcard.verify.vo.MerchantVos.MerchantListVo;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 持卡人端景区接口（公开，无需登录；AuthFilter 已放行 GET /api/v1/merchants**）。
 *
 * <ul>
 *   <li>#17 GET /api/v1/merchants?keyword=&region=&top= → { list, regions }</li>
 *   <li>#18 GET /api/v1/merchants/{id} → 景区详情 + benefit（不含结算单价）</li>
 * </ul>
 */
@RestController
@RequestMapping("/api/v1/merchants")
public class MerchantController {
    private final MerchantService merchantService;

    public MerchantController(MerchantService merchantService) {
        this.merchantService = merchantService;
    }

    /** #17 景区列表（U1 首页取前 N 家、U7 景区列表）。 */
    @GetMapping
    public ApiResponse<MerchantListVo> list(@RequestParam(required = false) String keyword,
                                            @RequestParam(required = false) String region,
                                            @RequestParam(required = false) Integer top) {
        return ApiResponse.ok(merchantService.listPublic(keyword, region, top));
    }

    /** #18 景区详情（U8）。 */
    @GetMapping("/{id}")
    public ApiResponse<MerchantDetailVo> detail(@PathVariable long id) {
        return ApiResponse.ok(merchantService.detailPublic(id));
    }
}

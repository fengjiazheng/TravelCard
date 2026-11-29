package cn.yqcard.trade.product;

import cn.yqcard.common.ApiResponse;
import cn.yqcard.common.PageResult;
import cn.yqcard.framework.security.RequireAdminRole;
import cn.yqcard.platform.admin.AdminUserService;
import cn.yqcard.trade.product.dto.ProductDtos.SavePriceRuleReq;
import cn.yqcard.trade.product.dto.ProductDtos.SaveProductReq;
import cn.yqcard.trade.product.vo.ProductVos.AdminPriceRuleVo;
import cn.yqcard.trade.product.vo.ProductVos.AdminProductVo;
import cn.yqcard.trade.product.vo.ProductVos.ProductCreatedVo;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/** 后台卡产品与价格规则（#51~#55）。类上要求运营角色，超管恒通过。 */
@RestController
@RequireAdminRole({AdminUserService.ROLE_OPERATOR})
public class AdminProductController {
    private final ProductAdminService productService;
    private final PriceRuleAdminService priceRuleService;

    public AdminProductController(ProductAdminService productService, PriceRuleAdminService priceRuleService) {
        this.productService = productService;
        this.priceRuleService = priceRuleService;
    }

    /** #51 产品列表（分页，status 可选）。 */
    @GetMapping("/api/v1/admin/products")
    public ApiResponse<PageResult<AdminProductVo>> products(@RequestParam(required = false) Integer status,
                                                            @RequestParam(required = false) Long pageNo,
                                                            @RequestParam(required = false) Long pageSize) {
        return ApiResponse.ok(productService.page(status, pageNo, pageSize));
    }

    /** #52 新增产品（同时在替身商品表建一行，goods_id 回填）。 */
    @PostMapping("/api/v1/admin/products")
    public ApiResponse<ProductCreatedVo> create(@RequestBody SaveProductReq req) {
        return ApiResponse.ok(productService.create(req));
    }

    /** #53 编辑产品（含上下架）。 */
    @PutMapping("/api/v1/admin/products/{id}")
    public ApiResponse<Map<String, Object>> update(@PathVariable("id") long id, @RequestBody SaveProductReq req) {
        productService.update(id, req);
        return ApiResponse.ok(Map.of("ok", true));
    }

    /** #54 价格规则列表（productId 可选，不限状态）。 */
    @GetMapping("/api/v1/admin/price-rules")
    public ApiResponse<List<AdminPriceRuleVo>> priceRules(@RequestParam(required = false) Long productId) {
        return ApiResponse.ok(priceRuleService.list(productId));
    }

    /** #55 新增 / 编辑价格规则。 */
    @PostMapping("/api/v1/admin/price-rules")
    public ApiResponse<Map<String, Object>> savePriceRule(@RequestBody SavePriceRuleReq req) {
        priceRuleService.save(req);
        return ApiResponse.ok(Map.of("ok", true));
    }
}

package cn.yqcard.trade.product;

import cn.yqcard.common.ApiResponse;
import cn.yqcard.trade.product.vo.ProductVos.ProductDetailVo;
import cn.yqcard.trade.product.vo.ProductVos.ProductSummaryVo;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** 用户端产品接口（公开 GET，AuthFilter 对 /api/v1/products 的 GET 免登录）。 */
@RestController
@RequestMapping("/api/v1/products")
public class ProductController {
    private final ProductUserService service;

    public ProductController(ProductUserService service) {
        this.service = service;
    }

    /** #2 产品列表。 */
    @GetMapping
    public ApiResponse<List<ProductSummaryVo>> list() {
        return ApiResponse.ok(service.listOnShelf());
    }

    /** #3 产品详情（含权益景区）。 */
    @GetMapping("/{id}")
    public ApiResponse<ProductDetailVo> detail(@PathVariable("id") long id) {
        return ApiResponse.ok(service.detail(id));
    }
}

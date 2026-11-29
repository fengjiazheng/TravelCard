package cn.yqcard.settle.controller;

import cn.yqcard.common.ApiResponse;
import cn.yqcard.common.BizException;
import cn.yqcard.common.PageResult;
import cn.yqcard.framework.security.AuthContext;
import cn.yqcard.framework.security.RequireVerifyRole;
import cn.yqcard.settle.dto.SettleActionRequest;
import cn.yqcard.settle.dto.SettleObjectionRequest;
import cn.yqcard.settle.service.SettleExportService;
import cn.yqcard.settle.service.SettleScenicService;
import cn.yqcard.settle.service.SettleStatementService;
import cn.yqcard.settle.vo.SettleItemVo;
import cn.yqcard.settle.vo.SettleStatementVo;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * 景区端结算对账（文档 7.2.2 #31~#36）。路径 /api/v1/settle/statements，核销端 token，
 * 仅景区管理员（{@link RequireVerifyRole}(2)）；商户 id 一律取 JWT，不信任入参。
 */
@RestController
@RequestMapping("/api/v1/settle/statements")
@RequireVerifyRole(2)
public class SettleScenicController {

    private static final MediaType XLSX = MediaType.parseMediaType(
            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");

    private final SettleScenicService scenic;
    private final SettleStatementService statements;
    private final SettleExportService exports;

    public SettleScenicController(SettleScenicService scenic, SettleStatementService statements,
                                  SettleExportService exports) {
        this.scenic = scenic;
        this.statements = statements;
        this.exports = exports;
    }

    /** #31 本景区结算单列表（不含草稿）。 */
    @GetMapping
    public ApiResponse<List<SettleStatementVo>> list() {
        return ApiResponse.ok(scenic.list(merchantId()));
    }

    /** #32 结算单详情。 */
    @GetMapping("/{id}")
    public ApiResponse<SettleStatementVo> detail(@PathVariable long id) {
        return ApiResponse.ok(scenic.detail(merchantId(), id));
    }

    /** #33 结算明细分页；itemType 可选（1 核销明细 2 红字冲减 3 封顶核减）。 */
    @GetMapping("/{id}/items")
    public ApiResponse<PageResult<SettleItemVo>> items(@PathVariable long id,
                                                       @RequestParam(required = false) Integer itemType,
                                                       @RequestParam(required = false) Long pageNo,
                                                       @RequestParam(required = false) Long pageSize) {
        if (itemType != null && (itemType < 1 || itemType > 3)) {
            throw BizException.param("itemType 只能是 1 / 2 / 3");
        }
        return ApiResponse.ok(scenic.items(merchantId(), id, itemType, pageNo, pageSize));
    }

    /** #34 下载对账明细（xlsx 文件流）。 */
    @GetMapping("/{id}/export")
    public ResponseEntity<byte[]> export(@PathVariable long id) {
        long merchantId = merchantId();
        scenic.detail(merchantId, id);
        SettleExportService.SettleExportFile file = exports.build(statements.require(id));
        return ResponseEntity.ok()
                .contentType(XLSX)
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment()
                        .filename(file.fileName(), StandardCharsets.UTF_8).build().toString())
                .body(file.content());
    }

    /** #35 确认结算单。 */
    @PostMapping("/{id}/confirm")
    public ApiResponse<SettleStatementVo> confirm(@PathVariable long id, @RequestBody SettleActionRequest req) {
        return ApiResponse.ok(scenic.confirm(merchantId(), id, req == null ? null : req.requestId()));
    }

    /** #36 提异议。 */
    @PostMapping("/{id}/objection")
    public ApiResponse<SettleStatementVo> objection(@PathVariable long id, @RequestBody SettleObjectionRequest req) {
        return ApiResponse.ok(scenic.objection(merchantId(), id, req));
    }

    private static long merchantId() {
        return AuthContext.verify().merchantId();
    }
}

package cn.yqcard.settle.controller;

import cn.yqcard.common.ApiResponse;
import cn.yqcard.common.BizException;
import cn.yqcard.framework.security.RequireAdminRole;
import cn.yqcard.platform.admin.AdminUserService;
import cn.yqcard.settle.dto.SettleActionRequest;
import cn.yqcard.settle.dto.SettleCapRequest;
import cn.yqcard.settle.dto.SettleGenerateRequest;
import cn.yqcard.settle.dto.SettlePayRequest;
import cn.yqcard.settle.entity.SettleStatementEntity;
import cn.yqcard.settle.service.SettleExportService;
import cn.yqcard.settle.service.SettleStatementService;
import cn.yqcard.settle.vo.SettlePreviewVo;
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
import java.util.Map;

/**
 * 后台结算管理（文档 7.2.4 #79~#84）。路径 /api/v1/admin/settle，后台 token；
 * 角色由 {@link RequireAdminRole} 细分（超管恒通过）。
 */
@RestController
@RequestMapping("/api/v1/admin/settle")
public class SettleAdminController {

    private static final MediaType XLSX = MediaType.parseMediaType(
            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");

    private final SettleStatementService statements;
    private final SettleExportService exports;

    public SettleAdminController(SettleStatementService statements, SettleExportService exports) {
        this.statements = statements;
        this.exports = exports;
    }

    /** #79 结算预览：按商户汇总 + 超封顶清单 + 建议核减合计。 */
    @GetMapping("/preview")
    @RequireAdminRole({AdminUserService.ROLE_OPERATOR, AdminUserService.ROLE_FINANCE})
    public ApiResponse<SettlePreviewVo> preview(@RequestParam(required = false) String month) {
        if (month == null || month.isBlank()) {
            throw BizException.param("month 必填");
        }
        return ApiResponse.ok(statements.preview(month.trim()));
    }

    /** #80 生成结算单（草稿）；同月已存在的不重复生成。 */
    @PostMapping("/generate")
    @RequireAdminRole({AdminUserService.ROLE_OPERATOR, AdminUserService.ROLE_FINANCE})
    public ApiResponse<Map<String, Object>> generate(@RequestBody SettleGenerateRequest req) {
        SettleStatementService.requireRequestId(req == null ? null : req.requestId());
        if (req == null || req.month() == null || req.month().isBlank()) {
            throw BizException.param("month 必填");
        }
        String month = req.month().trim();
        int generated = statements.generate(month);
        return ApiResponse.ok(Map.of("month", month, "generated", generated));
    }

    /** #81 财务确认封顶核减（草稿 → 待确认）。 */
    @PostMapping("/statements/{id}/cap")
    @RequireAdminRole({AdminUserService.ROLE_FINANCE})
    public ApiResponse<SettleStatementVo> confirmCap(@PathVariable long id, @RequestBody SettleCapRequest req) {
        return ApiResponse.ok(statements.confirmCap(id, req));
    }

    /** #82 红字冲减重出单（有异议 → 待确认）。 */
    @PostMapping("/statements/{id}/regenerate")
    @RequireAdminRole({AdminUserService.ROLE_OPERATOR})
    public ApiResponse<SettleStatementVo> regenerate(@PathVariable long id, @RequestBody SettleActionRequest req) {
        return ApiResponse.ok(statements.regenerate(id, req == null ? null : req.requestId()));
    }

    /** #83 登记付款（已确认 → 已付款）。 */
    @PostMapping("/statements/{id}/pay")
    @RequireAdminRole({AdminUserService.ROLE_FINANCE})
    public ApiResponse<SettleStatementVo> pay(@PathVariable long id, @RequestBody SettlePayRequest req) {
        return ApiResponse.ok(statements.pay(id, req));
    }

    /** #84 导出结算明细（xlsx 文件流）。 */
    @GetMapping("/statements/{id}/export")
    @RequireAdminRole({AdminUserService.ROLE_OPERATOR, AdminUserService.ROLE_FINANCE})
    public ResponseEntity<byte[]> export(@PathVariable long id) {
        SettleStatementEntity st = statements.require(id);
        SettleExportService.SettleExportFile file = exports.build(st);
        return ResponseEntity.ok()
                .contentType(XLSX)
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment()
                        .filename(file.fileName(), StandardCharsets.UTF_8).build().toString())
                .body(file.content());
    }
}

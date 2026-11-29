package cn.yqcard.verify.controller;

import cn.yqcard.common.ApiResponse;
import cn.yqcard.framework.security.AuthContext;
import cn.yqcard.framework.security.VerifyPrincipal;
import cn.yqcard.verify.dto.VerifyRecordDtos.CancelDto;
import cn.yqcard.verify.service.VerifyRecordService;
import cn.yqcard.verify.vo.VerifyRecordVos.TodayRecordVo;
import cn.yqcard.verify.vo.VerifyRecordVos.VerifyStatsVo;
import jakarta.validation.Valid;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 核销端 · 撤销 / 当日记录 / 统计（检票员 / 景区管理员；文档 4.2 V5 / V6、7.2.2 #28~#30）。
 * merchantId / accountId / role 一律取 JWT；响应不含金额。
 */
@RestController
@RequestMapping("/api/v1/verify")
@Validated
public class VerifyRecordController {
    private final VerifyRecordService recordService;

    public VerifyRecordController(VerifyRecordService recordService) {
        this.recordService = recordService;
    }

    /** #28 撤销本人 10 分钟内的记录 → { ok: true, recordId }。 */
    @PostMapping("/{id}/cancel")
    public ApiResponse<Map<String, Object>> cancel(@PathVariable long id, @RequestBody @Valid CancelDto dto) {
        VerifyPrincipal principal = AuthContext.verify();
        long recordId = recordService.cancel(principal, id, dto.reason(), dto.remark(), dto.requestId());
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("ok", true);
        result.put("recordId", recordId);
        return ApiResponse.ok(result);
    }

    /** #29 当日记录：date 默认今天；all=true 仅景区管理员。 */
    @GetMapping("/records")
    public ApiResponse<List<TodayRecordVo>> records(@RequestParam(required = false) String date,
                                                    @RequestParam(defaultValue = "false") boolean all) {
        return ApiResponse.ok(recordService.todayRecords(AuthContext.verify(), date, all));
    }

    /** #30 统计：今日核销、今日撤销、本月核销。 */
    @GetMapping("/stats")
    public ApiResponse<VerifyStatsVo> stats() {
        return ApiResponse.ok(recordService.stats(AuthContext.verify()));
    }
}

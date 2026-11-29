package cn.yqcard.channel.roster;

import cn.yqcard.channel.roster.vo.RosterImportResultVo;
import cn.yqcard.common.ApiResponse;
import cn.yqcard.common.BizException;
import cn.yqcard.framework.security.AuthContext;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.UncheckedIOException;

/** 工会 H5 · 名单导入（文档 7.2.3 #46）：multipart file（xlsx）+ orderId。 */
@RestController
@RequestMapping("/api/v1/channel")
@Validated
public class RosterImportController {
    private final RosterImportService rosterImportService;

    public RosterImportController(RosterImportService rosterImportService) {
        this.rosterImportService = rosterImportService;
    }

    @PostMapping("/import")
    public ApiResponse<RosterImportResultVo> importRoster(@RequestParam(value = "file", required = false) MultipartFile file,
                                                           @RequestParam(required = false) Long orderId) {
        if (orderId == null) {
            throw BizException.param("缺少参数：orderId");
        }
        if (file == null || file.isEmpty()) {
            throw BizException.param("请上传名单文件");
        }
        byte[] bytes;
        try {
            bytes = file.getBytes();
        } catch (IOException e) {
            throw new UncheckedIOException("读取上传文件失败", e);
        }
        return ApiResponse.ok(rosterImportService.importRoster(AuthContext.channel().channelId(), orderId, bytes,
                file.getOriginalFilename()));
    }
}

package cn.yqcard.channel.roster;

import cn.yqcard.channel.roster.vo.RosterImportResultVo;
import cn.yqcard.common.ApiResponse;
import cn.yqcard.common.BizException;
import cn.yqcard.framework.security.AuthContext;
import cn.yqcard.platform.admin.AdminUserService;
import cn.yqcard.framework.security.RequireAdminRole;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.UncheckedIOException;

/** 后台 · 代操作名单导入（文档 7.2.4 #92，权限 O/S）：与 #46 共用一套服务。 */
@RestController
@RequestMapping("/api/v1/admin/channel-orders")
@Validated
@RequireAdminRole({AdminUserService.ROLE_OPERATOR})
public class RosterImportAdminController {
    private final RosterImportService rosterImportService;

    public RosterImportAdminController(RosterImportService rosterImportService) {
        this.rosterImportService = rosterImportService;
    }

    @PostMapping("/{id}/import")
    public ApiResponse<RosterImportResultVo> importRoster(@PathVariable long id,
                                                           @RequestParam(value = "file", required = false) MultipartFile file) {
        AuthContext.admin();
        if (file == null || file.isEmpty()) {
            throw BizException.param("请上传名单文件");
        }
        byte[] bytes;
        try {
            bytes = file.getBytes();
        } catch (IOException e) {
            throw new UncheckedIOException("读取上传文件失败", e);
        }
        return ApiResponse.ok(rosterImportService.importRoster(null, id, bytes, file.getOriginalFilename()));
    }
}

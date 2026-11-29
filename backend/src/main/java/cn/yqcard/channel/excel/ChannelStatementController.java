package cn.yqcard.channel.excel;

import cn.yqcard.framework.security.AuthContext;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 工会 H5 · 进度对账单导出（文档 7.2.3 #49）：xlsx 文件流，带「内部」水印。 */
@RestController
@RequestMapping("/api/v1/channel/orders")
@Validated
public class ChannelStatementController {
    private final ChannelStatementExportService exportService;

    public ChannelStatementController(ChannelStatementExportService exportService) {
        this.exportService = exportService;
    }

    @GetMapping("/{id}/statement/export")
    public void export(@PathVariable long id, HttpServletResponse response) {
        ChannelStatementExportService.StatementFile file = exportService.export(AuthContext.channel().channelId(), id);
        ExcelSupport.download(response, file.filename(), file.content());
    }
}

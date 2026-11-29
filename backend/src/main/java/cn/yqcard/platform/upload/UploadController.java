package cn.yqcard.platform.upload;

import cn.yqcard.common.ApiResponse;
import cn.yqcard.common.BizException;
import cn.yqcard.common.ErrorCode;
import cn.yqcard.framework.config.YqProperties;
import cn.yqcard.framework.security.AuthContext;
import cn.yqcard.framework.security.ChannelPrincipal;
import cn.yqcard.framework.security.Principal;
import cn.yqcard.framework.security.UserPrincipal;
import cn.yqcard.framework.security.VerifyPrincipal;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 文件上传统一入口（文档 7.2.5 #98）：POST /api/v1/upload。
 *
 * <p>四类登录态任一即可（AuthFilter 已按 token 的 audience 解析）；文件按 bizType 校验格式与大小后
 * 存到 yq.upload.dir（WebConfig 已把 /files/** 映射到该目录），返回 {url, expiresIn}。
 * 本期为本地存储：url 永久有效，expiresIn 返回 0 表示不过期；接入对象存储后改为签名链接。
 */
@RestController
@RequestMapping("/api/v1")
public class UploadController {

    /** 签名链接有效期（秒）；本地存储为永久，返回 0。 */
    static final long EXPIRES_IN_NEVER = 0;

    private static final Logger log = LoggerFactory.getLogger(UploadController.class);

    private final YqProperties properties;

    public UploadController(YqProperties properties) {
        this.properties = properties;
    }

    @PostMapping("/upload")
    public ApiResponse<Map<String, Object>> upload(@RequestParam("file") MultipartFile file,
                                                   @RequestParam("bizType") String bizType) {
        Principal principal = AuthContext.current();
        if (file == null || file.isEmpty()) {
            throw BizException.param("file 必填");
        }
        if (!UploadRules.known(bizType)) {
            throw BizException.param("bizType 只能是 " + String.join(" / ", UploadRules.knownTypes()));
        }
        String ext = UploadRules.check(bizType, file.getOriginalFilename(), file.getSize());
        String key = UploadRules.objectKey(bizType, ext);
        Path root = Path.of(properties.getUpload().getDir()).toAbsolutePath().normalize();
        Path target = root.resolve(key).normalize();
        if (!target.startsWith(root)) {
            throw BizException.param("文件路径非法");
        }
        try {
            byte[] head;
            try (java.io.InputStream in = file.getInputStream()) {
                head = in.readNBytes(12);
            }
            if (!UploadRules.contentMatches(ext, head)) {
                throw BizException.param("文件内容与扩展名不符");
            }
            Files.createDirectories(target.getParent());
            file.transferTo(target);
        } catch (IOException e) {
            log.error("上传落盘失败 bizType={} key={}", bizType, key, e);
            throw new BizException(ErrorCode.SYSTEM, "文件保存失败，请稍后重试");
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("url", "/files/" + key);
        result.put("expiresIn", EXPIRES_IN_NEVER);
        result.put("uploadedBy", principalType(principal));
        return ApiResponse.ok(result);
    }

    private static String principalType(Principal principal) {
        if (principal instanceof UserPrincipal) {
            return "user";
        }
        if (principal instanceof VerifyPrincipal) {
            return "verify";
        }
        if (principal instanceof ChannelPrincipal) {
            return "channel";
        }
        return "admin";
    }
}

package cn.yqcard.platform.upload;

import cn.yqcard.common.ApiResponse;
import cn.yqcard.common.ErrorCode;
import org.springframework.boot.autoconfigure.web.servlet.MultipartProperties;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.MultipartException;
import org.springframework.web.multipart.support.MissingServletRequestPartException;

/**
 * 上传相关的统一响应：
 * <ul>
 *   <li>容器在 multipart 解析阶段就拒绝超过 spring.servlet.multipart 上限的文件，请求到不了 Controller，
 *       这里把 {@link MaxUploadSizeExceededException} 转成文档约定的 1001（格式 / 大小不符），否则会落到兜底的 9001；</li>
 *   <li>multipart 请求缺少必需的 file 部分、或请求根本不是 multipart，Spring 抛的是
 *       {@link MissingServletRequestPartException} / {@link MultipartException}（不在 GlobalExceptionHandler
 *       的处理范围内），同样转成 1001。</li>
 * </ul>
 * 只处理这三个异常，其余异常仍由 GlobalExceptionHandler 处理。
 */
@RestControllerAdvice
@Order(Ordered.HIGHEST_PRECEDENCE)
public class UploadSizeLimitAdvice {

    private final MultipartProperties multipartProperties;

    public UploadSizeLimitAdvice(MultipartProperties multipartProperties) {
        this.multipartProperties = multipartProperties;
    }

    @ExceptionHandler(MaxUploadSizeExceededException.class)
    public ResponseEntity<ApiResponse<Void>> tooLarge(MaxUploadSizeExceededException e) {
        return ResponseEntity.ok(ApiResponse.fail(ErrorCode.PARAM,
                "上传文件超过大小限制（单文件最大 " + multipartProperties.getMaxFileSize().toMegabytes() + "MB）"));
    }

    @ExceptionHandler(MissingServletRequestPartException.class)
    public ResponseEntity<ApiResponse<Void>> missingPart(MissingServletRequestPartException e) {
        return ResponseEntity.ok(ApiResponse.fail(ErrorCode.PARAM, "缺少参数：" + e.getRequestPartName()));
    }

    /** 请求不是 multipart/form-data（例如用 JSON 调上传接口）。 */
    @ExceptionHandler(MultipartException.class)
    public ResponseEntity<ApiResponse<Void>> notMultipart(MultipartException e) {
        return ResponseEntity.ok(ApiResponse.fail(ErrorCode.PARAM, "请使用 multipart/form-data 上传文件"));
    }
}

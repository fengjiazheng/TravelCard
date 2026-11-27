package cn.yqcard.common;

import jakarta.validation.ConstraintViolationException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.BindException;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.servlet.resource.NoResourceFoundException;

/**
 * 所有接口统一返回 HTTP 200 + {@link ApiResponse}，错误靠 code 区分；
 * 只有路由不存在才返回 404（响应体仍是 ApiResponse 结构）。
 */
@RestControllerAdvice
public class GlobalExceptionHandler {
    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    @ExceptionHandler(BizException.class)
    public ResponseEntity<ApiResponse<Void>> biz(BizException e) {
        log.debug("BizException {} {}", e.code(), e.getMessage());
        return ResponseEntity.ok(ApiResponse.fail(e.errorCode(), e.getMessage()));
    }

    @ExceptionHandler({MethodArgumentNotValidException.class, BindException.class})
    public ResponseEntity<ApiResponse<Void>> validation(BindException e) {
        String detail = e.getBindingResult().getFieldErrors().stream()
                .map(GlobalExceptionHandler::describe)
                .distinct()
                .findFirst()
                .orElse("参数校验失败");
        return ResponseEntity.ok(ApiResponse.fail(ErrorCode.PARAM, detail));
    }

    @ExceptionHandler(ConstraintViolationException.class)
    public ResponseEntity<ApiResponse<Void>> constraint(ConstraintViolationException e) {
        return ResponseEntity.ok(ApiResponse.fail(ErrorCode.PARAM, e.getMessage()));
    }

    @ExceptionHandler(MissingServletRequestParameterException.class)
    public ResponseEntity<ApiResponse<Void>> missingParam(MissingServletRequestParameterException e) {
        return ResponseEntity.ok(ApiResponse.fail(ErrorCode.PARAM, "缺少参数：" + e.getParameterName()));
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ApiResponse<Void>> unreadable(HttpMessageNotReadableException e) {
        return ResponseEntity.ok(ApiResponse.fail(ErrorCode.PARAM, "请求体格式错误"));
    }

    /** 业务代码应自行捕获唯一键冲突并转成业务错误码；漏网的统一按 9001 返回并留日志。 */
    @ExceptionHandler(DuplicateKeyException.class)
    public ResponseEntity<ApiResponse<Void>> duplicate(DuplicateKeyException e) {
        log.warn("Duplicate key: {}", e.getMostSpecificCause().getMessage());
        return ResponseEntity.ok(ApiResponse.fail(ErrorCode.SYSTEM, "数据冲突，请刷新后重试"));
    }

    @ExceptionHandler(NoResourceFoundException.class)
    public ResponseEntity<ApiResponse<Void>> notFound(NoResourceFoundException e) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
                .body(ApiResponse.fail(404, "接口不存在：" + e.getResourcePath()));
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiResponse<Void>> unexpected(Exception e) {
        log.error("Unhandled exception traceId={}", MDC.get("traceId"), e);
        return ResponseEntity.ok(ApiResponse.fail(ErrorCode.SYSTEM, ErrorCode.SYSTEM.message()));
    }

    private static String describe(FieldError fe) {
        return fe.getField() + (fe.getDefaultMessage() == null ? " 不合法" : " " + fe.getDefaultMessage());
    }
}

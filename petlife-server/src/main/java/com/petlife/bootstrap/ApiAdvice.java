package com.petlife.bootstrap;

import com.petlife.common.*;
import org.slf4j.*;
import org.springframework.core.MethodParameter;
import org.springframework.dao.*;
import org.springframework.http.*;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.http.server.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.mvc.method.annotation.ResponseBodyAdvice;

@RestControllerAdvice
public class ApiAdvice implements ResponseBodyAdvice<Object> {
  private static final Logger log = LoggerFactory.getLogger(ApiAdvice.class);

  public boolean supports(MethodParameter p, Class<? extends HttpMessageConverter<?>> type) {
    return true;
  }

  public Object beforeBodyWrite(
      Object body,
      MethodParameter p,
      MediaType type,
      Class<? extends HttpMessageConverter<?>> c,
      ServerHttpRequest req,
      ServerHttpResponse res) {
    if (body instanceof ApiResponse<?> r)
      return new ApiResponse<>(r.code(), r.message(), wire(r.data()), MDC.get("traceId"));
    return body;
  }

  @ExceptionHandler(BusinessException.class)
  ResponseEntity<?> business(BusinessException ex) {
    return ResponseEntity.status(ex.status()).body(new ApiResponse<>(ex.code(), ex.getMessage(), wire(ex.details()), MDC.get("traceId")));
  }

  @ExceptionHandler({
    MethodArgumentNotValidException.class,
    HttpMessageNotReadableException.class,
    MethodArgumentTypeMismatchException.class,
    jakarta.validation.ConstraintViolationException.class,
    IllegalArgumentException.class
  })
  ResponseEntity<?> invalid(Exception ex) {
    return error(400, "VALIDATION_ERROR", "请求格式或字段不合法");
  }

  @ExceptionHandler({
    org.springframework.web.bind.MissingRequestHeaderException.class,
    org.springframework.web.bind.MissingServletRequestParameterException.class,
    org.springframework.web.multipart.MaxUploadSizeExceededException.class
  })
  ResponseEntity<?> missingInput(Exception ex) {
    return error(400, "VALIDATION_ERROR", "缺少必填参数或上传过大");
  }

  @ExceptionHandler(DuplicateKeyException.class)
  ResponseEntity<?> duplicate(Exception ex) {
    return error(409, "DUPLICATE_RESOURCE", "重复资源或业务操作");
  }

  @ExceptionHandler(DataAccessException.class)
  ResponseEntity<?> database(Exception ex) {
    log.error("Database operation failed, trace={}", MDC.get("traceId"), ex);
    return error(503, "DEPENDENCY_UNAVAILABLE", "数据库操作失败，请稍后重试");
  }

  @ExceptionHandler(Exception.class)
  ResponseEntity<?> unexpected(Exception ex, WebRequest req) {
    log.error("Unexpected error, trace={}", MDC.get("traceId"), ex);
    return error(500, "INTERNAL_ERROR", "服务处理异常");
  }

  private ResponseEntity<?> error(int status, String code, String message) {
    return ResponseEntity.status(status)
        .body(new ApiResponse<>(code, message, null, MDC.get("traceId")));
  }

  private Object wire(Object value) {
    if (value instanceof java.util.Map<?, ?> map) {
      var result = new java.util.LinkedHashMap<String, Object>();
      map.forEach((k, v) -> result.put(camel(k.toString()), wire(v)));
      return result;
    }
    if (value instanceof java.util.List<?> list) return list.stream().map(this::wire).toList();
    return value;
  }

  private String camel(String key) {
    var result = new StringBuilder();
    boolean upper = false;
    for (char c : key.toCharArray()) {
      if (c == '_') {
        upper = true;
      } else {
        result.append(upper ? Character.toUpperCase(c) : c);
        upper = false;
      }
    }
    return result.toString();
  }
}

package com.petlife.common;

public record ApiResponse<T>(String code, String message, T data, String traceId) {
  public static <T> ApiResponse<T> ok(T data) {
    return new ApiResponse<>("OK", "成功", data, null);
  }
}

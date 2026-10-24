package com.petlife.common;

public class BusinessException extends RuntimeException {
  private final int status;
  private final String code;
  private Object details;

  public BusinessException withDetails(Object details) { this.details = details; return this; }
  public Object details() { return details; }

  public BusinessException(int status, String code, String message) {
    super(message);
    this.status = status;
    this.code = code;
  }

  public int status() {
    return status;
  }

  public String code() {
    return code;
  }

  public static BusinessException conflict(String code, String message) {
    return new BusinessException(409, code, message);
  }

  public static BusinessException missing() {
    return new BusinessException(404, "RESOURCE_NOT_FOUND", "资源不存在");
  }

  public static void require(boolean condition, String code, String message) {
    if (!condition) throw conflict(code, message);
  }
}

package com.petlife.identity;

import com.petlife.common.BusinessException;
import java.nio.charset.StandardCharsets;

public final class PasswordPolicy {
  private PasswordPolicy() {}
  public static void validate(String password) {
    if (password == null || password.length() < 8 || password.length() > 64 || password.getBytes(StandardCharsets.UTF_8).length > 72)
      throw new BusinessException(400, "VALIDATION_ERROR", "密码需 8～64 字符且 UTF-8 不超过 72 字节");
  }
}

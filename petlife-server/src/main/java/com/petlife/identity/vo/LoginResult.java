package com.petlife.identity.vo;

/** Login response deliberately excludes the password hash. */
public record LoginResult(String accessToken, int expiresIn, AccountSummary account) {
  public record AccountSummary(Long id, String nickname, String role) {}
}

package com.petlife.identity;

public record Actor(long id, String role, int tokenVersion) {
  public boolean merchant() {
    return "MERCHANT".equals(role);
  }
}

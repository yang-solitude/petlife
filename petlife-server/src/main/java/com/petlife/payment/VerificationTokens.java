package com.petlife.payment;

import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.*;
import javax.crypto.*;
import javax.crypto.spec.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
public class VerificationTokens {
  private final SecretKeySpec key;
  private final SecureRandom random = new SecureRandom();

  public VerificationTokens(@Value("${petlife.verification-key}") String encoded) {
    byte[] bytes;
    try {
      bytes = Base64.getDecoder().decode(encoded);
    } catch (IllegalArgumentException ex) {
      throw new IllegalStateException(
          "VERIFICATION_ENCRYPTION_KEY must be base64 of 32 random bytes");
    }
    if (bytes.length != 32)
      throw new IllegalStateException("VERIFICATION_ENCRYPTION_KEY must contain 32 bytes");
    key = new SecretKeySpec(bytes, "AES");
  }

  public String generate() {
    byte[] bytes = new byte[24];
    random.nextBytes(bytes);
    return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
  }

  public String encrypt(String value) {
    try {
      byte[] iv = new byte[12];
      random.nextBytes(iv);
      Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
      cipher.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(128, iv));
      byte[] encrypted = cipher.doFinal(value.getBytes(StandardCharsets.UTF_8));
      byte[] full = new byte[iv.length + encrypted.length];
      System.arraycopy(iv, 0, full, 0, iv.length);
      System.arraycopy(encrypted, 0, full, iv.length, encrypted.length);
      return Base64.getEncoder().encodeToString(full);
    } catch (GeneralSecurityException ex) {
      throw new IllegalStateException(ex);
    }
  }

  public String decrypt(String value) {
    try {
      byte[] full = Base64.getDecoder().decode(value);
      Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
      cipher.init(
          Cipher.DECRYPT_MODE, key, new GCMParameterSpec(128, Arrays.copyOfRange(full, 0, 12)));
      return new String(
          cipher.doFinal(Arrays.copyOfRange(full, 12, full.length)), StandardCharsets.UTF_8);
    } catch (GeneralSecurityException ex) {
      throw new IllegalStateException(ex);
    }
  }

  public boolean matches(String value, String expected) {
    return expected != null
        && MessageDigest.isEqual(
            com.petlife.infrastructure.Idempotency.hash(value).getBytes(StandardCharsets.US_ASCII),
            expected.getBytes(StandardCharsets.US_ASCII));
  }
}

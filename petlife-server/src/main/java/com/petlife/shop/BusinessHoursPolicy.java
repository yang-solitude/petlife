package com.petlife.shop;
import java.time.LocalTime;
public final class BusinessHoursPolicy {
  private BusinessHoursPolicy() {}
  public static boolean aligned(LocalTime time) {
    return time.getMinute() % 30 == 0 && time.getSecond() == 0 && time.getNano() == 0;
  }
}

package com.petlife.entity;

import com.baomidou.mybatisplus.annotation.*;

@TableName("pet_profile")
public class PetProfile {
  @TableId(type = IdType.AUTO)
  private Long id;
  public Long getId() { return id; }
  public void setId(Long value) { id = value; }
  private Long userId;
  public Long getUserId() { return userId; }
  public void setUserId(Long value) { userId = value; }
  private String nickname;
  public String getNickname() { return nickname; }
  public void setNickname(String value) { nickname = value; }
  private String species;
  public String getSpecies() { return species; }
  public void setSpecies(String value) { species = value; }
  private String breed;
  public String getBreed() { return breed; }
  public void setBreed(String value) { breed = value; }
  private java.time.LocalDate birthDate;
  public java.time.LocalDate getBirthDate() { return birthDate; }
  public void setBirthDate(java.time.LocalDate value) { birthDate = value; }
  private String sex;
  public String getSex() { return sex; }
  public void setSex(String value) { sex = value; }
  private java.math.BigDecimal weightKg;
  public java.math.BigDecimal getWeightKg() { return weightKg; }
  public void setWeightKg(java.math.BigDecimal value) { weightKg = value; }
  private String notes;
  public String getNotes() { return notes; }
  public void setNotes(String value) { notes = value; }
  private Long avatarAssetId;
  public Long getAvatarAssetId() { return avatarAssetId; }
  public void setAvatarAssetId(Long value) { avatarAssetId = value; }
  private java.time.LocalDateTime deletedAt;
  public java.time.LocalDateTime getDeletedAt() { return deletedAt; }
  public void setDeletedAt(java.time.LocalDateTime value) { deletedAt = value; }
  private java.time.LocalDateTime createdAt;
  public java.time.LocalDateTime getCreatedAt() { return createdAt; }
  public void setCreatedAt(java.time.LocalDateTime value) { createdAt = value; }
  private java.time.LocalDateTime updatedAt;
  public java.time.LocalDateTime getUpdatedAt() { return updatedAt; }
  public void setUpdatedAt(java.time.LocalDateTime value) { updatedAt = value; }
}

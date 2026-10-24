package com.petlife.identity;

import com.petlife.identity.dto.IdentityProfileRequest;
import com.petlife.identity.vo.*;
import java.util.Map;

/** Business contract; implementation lives in impl/IdentityServiceImpl. */
public interface IdentityService {
  RegistrationResult register(String username, String password, String nickname);

  LoginResult login(String username, String password);

  LoginResult merchantLogin(String username, String password);

  AccountProfile profile(Actor actor);

  AccountProfile updateProfile(Actor actor, IdentityProfileRequest p);

  void logout(Actor actor);

  void changePassword(Actor actor, String oldPassword, String newPassword);

  Map<String, Object> customers(Actor actor, int page, int size, String username, Boolean enabled);

  void enable(Actor actor, long id, boolean enabled, String reason);
}

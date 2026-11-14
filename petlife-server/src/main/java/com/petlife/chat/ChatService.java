package com.petlife.chat;

import com.petlife.identity.Actor;
import java.util.*;

public interface ChatService {
  Map<String, Object> open(Actor actor);

  List<Map<String, Object>> conversations(Actor actor, long before);

  Map<String, Object> history(Actor actor, long conversation, long after, long before);

  Map<String, Object> send(Actor actor, long conversation, String key, String content);

  Map<String, Object> read(Actor actor, long conversation, long seq);

  void validate(Actor actor);
}

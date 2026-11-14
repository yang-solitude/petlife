package com.petlife.mapper;

import java.util.*;
import org.apache.ibatis.annotations.*;

@Mapper
public interface ChatMapper {
  Long lockSender(@Param("account") long account);

  int ensureConversation(@Param("customer") long customer);

  Map<String, Object> findCustomerConversation(@Param("customer") long customer);

  Map<String, Object> conversation(@Param("id") long id, @Param("lock") boolean lock);

  List<Map<String, Object>> conversations(
      @Param("account") long account,
      @Param("merchant") boolean merchant,
      @Param("before") long before);

  List<Map<String, Object>> messages(
      @Param("conversation") long conversation,
      @Param("after") long after,
      @Param("before") long before);

  Map<String, Object> duplicate(
      @Param("conversation") long conversation,
      @Param("sender") long sender,
      @Param("key") String key);

  int insertMessage(@Param("p") Map<String, Object> p);

  int updateLast(
      @Param("conversation") long conversation,
      @Param("seq") long seq,
      @Param("content") String content);

  int markRead(
      @Param("conversation") long conversation,
      @Param("account") long account,
      @Param("seq") long seq);

  long readCursor(@Param("conversation") long conversation, @Param("account") long account);

  long recentMessageCount(@Param("account") long account);
}

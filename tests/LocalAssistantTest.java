package com.nexus.connect;
import java.time.*;
public class LocalAssistantTest {
 public static void main(String[] args){
  assert LocalAssistant.wakeRequest("Nexus, liga meu PC amanhã ao meio-dia");
  assert LocalAssistant.parseClock("amanhã ao meio-dia").equals(LocalTime.NOON);
  assert LocalAssistant.parseClock("às 18:30").equals(LocalTime.of(18,30));
  assert LocalAssistant.parseClock("às 7h").equals(LocalTime.of(7,0));
  assert LocalAssistant.suggestedDate("amanhã",LocalDateTime.of(2026,12,10,18,0),LocalTime.NOON).equals(LocalDate.of(2026,12,11));
  assert !LocalAssistant.wakeRequest("Qual a hora?");
  assert LocalAssistant.immediate("liga o computador agora");
  assert LocalAssistant.scheduled("liga o computador hoje às 12");
  System.out.println("LocalAssistant: OK");
 }
}

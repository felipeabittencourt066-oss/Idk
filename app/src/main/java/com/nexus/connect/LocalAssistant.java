package com.nexus.connect;

import java.text.Normalizer;
import java.time.*;
import java.util.Locale;
import java.util.regex.*;

/** Small deterministic offline dialogue engine. Never executes generated text. */
final class LocalAssistant {
    static String normalize(String s){return Normalizer.normalize(s,Normalizer.Form.NFD).replaceAll("\\p{M}","").toLowerCase(Locale.ROOT).trim();}
    static boolean wakeRequest(String s){String t=normalize(s);return !t.matches(".*\\b(nao|nunca|cancelar|cancele)\\b.*")&&t.matches(".*\\b(liga|ligar|ligue|acorda|acordar|inicia|iniciar)\\b.*")&&t.matches(".*\\b(pc|computador|desktop)\\b.*");}
    static boolean immediate(String s){return normalize(s).matches(".*\\b(agora|imediatamente)\\b.*");}
    static boolean scheduled(String s){return normalize(s).matches(".*\\b(amanha|hoje|agende|agenda|agendar|horario|meio-dia|meio dia)\\b.*")||parseClock(s)!=null;}
    static LocalTime parseClock(String s){String t=normalize(s);if(t.contains("meio-dia")||t.contains("meio dia"))return LocalTime.NOON;if(t.contains("meia-noite")||t.contains("meia noite"))return LocalTime.MIDNIGHT;Matcher m=Pattern.compile("(?:\\b(?:as|pelas)\\s+)?\\b([01]?\\d|2[0-3])(?:[:h]([0-5]\\d)|h\\b|\\s*horas\\b)").matcher(t);if(m.find())return LocalTime.of(Integer.parseInt(m.group(1)),m.group(2)==null?0:Integer.parseInt(m.group(2)));m=Pattern.compile("\\bas\\s+([01]?\\d|2[0-3])\\b").matcher(t);return m.find()?LocalTime.of(Integer.parseInt(m.group(1)),0):null;}
    static LocalDate suggestedDate(String s,LocalDateTime now,LocalTime clock){String t=normalize(s);if(t.contains("amanha"))return now.toLocalDate().plusDays(1);if(t.contains("hoje"))return now.toLocalDate();return clock!=null&&!now.toLocalTime().isBefore(clock)?now.toLocalDate().plusDays(1):now.toLocalDate();}
    static String reply(String text, boolean online){String t=normalize(text);if(t.matches(".*\\b(oi|ola|opa|eai|bom dia|boa tarde|boa noite)\\b.*"))return "Olá. Estou disponível no celular, mesmo sem o computador.";if(t.matches(".*\\b(horas|hora|horario)\\b.*"))return "Agora são "+LocalTime.now().format(java.time.format.DateTimeFormatter.ofPattern("HH:mm"))+".";if(t.matches(".*\\b(data|dia)\\b.*"))return "Hoje é "+LocalDate.now().format(java.time.format.DateTimeFormatter.ofPattern("dd/MM/yyyy"))+".";if(t.matches(".*\\b(status|conectado|offline|online)\\b.*"))return online?"O PC está conectado.":"O PC está indisponível. O modo local continua ativo.";if(t.matches(".*\\b(obrigado|valeu)\\b.*"))return "De nada. Estou à disposição.";return "Estou no modo local básico, sem modelo de linguagem. Posso informar hora, data, estado da conexão e preparar o comando de ligar o PC agora ou em um horário. Perguntas abertas precisam do Nexus Desktop.";}
}

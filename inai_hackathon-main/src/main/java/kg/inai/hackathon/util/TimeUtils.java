package kg.inai.hackathon.util;

import org.springframework.stereotype.Component;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;

@Component("timeUtils")
public class TimeUtils {
    public static final ZoneId BISHKEK_ZONE = ZoneId.of("Asia/Bishkek");
    public static final DateTimeFormatter DISPLAY_FMT = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm");
    public static final DateTimeFormatter INPUT_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm");

    public TimeUtils() {}

    public static String formatBishkek(Instant instant) {
        if (instant == null) return "—";
        return DISPLAY_FMT.format(instant.atZone(BISHKEK_ZONE));
    }

    public static String formatForInput(Instant instant) {
        if (instant == null) return "";
        return INPUT_FMT.format(instant.atZone(BISHKEK_ZONE));
    }

    public static Instant parseFromBishkekInput(String value) {
        if (value == null || value.isBlank()) return null;
        LocalDateTime ldt = LocalDateTime.parse(value, INPUT_FMT);
        return ldt.atZone(BISHKEK_ZONE).toInstant();
    }

    public String format(Instant instant) {
        return formatBishkek(instant);
    }
}


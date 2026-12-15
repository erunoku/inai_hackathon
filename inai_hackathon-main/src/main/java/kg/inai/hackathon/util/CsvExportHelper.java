package kg.inai.hackathon.util;

import jakarta.servlet.http.HttpServletResponse;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;

/**
 * Общие утилиты для CSV-экспорта в админке.
 * Разделитель — ';' (так Excel в русской локали открывает файл по колонкам).
 */
public final class CsvExportHelper {

    public static final String SEPARATOR = ";";
    public static final String LINE_END = "\r\n";
    private static final String UTF8_BOM = "﻿";

    private CsvExportHelper() {
    }

    /**
     * Экранирует значение для CSV: если в нём есть разделитель, запятая, кавычка
     * или перенос строки — значение берётся в двойные кавычки, а кавычки внутри удваиваются.
     * null превращается в пустую строку.
     */
    public static String escapeCsv(String value) {
        if (value == null) {
            return "";
        }
        boolean needsQuotes = value.contains(SEPARATOR)
                || value.contains(",")
                || value.contains("\"")
                || value.contains("\n")
                || value.contains("\r");
        if (!needsQuotes) {
            return value;
        }
        return "\"" + value.replace("\"", "\"\"") + "\"";
    }

    /**
     * Собирает одну строку CSV: каждое значение экранируется, значения
     * соединяются разделителем, в конце добавляется перенос строки.
     */
    public static String row(Object... values) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < values.length; i++) {
            if (i > 0) {
                sb.append(SEPARATOR);
            }
            sb.append(escapeCsv(values[i] == null ? null : String.valueOf(values[i])));
        }
        return sb.append(LINE_END).toString();
    }

    /**
     * Отдаёт CSV как файл: выставляет Content-Type и Content-Disposition,
     * пишет UTF-8 BOM (чтобы Excel правильно показал кириллицу) и содержимое.
     */
    public static void writeCsvResponse(HttpServletResponse response, String filename, String content) throws IOException {
        response.setContentType("text/csv; charset=UTF-8");
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.setHeader("Content-Disposition", "attachment; filename=" + filename);
        OutputStream out = response.getOutputStream();
        out.write((UTF8_BOM + (content == null ? "" : content)).getBytes(StandardCharsets.UTF_8));
        out.flush();
    }
}

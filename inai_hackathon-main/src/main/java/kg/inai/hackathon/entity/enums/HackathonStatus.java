package kg.inai.hackathon.entity.enums;

public enum HackathonStatus {
    DRAFT("Черновик"),
    PUBLISHED("Опубликован"),
    RUNNING("Идёт приём работ"),
    MENTORING("Отсев менторами"),
    JUDGING("Оценка жюри"),
    FINISHED("Завершён"),
    ARCHIVED("Архив");

    private final String label;

    HackathonStatus(String label) {
        this.label = label;
    }

    public String getLabel() {
        return label;
    }
}

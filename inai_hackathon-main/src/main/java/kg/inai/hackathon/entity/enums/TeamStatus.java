package kg.inai.hackathon.entity.enums;

public enum TeamStatus {
    DRAFT("Черновик"),
    SUBMITTED("Отправлено"),
    IN_REVIEW("На проверке"),
    REWORK("На доработке"),
    REJECTED("Отклонено"),
    APPROVED("Допущено"),
    SCORED("Оценено"),
    WINNER("Призёр / Победитель");

    private final String label;

    TeamStatus(String label) {
        this.label = label;
    }

    public String getLabel() {
        return label;
    }

    public boolean isAtLeastApproved() {
        return this == APPROVED || this == SCORED || this == WINNER;
    }

    public boolean isAtLeastSubmitted() {
        return this != DRAFT;
    }
}

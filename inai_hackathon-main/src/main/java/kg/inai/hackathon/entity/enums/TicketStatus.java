package kg.inai.hackathon.entity.enums;

public enum TicketStatus {
    NEW("Новое"),
    IN_PROGRESS("В работе"),
    CLOSED("Закрыто");

    private final String label;

    TicketStatus(String label) {
        this.label = label;
    }

    public String getLabel() {
        return label;
    }
}

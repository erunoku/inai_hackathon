package kg.inai.hackathon.entity.enums;

public enum Role {
    USER("Участник"),
    MENTOR("Ментор"),
    JURY("Жюри"),
    ADMIN("Администратор");

    private final String label;

    Role(String label) {
        this.label = label;
    }

    public String getLabel() {
        return label;
    }
}

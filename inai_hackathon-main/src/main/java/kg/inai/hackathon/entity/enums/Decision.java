package kg.inai.hackathon.entity.enums;

public enum Decision {
    PASS("Допущено"),
    REJECT("Отклонено"),
    REWORK("На доработку");

    private final String label;

    Decision(String label) {
        this.label = label;
    }

    public String getLabel() {
        return label;
    }
}

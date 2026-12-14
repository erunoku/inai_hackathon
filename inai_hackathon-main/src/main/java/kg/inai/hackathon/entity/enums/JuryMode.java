package kg.inai.hackathon.entity.enums;

public enum JuryMode {
    ALL_EVALUATE_ALL("Все оценивают всех"),
    POOLS("По пулам");

    private final String label;

    JuryMode(String label) {
        this.label = label;
    }

    public String getLabel() {
        return label;
    }
}

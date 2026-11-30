package shared;

import java.util.concurrent.ThreadLocalRandom;
public enum MedicalCondition {
    CHEST_PAIN   ("Chest Pain",   Wing.MAJORS,  60, 180,  70,  10),
    HEAD_INJURY  ("Head Injury",  Wing.MAJORS,  60,  60,   0, 100),
    ANKLE_SPRAIN ("Ankle Sprain", Wing.MINORS, 120, 240,  80,   0),
    FEVER        ("Fever",        Wing.MINORS,  60,  60,  90,  10);

    private final String label;
    private final Wing wing;
    private final int minMinutes; // shortest investigation time
    private final int maxMinutes; // longest investigation time
    private final int homeChance;  // % chance of going home
    private final int observationChance; // % chance of observation (the rest = ward)

    MedicalCondition(String label, Wing wing, int minMinutes, int maxMinutes,
              int homeChance, int observationChance) {
        this.label = label;
        this.wing = wing;
        this.minMinutes = minMinutes;
        this.maxMinutes = maxMinutes;
        this.homeChance = homeChance;
        this.observationChance = observationChance;
    }

    public String getLabel() { return label; }

    public Wing getWing() { return wing; }

    /* Picks a random investigation time within this condition's range. */
    public int randomInvestigationMinutes() {
        return ThreadLocalRandom.current().nextInt(minMinutes, maxMinutes + 1);
    }

    /** Picks a final outcome using this condition's percentage chances. */
    public Outcome randomOutcome() {
        int chance = ThreadLocalRandom.current().nextInt(100);

        if (chance < homeChance) return Outcome.HOME;
        if (chance < homeChance + observationChance) return Outcome.OBSERVATION;
        return Outcome.WARD;
    }

    /**
     * Converts input text such as "chest pain" into a Condition.
     * Returns null if the text isn't one of the 4 conditions.
     */
    public static MedicalCondition fromLabel(String text) {
        for (MedicalCondition condition : values()) {
            if (condition.label.equalsIgnoreCase(text.trim())) return condition;
        }
        return null;
    }
}